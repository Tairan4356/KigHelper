package com.ziegler.kighelper.utils

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.media.AudioDeviceInfo
import android.util.Log
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKittenModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsMatchaModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import com.lhtstudio.kigtts.app.data.EspeakData
import com.lhtstudio.kigtts.app.data.EspeakDataUnavailableException
import com.ziegler.kighelper.R
import com.ziegler.kighelper.data.AppSettings
import com.ziegler.kighelper.data.PlaybackDeviceProvider
import com.ziegler.kighelper.data.SettingsRepository
import com.ziegler.kighelper.data.VoiceEngineType
import com.ziegler.kighelper.data.VoiceProfile
import com.ziegler.kighelper.i18n.AppLocaleStore
import com.ziegler.kighelper.i18n.UiText
import com.ziegler.kighelper.i18n.resolve
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Collections
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * 端侧神经 TTS 引擎（统一由 sherpa-onnx 驱动）。
 *
 * 支持模型格式：VITS / Piper（含原始 HuggingFace Piper 与自动转换的 KIGVPK）/ Kokoro / Matcha / Kitten。
 *
 * 性能特性：
 * - 命中音频缓存时直接通过 MediaPlayer 零延迟播放；
 * - 未命中时使用自适应多线程推理 + AudioTrack 流式边合成边播放，并支持随时抢占中断；
 * - 合成结束后原子写入音频缓存，供后续复用；
 * - 支持后台模型预热与全局共享 espeak-ng-data，避免重复占用空间与冷启动卡顿。
 */
class OfflineNeuralTtsEngine(
    context: Context,
    private val playbackDeviceProvider: PlaybackDeviceProvider,
    private val settingsRepository: SettingsRepository,
    private val onFallback: (UiText) -> Unit = {}
) : OfflineTtsEngine {
    private val appContext = context.applicationContext
    private val modelManager = OfflineVoiceModelManager(context)
    private val audioCache = SpeechAudioCache(context)
    private val audioPlayer = SpeechAudioPlayer()
    private val streamingPlayer = StreamingSpeechPlayer()
    private val engineDispatcher = Executors.newSingleThreadExecutor { task ->
        Thread(task, "KigHelperOfflineTts")
    }.asCoroutineDispatcher()
    private val engineScope = CoroutineScope(SupervisorJob() + engineDispatcher)
    private val generationToken = AtomicInteger(0)

    private val sessionPool = TtsSessionPool(
        maxEntries = TtsSessionPool.DEFAULT_MAX_ENTRIES, onEvict = ::releaseTtsInstance
    )
    private val failedModelIds = Collections.synchronizedSet(mutableSetOf<String>())

    private val memoryCallbacks = object : ComponentCallbacks2 {
        override fun onConfigurationChanged(newConfig: Configuration) = Unit

        @Deprecated("Deprecated in Java")
        override fun onLowMemory() {
            engineScope.launch { sessionPool.clear() }
        }

        @Suppress("DEPRECATION")
        override fun onTrimMemory(level: Int) {
            when {
                level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND || level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> {
                    engineScope.launch {
                        Log.i(TAG, "系统内存紧张(level=$level)，释放所有常驻端侧 TTS 会话")
                        sessionPool.clear()
                    }
                }

                level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN || level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> {
                    engineScope.launch {
                        Log.i(TAG, "系统内存偏紧(level=$level)，收缩端侧 TTS 会话池至 1 个")
                        sessionPool.trimToSize(1)
                    }
                }
            }
        }
    }

    init {
        appContext.registerComponentCallbacks(memoryCallbacks)
    }

    override fun speak(
        text: String, profile: VoiceProfile, targetDevice: AudioDeviceInfo?
    ): OfflineTtsResult {
        val decision = resolveRoute(text, profile)
        if (decision is TtsLanguageModelRouter.RouteDecision.FallbackToSystemTts) {
            return handleRouteFallback(decision)
        }
        val routed = decision as TtsLanguageModelRouter.RouteDecision.UseOfflineModel
        val readyModel = routed.model
        val synthText = routed.synthesizedText.trim()
        if (synthText.isEmpty()) return OfflineTtsResult.Handled

        val routedProfile = profile.copy(modelId = readyModel.pack.id, speakerId = routed.speakerId)
        val resolvedDevice = targetDevice ?: resolvePreferredDevice()
        val sessionKey = buildSessionKey(readyModel, routed.targetLanguage)
        val cacheExtraKey = buildCacheExtraKey(readyModel, routed.targetLanguage, routed.speakerId)

        // 先查缓存，命中时跳过所有模型校验与推理，零延迟播放
        val cachedAudio = audioCache.getIfExists(synthText, routedProfile, cacheExtraKey)
        if (cachedAudio != null) {
            generationToken.incrementAndGet()
            streamingPlayer.stop()
            return if (audioPlayer.play(cachedAudio, resolvedDevice)) {
                OfflineTtsResult.Handled
            } else {
                fallback(
                    UiText.resource(R.string.tts_fallback_playback_failed),
                    targetLanguage = routed.targetLanguage
                )
            }
        }

        val validationError = findModelUsabilityError(readyModel)
        if (validationError != null) {
            return fallback(validationError, targetLanguage = routed.targetLanguage)
        }

        // 已加载的模型无需每次发声都重复做全目录 preflight 扫描
        if (!sessionPool.contains(sessionKey)) {
            val preflightError = runCatching {
                ensureLegacyModelPrepared(readyModel)
                validateRuntimePreflight(readyModel)
            }.exceptionOrNull()
            if (preflightError != null) {
                failedModelIds += readyModel.pack.id
                Log.w(TAG, "on-device TTS preflight failed, using system TTS", preflightError)
                return fallback(
                    UiText.resource(R.string.tts_fallback_preflight_failed),
                    targetLanguage = routed.targetLanguage
                )
            }
        }

        // 立刻中断上一次播放与推理，防止连续点击卡片时声音重叠或队列积压
        val requestToken = generationToken.incrementAndGet()
        audioPlayer.stop()
        streamingPlayer.stop()

        engineScope.launch {
            if (generationToken.get() != requestToken) return@launch
            runCatching {
                val targetFile = audioCache.resolve(synthText, routedProfile, cacheExtraKey)
                streamSynthesizeAndCache(
                    text = synthText,
                    profile = routedProfile,
                    modelStatus = readyModel,
                    targetLanguage = routed.targetLanguage,
                    targetFile = targetFile,
                    deviceInfo = resolvedDevice,
                    requestToken = requestToken
                )
            }.onFailure { error ->
                if (error is EspeakDataUnavailableException) {
                    Log.w(TAG, "espeak-ng-data is not ready yet", error)
                    onFallback(UiText.resource(R.string.tts_fallback_engine_not_ready))
                } else {
                    failedModelIds += readyModel.pack.id
                    evictModelSessions(readyModel.pack.id)
                    Log.w(TAG, "on-device TTS inference failed", error)
                    onFallback(UiText.resource(R.string.tts_fallback_synthesis_failed))
                }
            }
        }
        return OfflineTtsResult.Handled
    }

    override fun warmUp(profile: VoiceProfile) {
        if (profile.engineOrDefault != VoiceEngineType.OFFLINE_NEURAL) return
        engineScope.launch {
            val readyModel = modelManager.findReadyModel(profile.modelId) ?: return@launch
            val warmLang = readyModel.supportedLanguages.firstOrNull() ?: currentAppLanguageTag()
            val sessionKey = buildSessionKey(readyModel, warmLang)
            if (sessionPool.contains(sessionKey)) return@launch
            if (!readyModel.pack.format.isRuntimeSupported) return@launch
            if (failedModelIds.contains(readyModel.pack.id)) return@launch
            if (readyModel.runtimeCompatibilityIssue != null) return@launch
            if (!readyModel.hasAvailableEspeakData(appContext)) return@launch
            runCatching {
                ensureLegacyModelPrepared(readyModel)
                getOrCreateTts(readyModel, warmLang)
                Log.d(TAG, "端侧 TTS 模型预热完成: ${readyModel.pack.id}")
            }.onFailure { error ->
                Log.w(TAG, "端侧 TTS 模型预热失败: ${readyModel.pack.id}", error)
            }
        }
    }

    override fun stop() {
        generationToken.incrementAndGet()
        audioPlayer.stop()
        streamingPlayer.stop()
    }

    /**
     * 只合成到缓存、不播放，供一键生成/自动生成使用；失败返回 null。
     * 串行执行在引擎单线程调度器上，命中缓存的文本会直接返回已有文件。
     */
    override suspend fun generateToCache(text: String, profile: VoiceProfile): File? =
        withContext(engineDispatcher) {
            val decision = resolveRoute(text, profile)
            if (decision !is TtsLanguageModelRouter.RouteDecision.UseOfflineModel) {
                return@withContext null
            }
            val readyModel = decision.model
            val synthText = decision.synthesizedText.trim()
            if (synthText.isEmpty()) return@withContext null

            val routedProfile =
                profile.copy(modelId = readyModel.pack.id, speakerId = decision.speakerId)
            val sessionKey = buildSessionKey(readyModel, decision.targetLanguage)
            val cacheExtraKey =
                buildCacheExtraKey(readyModel, decision.targetLanguage, decision.speakerId)
            audioCache.getIfExists(synthText, routedProfile, cacheExtraKey)
                ?.let { return@withContext it }

            if (!readyModel.pack.format.isRuntimeSupported) return@withContext null
            if (failedModelIds.contains(readyModel.pack.id)) return@withContext null
            if (readyModel.runtimeCompatibilityIssue != null) return@withContext null
            if (!readyModel.hasAvailableEspeakData(appContext)) return@withContext null

            if (!sessionPool.contains(sessionKey)) {
                runCatching {
                    ensureLegacyModelPrepared(readyModel)
                    validateRuntimePreflight(readyModel)
                }.onFailure { error ->
                    failedModelIds += readyModel.pack.id
                    Log.w(TAG, "端侧 TTS 模型运行前校验失败，跳过预生成", error)
                    return@withContext null
                }
            }

            val targetFile = audioCache.resolve(synthText, routedProfile, cacheExtraKey)
            runCatching {
                synthesizeToCacheOnly(
                    text = synthText,
                    profile = routedProfile,
                    modelStatus = readyModel,
                    targetLanguage = decision.targetLanguage,
                    targetFile = targetFile
                )
            }.onFailure { error ->
                if (error is EspeakDataUnavailableException) {
                    Log.w(TAG, "espeak-ng-data 未就绪，跳过预生成", error)
                } else {
                    failedModelIds += readyModel.pack.id
                    evictModelSessions(readyModel.pack.id)
                    Log.w(TAG, "端侧 TTS 预生成失败", error)
                }
            }.getOrNull()
        }

    override fun evictModel(modelId: String) {
        failedModelIds.remove(modelId)
        engineScope.launch {
            evictModelSessions(modelId)
        }
    }

    /**
     * 使用纯默认参数为指定端侧模型生成固定预览音频（保存至 `<modelDir>/preview.wav`），
     * 不受下方自定义音色滑块影响；已存在时直接复用。
     */
    override suspend fun generateModelPreview(modelId: String): File? =
        withContext(engineDispatcher) {
            val readyModel = modelManager.findReadyModel(modelId) ?: return@withContext null
            if (readyModel.hasPreviewAudio) {
                return@withContext readyModel.previewAudioFile
            }
            if (findModelUsabilityError(readyModel) != null) {
                return@withContext null
            }

            val previewLang = resolveModelPreviewLanguageTag(readyModel)
            val rawSentence = resolveModelPreviewSentence(appContext, readyModel, previewLang)
            val cleaned = TtsTextPreprocessor.stripNonSpeechSymbols(rawSentence)
            val normalized = TtsTextNormalizer.normalize(cleaned, 0.5f, previewLang).trim()
            val synthText =
                if (canonicalLanguageBucket(previewLang) == "zh" && !readyModel.supportsTraditionalChineseNatively()) {
                    TtsTextPreprocessor.toSimplifiedChinese(normalized)
                } else {
                    normalized
                }.trim()
            if (synthText.isEmpty()) return@withContext null

            val sessionKey = buildSessionKey(readyModel, previewLang)
            if (!sessionPool.contains(sessionKey)) {
                runCatching {
                    ensureLegacyModelPrepared(readyModel)
                    validateRuntimePreflight(readyModel)
                }.onFailure { error ->
                    Log.w(TAG, "模型预览运行前校验失败: $modelId", error)
                    return@withContext null
                }
            }

            val neutralProfile = VoiceProfile.neutralModelPreviewProfile(
                modelId = readyModel.pack.id, speakerId = readyModel.pack.defaultSpeakerId
            )
            runCatching {
                val tts = getOrCreateTts(readyModel, previewLang)
                val speakerCount =
                    tts.numSpeakers().takeIf { it > 0 } ?: readyModel.pack.speakerCount
                val sid = if (speakerCount <= 1) {
                    0
                } else {
                    neutralProfile.speakerId.coerceIn(0, speakerCount - 1)
                }
                val audio = tts.generate(text = synthText, sid = sid, speed = 1.0f)
                audioCache.writeWavAtomically(
                    readyModel.previewAudioFile, audio.samples, audio.sampleRate
                )
            }.onFailure { error ->
                Log.w(TAG, "生成模型预览音频失败: $modelId", error)
            }.getOrNull()
        }

    override fun shutdown() {
        stop()
        runCatching { appContext.unregisterComponentCallbacks(memoryCallbacks) }
        sessionPool.clear()
        streamingPlayer.shutdown()
        engineScope.cancel()
        engineDispatcher.close()
    }

    private fun resolveRoute(
        text: String, profile: VoiceProfile
    ): TtsLanguageModelRouter.RouteDecision {
        return TtsLanguageModelRouter.resolve(
            text = text,
            profile = profile,
            ttsLanguageOption = currentSettings.ttsLanguage,
            appLanguageTag = currentAppLanguageTag(),
            installedModels = modelManager.getModelStatuses(),
            normalizeModelId = modelManager::normalizeModelId,
            isModelUsable = { status -> findModelUsabilityError(status) == null })
    }

    private fun handleRouteFallback(
        decision: TtsLanguageModelRouter.RouteDecision.FallbackToSystemTts
    ): OfflineTtsResult.Fallback {
        return when (decision.reason) {
            TtsLanguageModelRouter.FallbackReason.NO_MODEL_FOR_LANGUAGE -> {
                val uiLocale = Locale.forLanguageTag(currentAppLanguageTag())
                val langName = TtsLanguageResolver.displayName(
                    Locale.forLanguageTag(decision.targetLanguage), uiLocale
                )
                fallback(
                    message = UiText.resource(
                        R.string.tts_fallback_language_unsupported, langName
                    ),
                    logMessage = "No installed offline TTS model supports '${decision.targetLanguage}', auto-fallback to system TTS",
                    targetLanguage = decision.targetLanguage
                )
            }

            TtsLanguageModelRouter.FallbackReason.MODEL_UNUSABLE -> {
                val primary = decision.primaryModel
                val errorMessage = primary?.let { findModelUsabilityError(it) }
                    ?: UiText.resource(R.string.tts_fallback_model_failed)
                fallback(errorMessage, targetLanguage = decision.targetLanguage)
            }

            TtsLanguageModelRouter.FallbackReason.NO_INSTALLED_MODEL -> {
                fallback(
                    message = UiText.resource(R.string.tts_fallback_model_not_installed),
                    logMessage = "on-device TTS model is not installed, using system TTS",
                    targetLanguage = decision.targetLanguage
                )
            }
        }
    }

    /** 纯函数检查模型是否可执行（无 Toast 副作用，可供路由器过滤候选列表）。 */
    private fun findModelUsabilityError(readyModel: OfflineVoiceModelStatus): UiText? {
        if (!readyModel.pack.format.isRuntimeSupported) {
            return UiText.resource(R.string.tts_fallback_format_unsupported)
        }
        if (failedModelIds.contains(readyModel.pack.id)) {
            return UiText.resource(R.string.tts_fallback_model_failed)
        }
        val compatibilityIssue = readyModel.runtimeCompatibilityIssue
        if (compatibilityIssue != null) {
            return UiText.resource(R.string.tts_fallback_compatibility, compatibilityIssue)
        }
        if (!readyModel.hasAvailableEspeakData(appContext)) {
            return UiText.resource(R.string.tts_fallback_engine_missing)
        }
        return null
    }

    private fun buildSessionKey(
        modelStatus: OfflineVoiceModelStatus, targetLanguage: String
    ): String {
        if (modelStatus.pack.format == OfflineVoiceModelFormat.KOKORO) {
            val lang = resolveKokoroLangParam(modelStatus, targetLanguage)
            if (lang.isNotEmpty() && modelStatus.supportedLanguages.size > 1) {
                return "${modelStatus.pack.id}:$lang"
            }
        }
        return modelStatus.pack.id
    }

    private fun resolveKokoroLangParam(
        modelStatus: OfflineVoiceModelStatus, targetLanguage: String
    ): String {
        val hasLexicons = modelStatus.directory.resolveLexicons().isNotEmpty()
        if (hasLexicons && modelStatus.supportsCodeSwitching) {
            // sherpa-onnx KokoroMultiLangLexicon 在 lexicon 非空且 lang 为空时，
            // 可在同一会话内同时使用 lexicon-zh + lexicon-us-en（OOV 自动走 espeak-ng）。
            return ""
        }
        val kokoroLangSource = if (modelStatus.supportedLanguages.size > 1) {
            targetLanguage
        } else {
            modelStatus.languageTag ?: targetLanguage
        }
        return kokoroLangSource.toSherpaKokoroLanguage()
    }

    private fun buildCacheExtraKey(
        modelStatus: OfflineVoiceModelStatus, targetLanguage: String, speakerId: Int
    ): String {
        val langPart = if (modelStatus.pack.format == OfflineVoiceModelFormat.KOKORO) {
            targetLanguage.toSherpaKokoroLanguage()
        } else {
            canonicalLanguageBucket(targetLanguage).orEmpty()
        }
        return "sherpa|${modelStatus.pack.id}|${modelStatus.pack.format.name}|$langPart|$speakerId"
    }

    private fun streamSynthesizeAndCache(
        text: String,
        profile: VoiceProfile,
        modelStatus: OfflineVoiceModelStatus,
        targetLanguage: String,
        targetFile: File,
        deviceInfo: AudioDeviceInfo?,
        requestToken: Int
    ) {
        val params = profile.toTtsParams()
        val speed = (1f / params.speechRate).coerceIn(0.75f, 1.35f)
        val tts = getOrCreateTts(modelStatus, targetLanguage)
        if (generationToken.get() != requestToken) return

        val speakerId = resolveSpeakerId(profile, modelStatus.pack, tts)
        val sampleRate = tts.sampleRate()
        val streamProcessor = VoiceAudioProcessor.StreamProcessor(profile)
        val collectedChunks = mutableListOf<FloatArray>()

        var session: StreamingSpeechPlayer.Session? = null
        var cancelled = false
        val callback = SherpaAudioChunkCallback { rawChunk ->
            if (generationToken.get() != requestToken) {
                cancelled = true
                return@SherpaAudioChunkCallback 0
            }
            if (rawChunk.isEmpty()) return@SherpaAudioChunkCallback 1

            val processed = streamProcessor.process(rawChunk)
            collectedChunks.add(processed)

            val activeSession = session ?: streamingPlayer.openSession(sampleRate, deviceInfo)
                ?.also { session = it }
            if (activeSession != null && !streamingPlayer.writeSamples(activeSession, processed)) {
                cancelled = true
                return@SherpaAudioChunkCallback 0
            }
            if (generationToken.get() != requestToken) {
                cancelled = true
                return@SherpaAudioChunkCallback 0
            }
            1
        }
        try {
            val generated = tts.generateWithCallback(
                text = text, sid = speakerId, speed = speed, callback = callback
            )

            // 兜底：部分后端若未触发回调但返回了完整样本，补做一次流式输出
            if (!cancelled && collectedChunks.isEmpty() && generated.samples.isNotEmpty()) {
                val processed = streamProcessor.process(generated.samples)
                collectedChunks.add(processed)
                val activeSession =
                    session ?: streamingPlayer.openSession(generated.sampleRate.takeIf { it > 0 }
                        ?: sampleRate, deviceInfo)?.also { session = it }
                if (activeSession != null && !streamingPlayer.writeSamples(
                        activeSession, processed
                    )
                ) {
                    cancelled = true
                }
            }
        } finally {
            val finalCancelled = cancelled || generationToken.get() != requestToken
            session?.let { streamingPlayer.closeSession(it, drain = !finalCancelled) }
        }

        if (!cancelled && generationToken.get() == requestToken && collectedChunks.isNotEmpty()) {
            audioCache.writeWavAtomically(targetFile, collectedChunks, sampleRate)
        }
    }

    private fun synthesizeToCacheOnly(
        text: String,
        profile: VoiceProfile,
        modelStatus: OfflineVoiceModelStatus,
        targetLanguage: String,
        targetFile: File
    ): File? {
        val params = profile.toTtsParams()
        val speed = (1f / params.speechRate).coerceIn(0.75f, 1.35f)
        val tts = getOrCreateTts(modelStatus, targetLanguage)
        val speakerId = resolveSpeakerId(profile, modelStatus.pack, tts)
        val audio = tts.generate(text = text, sid = speakerId, speed = speed)
        val processedSamples = VoiceAudioProcessor.process(audio.samples, profile)
        return audioCache.writeWavAtomically(targetFile, processedSamples, audio.sampleRate)
    }

    /**
     * 兼容旧版已安装的 KIGVPK 或未补齐元数据的 Piper 目录：在首次加载前就地补全 ONNX 元数据与 tokens.txt。
     */
    private fun ensureLegacyModelPrepared(modelStatus: OfflineVoiceModelStatus) {
        if (modelStatus.pack.format != OfflineVoiceModelFormat.KIGVPK && modelStatus.pack.format != OfflineVoiceModelFormat.PIPER) {
            return
        }
        val modelDir = modelStatus.directory
        val configJson = modelDir.listFiles()?.firstOrNull {
            it.isFile && it.name.endsWith(".onnx.json", ignoreCase = true)
        } ?: return
        val modelFile = modelStatus.resolveModelFile("modelFile", "model.onnx")
        if (!modelFile.isFile) return
        val dictFile =
            File(modelDir, "phonemizer.dict").takeIf { it.isFile } ?: modelDir.listFiles()
                ?.firstOrNull {
                    it.isFile && it.name.endsWith(".dict", ignoreCase = true)
                }
        OnnxMetadataPatcher.preparePiperPackage(
            onnxFile = modelFile,
            configJsonFile = configJson,
            targetDir = modelDir,
            dictFile = dictFile
        )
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
        val modelFile = modelStatus.resolveModelFile("modelFile", "model.onnx")
        modelFile.requireReadableModelFile(modelFile.name)

        when (modelStatus.pack.format) {
            OfflineVoiceModelFormat.VITS -> {
                modelStatus.resolveModelFile("tokensFile", "tokens.txt")
                    .requireReadableTextFile("tokens.txt")
                modelStatus.resolveModelFile("lexiconFile", "lexicon.txt")
                    .requireReadableTextFile("lexicon.txt")
            }

            OfflineVoiceModelFormat.PIPER, OfflineVoiceModelFormat.KIGVPK -> {
                modelStatus.resolveModelFile("tokensFile", "tokens.txt")
                    .requireReadableTextFile("tokens.txt")
                if (modelStatus.requiresEspeakData) {
                    requireEspeakDataDir(modelDir)
                } else {
                    val lexicon = modelDir.resolveLexicons()
                    if (lexicon.isEmpty()) {
                        error("Piper/KIGVPK 字典模型缺少 lexicon.txt：$modelDir")
                    }
                }
            }

            OfflineVoiceModelFormat.KOKORO -> {
                modelStatus.resolveModelFile("tokensFile", "tokens.txt")
                    .requireReadableTextFile("tokens.txt")
                modelStatus.resolveModelFile("voicesFile", "voices.bin")
                    .requireReadableModelFile("voices.bin")
                requireEspeakDataDir(modelDir)
            }

            OfflineVoiceModelFormat.MATCHA -> {
                modelStatus.resolveModelFile("vocoderFile", "vocoder.onnx")
                    .requireReadableModelFile("vocoder.onnx")
                modelStatus.resolveModelFile("tokensFile", "tokens.txt")
                    .requireReadableTextFile("tokens.txt")
                if (modelStatus.requiresEspeakData) {
                    requireEspeakDataDir(modelDir)
                }
            }

            OfflineVoiceModelFormat.KITTEN -> {
                modelStatus.resolveModelFile("tokensFile", "tokens.txt")
                    .requireReadableTextFile("tokens.txt")
                modelStatus.resolveModelFile("voicesFile", "voices.bin")
                    .requireReadableModelFile("voices.bin")
                requireEspeakDataDir(modelDir)
            }

            OfflineVoiceModelFormat.UNSUPPORTED -> error("Unsupported on-device TTS model format")
        }
    }

    private fun resolveEspeakDataDir(modelDir: File, allowGlobalFallback: Boolean): String {
        val local = File(modelDir, "espeak-ng-data")
        if (SmartModelDetector.isValidEspeakDataDir(local)) {
            return local.absolutePath
        }
        if (!allowGlobalFallback) return ""
        return EspeakData.ensure(appContext)?.absolutePath.orEmpty()
    }

    private fun requireEspeakDataDir(modelDir: File): String {
        val resolved = resolveEspeakDataDir(modelDir, allowGlobalFallback = true)
        if (resolved.isEmpty()) {
            throw EspeakDataUnavailableException("espeak-ng-data 不可用")
        }
        return resolved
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

    private fun getOrCreateTts(
        modelStatus: OfflineVoiceModelStatus, targetLanguage: String
    ): OfflineTts {
        val sessionKey = buildSessionKey(modelStatus, targetLanguage)
        sessionPool.get(sessionKey)?.let { return it }

        val modelDir = modelStatus.directory
        ensureLegacyModelPrepared(modelStatus)
        validateRuntimePreflight(modelStatus)
        val numThreads = TtsRuntimeTuning.recommendedCpuThreads()
        val modelFile = modelStatus.resolveModelFile("modelFile", "model.onnx")
        val tokensFile = modelStatus.resolveModelFile("tokensFile", "tokens.txt")
        val dictDir = File(modelDir, "dict").takeIf { it.isDirectory }?.absolutePath.orEmpty()

        val modelConfig = when (modelStatus.pack.format) {
            OfflineVoiceModelFormat.VITS -> {
                val vitsConfig = OfflineTtsVitsModelConfig(
                    model = modelFile.absolutePath,
                    lexicon = modelDir.resolveLexicons(),
                    tokens = tokensFile.absolutePath,
                    dataDir = resolveEspeakDataDir(
                        modelDir, allowGlobalFallback = modelStatus.requiresEspeakData
                    ),
                    dictDir = dictDir
                )
                OfflineTtsModelConfig(
                    vits = vitsConfig, numThreads = numThreads, debug = false, provider = "cpu"
                )
            }

            OfflineVoiceModelFormat.PIPER, OfflineVoiceModelFormat.KIGVPK -> {
                val piperConfig = OfflineTtsVitsModelConfig(
                    model = modelFile.absolutePath,
                    lexicon = modelDir.resolveLexicons(),
                    tokens = tokensFile.absolutePath,
                    dataDir = if (modelStatus.requiresEspeakData) {
                        requireEspeakDataDir(modelDir)
                    } else {
                        ""
                    },
                    dictDir = dictDir
                )
                OfflineTtsModelConfig(
                    vits = piperConfig, numThreads = numThreads, debug = false, provider = "cpu"
                )
            }

            OfflineVoiceModelFormat.KOKORO -> {
                val voicesFile = modelStatus.resolveModelFile("voicesFile", "voices.bin")
                val kokoroConfig = OfflineTtsKokoroModelConfig(
                    model = modelFile.absolutePath,
                    voices = voicesFile.absolutePath,
                    tokens = tokensFile.absolutePath,
                    dataDir = requireEspeakDataDir(modelDir),
                    lexicon = modelDir.resolveLexicons(),
                    lang = resolveKokoroLangParam(modelStatus, targetLanguage),
                    dictDir = dictDir
                )
                OfflineTtsModelConfig(
                    kokoro = kokoroConfig, numThreads = numThreads, debug = false, provider = "cpu"
                )
            }

            OfflineVoiceModelFormat.MATCHA -> {
                val vocoderFile = modelStatus.resolveModelFile("vocoderFile", "vocoder.onnx")
                val matchaConfig = OfflineTtsMatchaModelConfig(
                    acousticModel = modelFile.absolutePath,
                    vocoder = vocoderFile.absolutePath,
                    lexicon = modelDir.resolveLexicons(),
                    tokens = tokensFile.absolutePath,
                    dataDir = resolveEspeakDataDir(
                        modelDir, allowGlobalFallback = modelStatus.requiresEspeakData
                    ),
                    dictDir = dictDir
                )
                OfflineTtsModelConfig(
                    matcha = matchaConfig, numThreads = numThreads, debug = false, provider = "cpu"
                )
            }

            OfflineVoiceModelFormat.KITTEN -> {
                val voicesFile = modelStatus.resolveModelFile("voicesFile", "voices.bin")
                val kittenConfig = OfflineTtsKittenModelConfig(
                    model = modelFile.absolutePath,
                    voices = voicesFile.absolutePath,
                    tokens = tokensFile.absolutePath,
                    dataDir = requireEspeakDataDir(modelDir)
                )
                OfflineTtsModelConfig(
                    kitten = kittenConfig, numThreads = numThreads, debug = false, provider = "cpu"
                )
            }

            OfflineVoiceModelFormat.UNSUPPORTED -> error("Unsupported on-device TTS model format")
        }
        val config = OfflineTtsConfig(
            model = modelConfig,
            ruleFsts = modelDir.resolveRuleFsts(),
            ruleFars = modelDir.resolveRuleFars(),
            maxNumSentences = 1
        )

        return OfflineTts(assetManager = null, config = config).also {
            sessionPool.put(sessionKey, it)
        }
    }

    private fun evictModelSessions(modelId: String) {
        sessionPool.removeWhere { key -> key == modelId || key.startsWith("$modelId:") }
    }

    private fun releaseTtsInstance(tts: OfflineTts) {
        runCatching { tts.free() }.onFailure { Log.w(TAG, "释放端侧 TTS 模型失败", it) }
    }

    private fun fallback(
        message: UiText, logMessage: String = message.toString(), targetLanguage: String? = null
    ): OfflineTtsResult.Fallback {
        Log.i(TAG, logMessage)
        onFallback(message)
        return OfflineTtsResult.Fallback(message = message, targetLanguage = targetLanguage)
    }

    private fun resolveModelPreviewLanguageTag(modelStatus: OfflineVoiceModelStatus): String {
        val primary = modelStatus.supportedLanguages.firstOrNull().orEmpty()
        return when {
            primary.equals("zh-TW", ignoreCase = true) || primary.equals(
                "zh-HK",
                ignoreCase = true
            ) -> "zh-TW"

            canonicalLanguageBucket(primary) == "zh" -> "zh-CN"
            canonicalLanguageBucket(primary) == "ja" -> "ja"
            canonicalLanguageBucket(primary) == "en" -> "en"
            else -> currentAppLanguageTag()
        }
    }

    private fun resolveModelPreviewSentence(
        context: Context, modelStatus: OfflineVoiceModelStatus, targetTag: String
    ): String {
        val localizedContext = AppLocaleStore.currentLocalizedContext(context)
        if (modelStatus.isLanguageUnknown) {
            return localizedContext.getString(R.string.voice_preview_text)
        }
        return runCatching {
            val config = Configuration(context.resources.configuration)
            config.setLocale(Locale.forLanguageTag(targetTag))
            context.createConfigurationContext(config).getString(R.string.voice_preview_text)
        }.getOrElse { localizedContext.getString(R.string.voice_preview_text) }
    }

    private fun currentAppLanguageTag(): String {
        return AppLocaleStore.readTag(appContext) ?: AppLocaleStore.systemLanguageTag(appContext)
    }

    @Suppress("UNCHECKED_CAST")
    private val currentSettings: AppSettings
        get() = (settingsRepository.settings as StateFlow<AppSettings>).value

    private fun resolvePreferredDevice(): AudioDeviceInfo? {
        return playbackDeviceProvider.resolveAudioDeviceInfo(currentSettings.playbackDeviceId)
    }

    private companion object {
        private const val TAG = "OfflineNeuralTts"

        private fun Int.floorMod(other: Int): Int {
            val result = this % other
            return if (result < 0) result + other else result
        }
    }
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
    get() = this != OfflineVoiceModelFormat.UNSUPPORTED

/**
 * sherpa-onnx JNI 层通过 GetMethodID 直接查找精确签名 `invoke([F)Ljava/lang/Integer;`。
 * Kotlin 2.x 的 invokedynamic lambda 仅生成擦除后的 `invoke(Object): Object`，会触发 NoSuchMethodError。
 * 使用显式具名类实现 Function1<FloatArray, Int>，确保字节码中存在精确的 invoke([F)Ljava/lang/Integer; 方法。
 */
internal class SherpaAudioChunkCallback(
    private val onChunk: (FloatArray) -> Int
) : Function1<FloatArray, Int> {
    override fun invoke(samples: FloatArray): Int = onChunk(samples)
}

/** Sherpa-ONNX Kokoro 需要明确的语言代码，不能继续传空字符串。 */
private fun String?.toSherpaKokoroLanguage(): String {
    val language = Locale.forLanguageTag(this.orEmpty()).language.lowercase(Locale.ROOT)
    return when (language) {
        "en" -> "en-us"
        "zh", "ja" -> language
        else -> "en-us"
    }
}
