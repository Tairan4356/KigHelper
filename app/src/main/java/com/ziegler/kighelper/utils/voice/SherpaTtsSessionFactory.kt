package com.ziegler.kighelper.utils.voice

import android.content.Context
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKittenModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsKokoroModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsMatchaModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import com.lhtstudio.kigtts.app.data.EspeakData
import com.lhtstudio.kigtts.app.data.EspeakDataUnavailableException
import com.ziegler.kighelper.i18n.resolve
import java.io.File
import java.util.Locale

/**
 * 负责 sherpa-onnx 端侧会话的运行前校验、旧模型就地准备与 [OfflineTts] 实例构建。
 */
internal class SherpaTtsSessionFactory(private val appContext: Context) {

    fun buildSessionKey(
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

    fun resolveKokoroLangParam(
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

    /**
     * 兼容旧版已安装的 KIGVPK 或未补齐元数据的 Piper 目录：在首次加载前就地补全 ONNX 元数据与 tokens.txt。
     */
    fun ensureLegacyModelPrepared(modelStatus: OfflineVoiceModelStatus) {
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
        PiperPackagePreparer.preparePiperPackage(
            onnxFile = modelFile,
            configJsonFile = configJson,
            targetDir = modelDir,
            dictFile = dictFile
        )
    }

    fun validateRuntimePreflight(modelStatus: OfflineVoiceModelStatus) {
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

    fun createSession(
        modelStatus: OfflineVoiceModelStatus, targetLanguage: String
    ): OfflineTts {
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
        return OfflineTts(assetManager = null, config = config)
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

internal fun File.resolveLexicons(): String {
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

internal val OfflineVoiceModelFormat.isRuntimeSupported: Boolean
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
internal fun String?.toSherpaKokoroLanguage(): String {
    val language = Locale.forLanguageTag(this.orEmpty()).language.lowercase(Locale.ROOT)
    return when (language) {
        "en" -> "en-us"
        "zh", "ja" -> language
        else -> "en-us"
    }
}
