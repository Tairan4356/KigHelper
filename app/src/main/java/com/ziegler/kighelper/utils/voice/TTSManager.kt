package com.ziegler.kighelper.utils.voice

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.Toast
import com.ziegler.kighelper.R
import com.ziegler.kighelper.data.AppSettings
import com.ziegler.kighelper.data.PlaybackDeviceProvider
import com.ziegler.kighelper.data.SettingsRepository
import com.ziegler.kighelper.data.voice.NetworkTtsRepository
import com.ziegler.kighelper.data.voice.SharedPreferencesNetworkTtsRepository
import com.ziegler.kighelper.data.voice.VoiceEngineType
import com.ziegler.kighelper.data.voice.VoiceProfile
import com.ziegler.kighelper.i18n.AppLocaleStore
import com.ziegler.kighelper.i18n.UiText
import com.ziegler.kighelper.i18n.resolve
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
    private val previewAudioPlayer = SpeechAudioPlayer()
    private var isReady = false
    private var pendingSystemSpeech: Triple<String, VoiceProfile, String?>? = null
    private var lastFallbackMessage: String? = null
    private var lastFallbackAt = 0L
    private var lastLanguageWarningTag: String? = null

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) return
        isReady = true
        pendingSystemSpeech?.let { (content, profile, preferredLangTag) ->
            pendingSystemSpeech = null
            speakWithSystemTts(content, profile, preferredLanguageTag = preferredLangTag)
        }
    }

    /**
     * 朗读文本
     * @param text 要转语音的文字
     */
    fun speak(text: String, profile: VoiceProfile = VoiceProfile.defaultProfile()) {
        if (profile.engineOrDefault == VoiceEngineType.DISABLED) return
        val cleaned = TtsTextPreprocessor.stripNonSpeechSymbols(text)
        if (cleaned.isEmpty()) return
        val languageTag = preferredLanguageTag(cleaned)
        val content =
            TtsTextNormalizer.normalize(cleaned, profile.expressiveness, languageTag).trim()
        if (content.isEmpty()) return

        var fallbackLanguageTag: String? = null
        when (profile.engineOrDefault) {
            VoiceEngineType.OFFLINE_NEURAL -> {
                stopSystemTts()
                when (val result = offlineNeuralTtsEngine.speak(content, profile)) {
                    is OfflineTtsResult.Handled -> return
                    is OfflineTtsResult.Fallback -> {
                        fallbackLanguageTag = result.targetLanguage
                        showFallbackToast(result.message)
                    }
                }
            }

            VoiceEngineType.CLOUD_API -> {
                stopSystemTts()
                if (networkTtsEngine.speak(content, profile)) return
                showFallbackToast(
                    UiText.resource(R.string.tts_fallback_network_config_incomplete)
                )
            }

            VoiceEngineType.SYSTEM_TTS, VoiceEngineType.DISABLED -> Unit
        }

        speakWithSystemTts(content, profile, preferredLanguageTag = fallbackLanguageTag)
    }

    /**
     * 朗读文本到指定设备
     * @param text 要转语音的文字
     * @param profile 声线配置
     * @param targetDevice 目标播放设备，null 表示跟随系统设置
     */
    fun speakTo(text: String, profile: VoiceProfile, targetDevice: android.media.AudioDeviceInfo?) {
        if (profile.engineOrDefault == VoiceEngineType.DISABLED) return
        val cleaned = TtsTextPreprocessor.stripNonSpeechSymbols(text)
        if (cleaned.isEmpty()) return
        val languageTag = preferredLanguageTag(cleaned)
        val content =
            TtsTextNormalizer.normalize(cleaned, profile.expressiveness, languageTag).trim()
        if (content.isEmpty()) return

        var fallbackLanguageTag: String? = null
        if (profile.engineOrDefault == VoiceEngineType.OFFLINE_NEURAL) {
            stopSystemTts()
            when (val result = offlineNeuralTtsEngine.speak(content, profile, targetDevice)) {
                is OfflineTtsResult.Handled -> return
                is OfflineTtsResult.Fallback -> {
                    fallbackLanguageTag = result.targetLanguage
                    showFallbackToast(result.message)
                }
            }
        }
        if (profile.engineOrDefault == VoiceEngineType.CLOUD_API) {
            stopSystemTts()
            if (networkTtsEngine.speak(content, profile, targetDevice)) return
            showFallbackToast(UiText.resource(R.string.tts_fallback_network_config_incomplete))
        }

        speakWithSystemTts(
            content, profile, targetDevice, preferredLanguageTag = fallbackLanguageTag
        )
    }

    /**
     * 只合成到缓存、不播放，供一键生成/自动生成预设短语语音使用。
     * 系统 TTS 引擎没有缓存机制，返回 null。
     */
    suspend fun synthesizeOnly(text: String, profile: VoiceProfile): File? {
        if (profile.engineOrDefault == VoiceEngineType.DISABLED) return null
        val cleaned = TtsTextPreprocessor.stripNonSpeechSymbols(text)
        if (cleaned.isEmpty()) return null
        val languageTag = preferredLanguageTag(cleaned)
        val content =
            TtsTextNormalizer.normalize(cleaned, profile.expressiveness, languageTag).trim()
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
     * 为指定端侧模型生成或复用默认参数的固定预览音频。
     */
    suspend fun ensureModelPreview(modelId: String): File? {
        return offlineNeuralTtsEngine.generateModelPreview(modelId)
    }

    /**
     * 播放端侧模型预览音频文件（使用当前配置的播放设备），播放完成或出错时在主线程回调。
     */
    fun playPreviewAudioFile(file: File, onComplete: () -> Unit = {}): Boolean {
        stop()
        val deviceInfo = resolvePreferredDevice()
        return previewAudioPlayer.play(file, deviceInfo) {
            Handler(Looper.getMainLooper()).post(onComplete)
        }
    }

    fun stopPreviewAudio() {
        previewAudioPlayer.stop()
    }

    fun onModelDeleted(modelId: String) {
        offlineNeuralTtsEngine.evictModel(modelId)
    }

    /**
     * 后台预热端侧 TTS 模型，消除首次点击短语卡片时的冷加载延迟。
     */
    fun warmUp(profile: VoiceProfile) {
        if (profile.engineOrDefault == VoiceEngineType.OFFLINE_NEURAL) {
            offlineNeuralTtsEngine.warmUp(profile)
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
        previewAudioPlayer.stop()
    }

    /**
     * 释放资源
     */
    fun shutDown() {
        stop()
        offlineNeuralTtsEngine.shutdown()
        networkTtsEngine.shutdown()
        systemAudioPlayer.stop()
        previewAudioPlayer.stop()
        tts.shutdown()
        isReady = false
    }

    private fun speakWithSystemTts(
        content: String,
        profile: VoiceProfile,
        targetDevice: android.media.AudioDeviceInfo? = null,
        preferredLanguageTag: String? = null
    ) {
        offlineNeuralTtsEngine.stop()
        systemAudioPlayer.stop()
        if (!isReady) {
            pendingSystemSpeech = Triple(content, profile, preferredLanguageTag)
            return
        }

        val locale = selectSystemLocale(content, preferredLanguageTag) ?: return
        val params = profile.toTtsParams()
        tts.setSpeechRate(params.speechRate)
        tts.setPitch(params.pitch)
        tts.language = locale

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
    }

    /**
     * 按用户偏好、界面语言、系统语言、英文的顺序选择系统 TTS 语言。
     * 全部不可用时提示检查系统 TTS 设置。
     */
    private fun selectSystemLocale(text: String, preferredLanguageTag: String? = null): Locale? {
        val settings = currentSettings
        val appTag = currentAppLanguageTag()
        val systemTag = AppLocaleStore.systemLanguageTag(appContext)
        val preferred = preferredLanguageTag?.takeIf { it.isNotBlank() }?.let {
            Locale.forLanguageTag(it)
        } ?: TtsLanguageResolver.preferredLocale(
            option = settings.ttsLanguage, appLanguageTag = appTag, text = text
        )
        val candidates = TtsLanguageResolver.fallbackLocales(preferred, appTag, systemTag)

        for (candidate in candidates) {
            val availability = runCatching {
                tts.isLanguageAvailable(candidate)
            }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
            if (availability < TextToSpeech.LANG_AVAILABLE) continue
            val result =
                runCatching { tts.setLanguage(candidate) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
            if (result >= TextToSpeech.LANG_AVAILABLE) return candidate
        }

        showLanguageUnavailable(preferred)
        return null
    }

    private fun preferredLanguageTag(text: String): String {
        val settings = currentSettings
        val appTag = currentAppLanguageTag()
        return TtsLanguageResolver.preferredLocale(
            option = settings.ttsLanguage, appLanguageTag = appTag, text = text
        ).toLanguageTag()
    }

    private fun currentAppLanguageTag(): String {
        return AppLocaleStore.readTag(appContext) ?: AppLocaleStore.systemLanguageTag(appContext)
    }

    private fun showLanguageUnavailable(preferred: Locale) {
        val tag = preferred.toLanguageTag()
        if (tag == lastLanguageWarningTag) return
        lastLanguageWarningTag = tag
        val uiLocale = Locale.forLanguageTag(currentAppLanguageTag())
        showToast(
            UiText.resource(
                R.string.tts_language_unavailable,
                TtsLanguageResolver.displayName(preferred, uiLocale)
            )
        )
    }

    private fun showFallbackToast(message: UiText) {
        val resolved = message.resolve(currentResources())
        val now = SystemClock.elapsedRealtime()
        if (resolved == lastFallbackMessage && now - lastFallbackAt < FALLBACK_TOAST_INTERVAL_MS) {
            return
        }
        lastFallbackMessage = resolved
        lastFallbackAt = now
        showToast(message)
    }

    private fun showToast(message: UiText) {
        val resolved = message.resolve(currentResources())
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(appContext, resolved, Toast.LENGTH_SHORT).show()
        }
    }

    private fun currentResources() = AppLocaleStore.currentLocalizedContext(appContext).resources

    private fun stopSystemTts() {
        if (isReady) {
            tts.stop()
        }
        systemAudioPlayer.stop()
    }

    @Suppress("UNCHECKED_CAST")
    private val currentSettings: AppSettings
        get() = (settingsRepository.settings as StateFlow<AppSettings>).value

    @Suppress("UNCHECKED_CAST")
    private fun resolvePreferredDevice(): android.media.AudioDeviceInfo? {
        return playbackDeviceProvider.resolveAudioDeviceInfo(currentSettings.playbackDeviceId)
    }

    private companion object {
        private const val UTTERANCE_ID = "KIG_HELPER_TTS"
        private const val FALLBACK_TOAST_INTERVAL_MS = 3_000L
    }
}
