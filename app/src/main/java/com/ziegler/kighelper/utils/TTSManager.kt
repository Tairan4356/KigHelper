package com.ziegler.kighelper.utils

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.Toast
import com.ziegler.kighelper.data.AppSettings
import com.ziegler.kighelper.data.NetworkTtsRepository
import com.ziegler.kighelper.data.PlaybackDeviceProvider
import com.ziegler.kighelper.data.SettingsRepository
import com.ziegler.kighelper.data.SharedPreferencesNetworkTtsRepository
import com.ziegler.kighelper.data.VoiceEngineType
import com.ziegler.kighelper.data.VoiceProfile
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.util.Locale

/**
 * 语音合成管理类
 * 注意：必须在 Activity 或 Application 生命周期中正确调用 shutDown() 防止内存泄漏
 */
class TTSManager(
    context: Context,
    private val playbackDeviceProvider: PlaybackDeviceProvider,
    private val settingsRepository: SettingsRepository,
    networkTtsRepository: NetworkTtsRepository = SharedPreferencesNetworkTtsRepository(context),
    offlineTtsEngineFactory: OfflineTtsEngineFactory = BundledOfflineTtsEngineFactory
) : TextToSpeech.OnInitListener {
    private val appContext = context.applicationContext
    private var tts: TextToSpeech = TextToSpeech(appContext, this)
    private val offlineNeuralTtsEngine: OfflineTtsEngine = offlineTtsEngineFactory.create(
        context = appContext,
        playbackDeviceProvider = playbackDeviceProvider,
        settingsRepository = settingsRepository,
        onFallback = ::showFallbackToast
    )
    private val networkTtsEngine = NetworkTtsEngine(
        context = appContext,
        networkTtsRepository = networkTtsRepository,
        playbackDeviceProvider = playbackDeviceProvider,
        settingsRepository = settingsRepository,
        onError = ::showFallbackToast
    )
    private val systemAudioPlayer = SpeechAudioPlayer()
    private var isReady = false
    private var pendingSystemSpeech: Pair<String, VoiceProfile>? = null
    private var lastFallbackMessage: String? = null
    private var lastFallbackAt = 0L

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val languageResult = tts.setLanguage(Locale.CHINESE)
            isReady =
                languageResult != TextToSpeech.LANG_MISSING_DATA && languageResult != TextToSpeech.LANG_NOT_SUPPORTED
            if (isReady) {
                pendingSystemSpeech?.let { (content, profile) ->
                    pendingSystemSpeech = null
                    speakWithSystemTts(content, profile)
                }
            }
        }
    }

    /**
     * 朗读文本
     * @param text 要转语音的文字
     */
    fun speak(text: String, profile: VoiceProfile = VoiceProfile.defaultProfile()) {
        if (profile.engineOrDefault == VoiceEngineType.DISABLED) return
        val content = normalizeText(text, profile).trim()
        if (content.isEmpty()) return

        when (profile.engineOrDefault) {
            VoiceEngineType.OFFLINE_NEURAL -> {
                stopSystemTts()
                when (val result = offlineNeuralTtsEngine.speak(content, profile)) {
                    is OfflineTtsResult.Handled -> return
                    is OfflineTtsResult.Fallback -> showFallbackToast(result.message)
                }
            }

            VoiceEngineType.CLOUD_API -> {
                stopSystemTts()
                if (networkTtsEngine.speak(content, profile)) return
                showFallbackToast("网络 TTS 配置不完整，已回退系统 TTS")
            }

            VoiceEngineType.SYSTEM_TTS, VoiceEngineType.DISABLED -> Unit
        }

        speakWithSystemTts(content, profile)
    }

    /**
     * 朗读文本到指定设备
     * @param text 要转语音的文字
     * @param profile 声线配置
     * @param targetDevice 目标播放设备，null 表示跟随系统设置
     */
    fun speakTo(text: String, profile: VoiceProfile, targetDevice: android.media.AudioDeviceInfo?) {
        if (profile.engineOrDefault == VoiceEngineType.DISABLED) return
        val content = normalizeText(text, profile).trim()
        if (content.isEmpty()) return

        if (profile.engineOrDefault == VoiceEngineType.OFFLINE_NEURAL) {
            stopSystemTts()
            when (val result = offlineNeuralTtsEngine.speak(content, profile)) {
                is OfflineTtsResult.Handled -> return
                is OfflineTtsResult.Fallback -> showFallbackToast(result.message)
            }
        }
        if (profile.engineOrDefault == VoiceEngineType.CLOUD_API) {
            stopSystemTts()
            if (networkTtsEngine.speak(content, profile)) return
            showFallbackToast("网络 TTS 配置不完整，已回退系统 TTS")
        }

        speakWithSystemTts(content, profile, targetDevice)
    }

    /**
     * 只合成到缓存、不播放，供一键生成/自动生成预设短语语音使用。
     * 系统 TTS 引擎没有缓存机制，返回 null。
     */
    suspend fun synthesizeOnly(text: String, profile: VoiceProfile): File? {
        if (profile.engineOrDefault == VoiceEngineType.DISABLED) return null
        val content = normalizeText(text, profile).trim()
        if (content.isEmpty()) return null

        return when (profile.engineOrDefault) {
            VoiceEngineType.OFFLINE_NEURAL -> offlineNeuralTtsEngine.generateToCache(
                content, profile
            )

            VoiceEngineType.CLOUD_API -> networkTtsEngine.generateToCache(content, profile)
            VoiceEngineType.SYSTEM_TTS, VoiceEngineType.DISABLED -> null
        }
    }

    /**
     * 停止当前所有朗读
     */
    fun stop() {
        pendingSystemSpeech = null
        stopSystemTts()
        offlineNeuralTtsEngine.stop()
        networkTtsEngine.stop()
    }

    /**
     * 释放资源
     */
    fun shutDown() {
        stop()
        offlineNeuralTtsEngine.shutdown()
        networkTtsEngine.shutdown()
        systemAudioPlayer.stop()
        tts.shutdown()
        isReady = false
    }

    private fun speakWithSystemTts(
        content: String, profile: VoiceProfile, targetDevice: android.media.AudioDeviceInfo? = null
    ) {
        offlineNeuralTtsEngine.stop()
        systemAudioPlayer.stop()
        if (isReady) {
            val params = profile.toTtsParams()
            tts.setSpeechRate(params.speechRate)
            tts.setPitch(params.pitch)

            val tempFile = File(appContext.cacheDir, "tts_system_output.wav")
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) {
                    if (utteranceId == UTTERANCE_ID) {
                        val deviceInfo = targetDevice ?: resolvePreferredDevice()
                        systemAudioPlayer.play(tempFile, deviceInfo)
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                }
            })
            tts.synthesizeToFile(content, null, tempFile, UTTERANCE_ID)
        } else {
            pendingSystemSpeech = content to profile
        }
    }

    private fun showFallbackToast(message: String) {
        val now = SystemClock.elapsedRealtime()
        if (message == lastFallbackMessage && now - lastFallbackAt < FALLBACK_TOAST_INTERVAL_MS) {
            return
        }
        lastFallbackMessage = message
        lastFallbackAt = now
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(appContext, message, Toast.LENGTH_SHORT).show()
        }
    }

    private fun stopSystemTts() {
        if (isReady) {
            tts.stop()
        }
        systemAudioPlayer.stop()
    }

    @Suppress("UNCHECKED_CAST")
    private fun resolvePreferredDevice(): android.media.AudioDeviceInfo? {
        val settings = (settingsRepository.settings as StateFlow<AppSettings>).value
        return playbackDeviceProvider.resolveAudioDeviceInfo(settings.playbackDeviceId)
    }

    private fun normalizeText(text: String, profile: VoiceProfile): String {
        val normalized = text.replace(Regex("\\s+"), " ").replace("...", "……").trim()

        if (normalized.isEmpty()) return normalized

        return when {
            profile.expressiveness < 0.35f -> normalized.replace(Regex("[！!]+"), "。")
            profile.expressiveness > 0.7f && !normalized.endsWithAny("。", "！", "？", "……") -> {
                "$normalized！"
            }

            else -> normalized
        }
    }

    private fun String.endsWithAny(vararg suffixes: String): Boolean {
        return suffixes.any { endsWith(it) }
    }

    private companion object {
        private const val UTTERANCE_ID = "KIG_HELPER_TTS"
        private const val FALLBACK_TOAST_INTERVAL_MS = 3_000L
    }
}
