package com.ziegler.kighelper.utils

import android.content.Context
import android.util.Log
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import com.lhtstudio.kigtts.app.data.EspeakData
import com.lhtstudio.kigtts.app.data.EspeakDataUnavailableException
import com.ziegler.kighelper.R
import com.ziegler.kighelper.data.PlaybackDeviceProvider
import com.ziegler.kighelper.data.SettingsRepository
import com.ziegler.kighelper.data.VoiceProfile
import com.ziegler.kighelper.i18n.UiText
import com.ziegler.kighelper.i18n.resolve
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Collections
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * 端侧神经 TTS 引擎。
 * 使用 sherpa-onnx OfflineTts 进行本地推理，生成结果写入缓存后播放。
 */
class OfflineNeuralTtsEngine(
    context: Context,
    private val playbackDeviceProvider: PlaybackDeviceProvider,
    private val settingsRepository: SettingsRepository,
    private val onFallback: (UiText) -> Unit = {}
) : OfflineTtsEngine {
    private val appContext = context.applicationContext
    private val modelManager = OfflineVoiceModelManager(context)
    private val kigvpkParamsManager = KigvpkParamsManager(context)
    private val audioCache = SpeechAudioCache(context)
    private val audioPlayer = SpeechAudioPlayer()
    private val engineDispatcher = Executors.newSingleThreadExecutor { task ->
        Thread(task, "KigHelperOfflineTts")
    }.asCoroutineDispatcher()
    private val engineScope = CoroutineScope(SupervisorJob() + engineDispatcher)
    private val generationToken = AtomicInteger(0)

    private var loadedModelId: String? = null
    private var loadedTts: OfflineTts? = null
    private var kigvpkEngine: KigvpkTtsEngine? = null
    private val failedModelIds = Collections.synchronizedSet(mutableSetOf<String>())

    override fun speak(text: String, profile: VoiceProfile): OfflineTtsResult {
        val readyModel = modelManager.findReadyModel(profile.modelId)
        val isKigvpk = readyModel?.pack?.format == OfflineVoiceModelFormat.KIGVPK
        if (!isKigvpk) {
            val cachedAudio = audioCache.getIfExists(text, profile)
            if (cachedAudio != null) {
                return if (audioPlayer.play(cachedAudio, resolvePreferredDevice())) {
                    OfflineTtsResult.Handled
                } else {
                    fallback(UiText.resource(R.string.tts_fallback_playback_failed))
                }
            }
        }

        if (readyModel == null) {
            return fallback(
                UiText.resource(R.string.tts_fallback_model_not_installed),
                "on-device TTS model is not installed, using system TTS"
            )
        }
        if (!readyModel.pack.format.isRuntimeSupported) {
            return fallback(UiText.resource(R.string.tts_fallback_format_unsupported))
        }
        if (failedModelIds.contains(readyModel.pack.id)) {
            return fallback(UiText.resource(R.string.tts_fallback_model_failed))
        }
        val compatibilityIssue = readyModel.runtimeCompatibilityIssue
        if (compatibilityIssue != null) {
            return fallback(
                UiText.resource(
                    R.string.tts_fallback_compatibility, compatibilityIssue
                )
            )
        }
        if (readyModel.pack.format == OfflineVoiceModelFormat.KIGVPK && !EspeakData.isReady(
                appContext
            )
        ) {
            return fallback(UiText.resource(R.string.tts_fallback_engine_missing))
        }

        val preflightError = runCatching {
            validateRuntimePreflight(readyModel)
        }.exceptionOrNull()
        if (preflightError != null) {
            failedModelIds += readyModel.pack.id
            Log.w(TAG, "on-device TTS preflight failed, using system TTS", preflightError)
            return fallback(UiText.resource(R.string.tts_fallback_preflight_failed))
        }

        val requestToken = generationToken.incrementAndGet()
        engineScope.launch {
            runCatching {
                val targetFile = audioCache.resolve(text, profile)
                synthesizeToFile(text, profile, readyModel, targetFile)
                withContext(kotlinx.coroutines.Dispatchers.Main) {
                    if (generationToken.get() == requestToken) {
                        audioPlayer.play(targetFile, resolvePreferredDevice())
                    }
                }
            }.onFailure { error ->
                if (error is EspeakDataUnavailableException) {
                    releaseKigvpkEngine()
                    Log.w(TAG, "espeak-ng-data is not ready yet", error)
                    onFallback(UiText.resource(R.string.tts_fallback_engine_not_ready))
                } else {
                    failedModelIds += readyModel.pack.id
                    releaseLoadedTts()
                    Log.w(TAG, "on-device TTS inference failed", error)
                    onFallback(UiText.resource(R.string.tts_fallback_synthesis_failed))
                }
            }
        }
        return OfflineTtsResult.Handled
    }

    override fun stop() {
        generationToken.incrementAndGet()
        audioPlayer.stop()
    }

    /**
     * 只合成到缓存、不播放，供一键生成/自动生成使用；失败返回 null。
     * 串行执行在引擎单线程调度器上，命中缓存的文本会直接返回已有文件。
     */
    override suspend fun generateToCache(text: String, profile: VoiceProfile): File? =
        withContext(engineDispatcher) {
            val readyModel = modelManager.findReadyModel(profile.modelId) ?: return@withContext null
            val isKigvpk = readyModel.pack.format == OfflineVoiceModelFormat.KIGVPK
            if (!isKigvpk) {
                audioCache.getIfExists(text, profile)?.let { return@withContext it }
            }
            if (failedModelIds.contains(readyModel.pack.id)) return@withContext null
            if (readyModel.runtimeCompatibilityIssue != null) return@withContext null
            runCatching {
                validateRuntimePreflight(readyModel)
            }.onFailure { error ->
                failedModelIds += readyModel.pack.id
                Log.w(TAG, "端侧 TTS 模型运行前校验失败，跳过预生成", error)
                return@withContext null
            }

            val targetFile = audioCache.resolve(text, profile)
            runCatching {
                synthesizeToFile(text, profile, readyModel, targetFile)
                targetFile.takeIf { it.exists() && it.length() > 0L }
            }.onFailure { error ->
                if (error is EspeakDataUnavailableException) {
                    releaseKigvpkEngine()
                    Log.w(TAG, "espeak-ng-data 未就绪，跳过预生成", error)
                } else {
                    failedModelIds += readyModel.pack.id
                    releaseLoadedTts()
                    Log.w(TAG, "端侧 TTS 预生成失败", error)
                }
            }.getOrNull()
        }

    override fun shutdown() {
        stop()
        releaseLoadedTts()
        releaseKigvpkEngine()
        engineScope.cancel()
        engineDispatcher.close()
    }

    private fun synthesizeToFile(
        text: String, profile: VoiceProfile, modelStatus: OfflineVoiceModelStatus, targetFile: File
    ) {
        if (modelStatus.pack.format == OfflineVoiceModelFormat.KIGVPK) {
            if (kigvpkEngine == null || kigvpkEngine?.packDir != modelStatus.directory) {
                releaseKigvpkEngine()
                kigvpkEngine = KigvpkTtsEngine(appContext, modelStatus.directory)
            }
            val engine = kigvpkEngine!!
            val modelParams =
                kigvpkParamsManager.loadDefaults(modelStatus.directory, modelStatus.pack.id)
            val speed = modelParams.lengthScale / profile.speechRate.coerceAtLeast(0.5f)
            engine.setSynthesisTuning(
                modelParams.noiseScale, speed, modelParams.noiseW, modelParams.sentenceSilenceSec
            )
            val samples = engine.synthesize(text)
            VoiceAudioProcessor.writeWav(targetFile, samples, engine.sampleRate)
            return
        }

        val params = profile.toTtsParams()
        val speed = (1f / params.speechRate).coerceIn(0.75f, 1.35f)

        val tts = getOrCreateTts(modelStatus)
        val speakerId = resolveSpeakerId(profile, modelStatus.pack, tts)
        val audio = tts.generate(
            text = text, sid = speakerId, speed = speed
        )
        val processedSamples = VoiceAudioProcessor.process(audio.samples, profile)
        VoiceAudioProcessor.writeWav(targetFile, processedSamples, audio.sampleRate)
    }

    private fun validateRuntimePreflight(modelStatus: OfflineVoiceModelStatus) {
        val compatibilityIssue = modelStatus.runtimeCompatibilityIssue
        if (compatibilityIssue != null) {
            error("Runtime compatibility check failed: ${compatibilityIssue.resolve(appContext)}")
        }
        if (modelStatus.missingFiles.isNotEmpty()) {
            error("Model files are incomplete: ${modelStatus.missingFiles.joinToString()}")
        }

        val modelDir = modelStatus.directory
        if (!modelDir.isDirectory) {
            error("Model directory does not exist: ${modelDir.absolutePath}")
        }
        // 尽量在进入 sherpa native 层前拦住明显坏包，降低格式错误导致崩溃的概率。
        File(modelDir, "model.onnx").requireReadableModelFile("model.onnx")

        when (modelStatus.pack.format) {
            OfflineVoiceModelFormat.VITS -> {
                File(modelDir, "tokens.txt").requireReadableTextFile("tokens.txt")
                File(modelDir, "lexicon.txt").requireReadableTextFile("lexicon.txt")
            }

            OfflineVoiceModelFormat.PIPER -> {
                File(modelDir, "tokens.txt").requireReadableTextFile("tokens.txt")
                File(modelDir, "espeak-ng-data").requireReadableDirectory("espeak-ng-data")
            }

            OfflineVoiceModelFormat.KOKORO -> {
                File(modelDir, "tokens.txt").requireReadableTextFile("tokens.txt")
                File(modelDir, "voices.bin").requireReadableModelFile("voices.bin")
                File(modelDir, "espeak-ng-data").requireReadableDirectory("espeak-ng-data")
            }

            OfflineVoiceModelFormat.KIGVPK -> {
                File(modelDir, "model.onnx").requireReadableModelFile("model.onnx")
                File(modelDir, "model.onnx.json").requireReadableTextFile("model.onnx.json")
                File(modelDir, "phonemizer.dict").requireReadableTextFile("phonemizer.dict")
            }

            OfflineVoiceModelFormat.UNSUPPORTED -> error("Unsupported on-device TTS model format")
        }
    }

    private fun resolveSpeakerId(
        profile: VoiceProfile, pack: OfflineVoiceModelPack, tts: OfflineTts
    ): Int {
        val speakerCount = tts.numSpeakers().takeIf { it > 0 } ?: pack.speakerCount
        if (speakerCount <= 1) return 0

        val baseSpeakerId = profile.speakerId.coerceIn(0, speakerCount - 1)
        val ageOffset = when {
            profile.age < 0.35f -> 2
            profile.age > 0.68f -> -2
            else -> 0
        }
        return (baseSpeakerId + ageOffset).floorMod(speakerCount)
    }

    private fun getOrCreateTts(modelStatus: OfflineVoiceModelStatus): OfflineTts {
        val modelId = modelStatus.pack.id
        loadedTts?.takeIf { loadedModelId == modelId }?.let { return it }
        releaseLoadedTts()

        val modelDir = modelStatus.directory
        validateRuntimePreflight(modelStatus)
        val modelConfig = when (modelStatus.pack.format) {
            OfflineVoiceModelFormat.VITS -> {
                val dictDir = File(modelDir, "dict").takeIf { it.exists() }?.absolutePath.orEmpty()
                val vitsConfig = OfflineTtsVitsModelConfig(
                    model = File(modelDir, "model.onnx").absolutePath,
                    lexicon = File(modelDir, "lexicon.txt").absolutePath,
                    tokens = File(modelDir, "tokens.txt").absolutePath,
                    dataDir = modelDir.resolveOptionalDirectory("espeak-ng-data"),
                    dictDir = dictDir
                )
                OfflineTtsModelConfig(
                    vits = vitsConfig, numThreads = 1, debug = false, provider = "cpu"
                )
            }

            OfflineVoiceModelFormat.PIPER -> {
                val piperConfig = OfflineTtsVitsModelConfig(
                    model = File(modelDir, "model.onnx").absolutePath,
                    tokens = File(modelDir, "tokens.txt").absolutePath,
                    dataDir = modelDir.resolveOptionalDirectory("espeak-ng-data")
                        .ifEmpty { modelDir.resolveOptionalDirectory("dict") })
                OfflineTtsModelConfig(
                    vits = piperConfig, numThreads = 1, debug = false, provider = "cpu"
                )
            }

            OfflineVoiceModelFormat.KOKORO -> {
                val kokoroConfig = OfflineTtsKokoroModelConfig(
                    model = File(modelDir, "model.onnx").absolutePath,
                    voices = File(modelDir, "voices.bin").absolutePath,
                    tokens = File(modelDir, "tokens.txt").absolutePath,
                    dataDir = modelDir.resolveOptionalDirectory("espeak-ng-data"),
                    lexicon = modelDir.resolveLexicons(),
                    lang = modelStatus.languageTag.toSherpaKokoroLanguage(),
                    dictDir = File(modelDir, "dict").takeIf { it.exists() }?.absolutePath.orEmpty()
                )
                OfflineTtsModelConfig(
                    kokoro = kokoroConfig, numThreads = 1, debug = false, provider = "cpu"
                )
            }

            OfflineVoiceModelFormat.KIGVPK -> error("KIGVPK uses a separate engine path")

            OfflineVoiceModelFormat.UNSUPPORTED -> error("Unsupported on-device TTS model format")
        }
        val config = OfflineTtsConfig(
            model = modelConfig,
            ruleFsts = modelDir.resolveRuleFsts(),
            ruleFars = modelDir.resolveRuleFars(),
            maxNumSentences = 1
        )

        return OfflineTts(assetManager = null, config = config).also {
            loadedTts = it
            loadedModelId = modelId
        }
    }

    private fun releaseLoadedTts() {
        loadedTts?.let { tts ->
            runCatching { tts.free() }.onFailure { Log.w(TAG, "释放端侧 TTS 模型失败", it) }
        }
        loadedTts = null
        loadedModelId = null
    }

    private fun releaseKigvpkEngine() {
        kigvpkEngine?.let { engine ->
            runCatching { engine.close() }.onFailure { Log.w(TAG, "释放 KIGVPK 引擎失败", it) }
        }
        kigvpkEngine = null
    }

    private fun fallback(
        message: UiText, logMessage: String = message.toString()
    ): OfflineTtsResult.Fallback {
        Log.i(TAG, logMessage)
        onFallback(message)
        return OfflineTtsResult.Fallback(message)
    }

    @Suppress("UNCHECKED_CAST")
    private fun resolvePreferredDevice(): android.media.AudioDeviceInfo? {
        val settings =
            (settingsRepository.settings as kotlinx.coroutines.flow.StateFlow<com.ziegler.kighelper.data.AppSettings>).value
        return playbackDeviceProvider.resolveAudioDeviceInfo(settings.playbackDeviceId)
    }

    private companion object {
        private const val TAG = "OfflineNeuralTts"

        private fun Int.floorMod(other: Int): Int {
            val result = this % other
            return if (result < 0) result + other else result
        }
    }
}

private fun File.resolveOptionalDirectory(name: String): String {
    return File(this, name).takeIf { it.exists() && it.isDirectory }?.absolutePath.orEmpty()
}

private fun File.requireReadableModelFile(label: String) {
    if (!isFile || length() <= 0L) {
        error("$label 不存在或为空：$absolutePath")
    }
}

private fun File.requireReadableTextFile(label: String) {
    requireReadableModelFile(label)
    if (readTextPrefix().isBlank()) {
        error("$label 内容为空：$absolutePath")
    }
}

private fun File.requireReadableDirectory(label: String) {
    if (!isDirectory || listFiles().isNullOrEmpty()) {
        error("$label 目录不存在或为空：$absolutePath")
    }
}

private fun File.readTextPrefix(maxBytes: Int = 4096): String {
    return runCatching {
        inputStream().use { input ->
            val buffer = ByteArray(maxBytes)
            val read = input.read(buffer)
            if (read <= 0) "" else String(buffer, 0, read, Charsets.UTF_8)
        }
    }.getOrDefault("")
}

private fun File.resolveLexicons(): String {
    val preferredOrder = listOf(
        "lexicon.txt", "lexicon-us-en.txt", "lexicon-zh.txt", "lexicon-gb-en.txt"
    )
    val preferredFiles = preferredOrder.map { File(this, it) }.filter { it.exists() && it.isFile }
    val files = preferredFiles.ifEmpty {
        listFiles()?.filter {
            it.isFile && it.name.startsWith(
                "lexicon", ignoreCase = true
            ) && it.extension.equals("txt", ignoreCase = true)
        }?.sortedBy { it.name }.orEmpty()
    }

    return files.joinToString(",") { it.absolutePath }
}

private fun File.resolveRuleFsts(): String {
    val preferredOrder = listOf(
        "phone.fst",
        "date.fst",
        "number.fst",
        "new_heteronym.fst",
        "rule.fst",
        "phone-zh.fst",
        "date-zh.fst",
        "number-zh.fst",
        "new_heteronym-zh.fst"
    )
    val preferredFiles = preferredOrder.map { File(this, it) }.filter { it.exists() && it.isFile }

    val files = preferredFiles.ifEmpty {
        listFiles()?.filter { it.isFile && it.extension.equals("fst", ignoreCase = true) }
            ?.sortedBy { it.name }.orEmpty()
    }

    return files.joinToString(",") { it.absolutePath }
}

private fun File.resolveRuleFars(): String {
    if (File(this, "dict").exists()) return ""

    return listFiles()?.filter { it.isFile && it.extension.equals("far", ignoreCase = true) }
        ?.sortedBy { it.name }?.joinToString(",") { it.absolutePath }.orEmpty()
}

private val OfflineVoiceModelFormat.isRuntimeSupported: Boolean
    get() = this == OfflineVoiceModelFormat.VITS || this == OfflineVoiceModelFormat.PIPER || this == OfflineVoiceModelFormat.KOKORO || this == OfflineVoiceModelFormat.KIGVPK

/** Sherpa-ONNX Kokoro 需要明确的语言代码，不能继续传空字符串。 */
private fun String?.toSherpaKokoroLanguage(): String {
    val language = Locale.forLanguageTag(this.orEmpty()).language.lowercase(Locale.ROOT)
    return when (language) {
        "en" -> "en-us"
        "zh", "ja" -> language
        else -> "en-us"
    }
}
