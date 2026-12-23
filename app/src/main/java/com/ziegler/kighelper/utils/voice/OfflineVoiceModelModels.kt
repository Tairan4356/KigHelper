package com.ziegler.kighelper.utils.voice

import android.content.Context
import androidx.annotation.StringRes
import com.google.gson.JsonParser
import com.lhtstudio.kigtts.app.data.EspeakData
import com.ziegler.kighelper.R
import com.ziegler.kighelper.data.voice.SharedVoiceModelRef
import com.ziegler.kighelper.i18n.UiText
import java.io.File
import java.security.MessageDigest

internal data class CustomVoiceModelRecord(
    val id: String,
    val name: String,
    val directoryName: String,
    val format: OfflineVoiceModelFormat? = null,
    val requiredFiles: List<String>? = null,
    val speakerCount: Int = 1,
    val defaultSpeakerId: Int = 0,
    val languageTag: String? = null,
    val supportedLanguages: List<String>? = null,
    val supportsCodeSwitching: Boolean = false
) {
    fun toPack(): OfflineVoiceModelPack {
        val resolvedFormat = format ?: when {
            name.contains("matcha", ignoreCase = true) -> OfflineVoiceModelFormat.MATCHA
            name.contains("kitten", ignoreCase = true) -> OfflineVoiceModelFormat.KITTEN
            name.contains("kokoro", ignoreCase = true) -> OfflineVoiceModelFormat.KOKORO
            name.contains("piper", ignoreCase = true) -> OfflineVoiceModelFormat.PIPER
            else -> OfflineVoiceModelFormat.VITS
        }
        val compatibleFormat =
            if (resolvedFormat == OfflineVoiceModelFormat.UNSUPPORTED && name.contains(
                    "piper", ignoreCase = true
                )
            ) {
                OfflineVoiceModelFormat.PIPER
            } else {
                resolvedFormat
            }
        val baseRequiredFiles = if (compatibleFormat == resolvedFormat) {
            requiredFiles ?: compatibleFormat.defaultRequiredFiles()
        } else {
            compatibleFormat.defaultRequiredFiles()
        }
        // espeak-ng-data 已支持全局共享复用，不再强制要求每个模型目录重复存放
        val normalizedRequiredFiles = baseRequiredFiles.filterNot { it == "espeak-ng-data" }
        val resolvedLanguages =
            supportedLanguages?.filter { it.isNotBlank() }?.distinct()?.takeIf { it.isNotEmpty() }
                ?: listOfNotNull(languageTag?.takeIf { it.isNotBlank() })
        return OfflineVoiceModelPack(
            id = id,
            name = name,
            directoryName = directoryName,
            description = "",
            descriptionRes = R.string.voice_model_imported_description,
            requiredFiles = normalizedRequiredFiles,
            format = compatibleFormat,
            speakerCount = speakerCount,
            defaultSpeakerId = defaultSpeakerId,
            usesJieba = false,
            languageTag = languageTag ?: resolvedLanguages.firstOrNull(),
            supportedLanguages = resolvedLanguages,
            supportsCodeSwitching = supportsCodeSwitching || (resolvedLanguages.any {
                it.startsWith("zh", ignoreCase = true)
            } && resolvedLanguages.any { it.startsWith("en", ignoreCase = true) })
        )
    }
}

data class SpeakerMeta(
    val id: Int,
    val name: String,
    val languageTag: String? = null,
    val tags: List<String> = emptyList()
)

enum class OfflineVoiceModelFormat(@field:StringRes val labelRes: Int) {
    VITS(R.string.voice_format_vits), PIPER(R.string.voice_format_piper), KOKORO(R.string.voice_format_kokoro), MATCHA(
        R.string.voice_format_matcha
    ),
    KITTEN(R.string.voice_format_kitten), KIGVPK(R.string.voice_format_kigvpk), UNSUPPORTED(R.string.voice_format_unsupported);
}

data class OfflineVoiceModelPack(
    val id: String,
    val name: String,
    val directoryName: String,
    val description: String,
    @field:StringRes val descriptionRes: Int? = null,
    val requiredFiles: List<String>,
    val format: OfflineVoiceModelFormat = OfflineVoiceModelFormat.VITS,
    val speakerCount: Int = 1,
    val defaultSpeakerId: Int = 0,
    val usesJieba: Boolean = false,
    val languageTag: String? = null,
    val supportedLanguages: List<String> = listOfNotNull(languageTag),
    val supportsCodeSwitching: Boolean = false,
    val speakers: List<SpeakerMeta> = emptyList(),
    val localizedNames: Map<String, String> = emptyMap(),
    val localizedDescriptions: Map<String, String> = emptyMap()
) {
    val supportsSpeakerSelection: Boolean
        get() = speakerCount > 1

    fun speakerMeta(speakerId: Int): SpeakerMeta? {
        return speakers.firstOrNull { it.id == speakerId }
    }

    fun displayNameFor(localeTag: String): String {
        return resolveLocalizedText(localizedNames, localeTag) ?: name
    }

    fun descriptionFor(localeTag: String): String? {
        return resolveLocalizedText(localizedDescriptions, localeTag)
            ?: description.takeIf { it.isNotBlank() }
    }

    private fun resolveLocalizedText(map: Map<String, String>, localeTag: String): String? {
        if (map.isEmpty()) return null
        val normalized = localeTag.replace('_', '-').trim()
        map.entries.firstOrNull {
            it.key.equals(normalized, ignoreCase = true)
        }?.value?.takeIf { it.isNotBlank() }?.let { return it }
        val langOnly = normalized.substringBefore('-')
        map.entries.firstOrNull {
            it.key.equals(langOnly, ignoreCase = true) || it.key.startsWith(
                "$langOnly-", ignoreCase = true
            )
        }?.value?.takeIf { it.isNotBlank() }?.let { return it }
        return map.entries.firstOrNull {
            it.key.equals("en", ignoreCase = true)
        }?.value?.takeIf { it.isNotBlank() }
    }
}

data class OfflineVoiceModelStatus(
    val pack: OfflineVoiceModelPack,
    val directory: File,
    val missingFiles: List<String>,
    val alias: String? = null
) {
    val isReady: Boolean
        get() = missingFiles.isEmpty()

    val hasAlias: Boolean
        get() = !alias.isNullOrBlank()

    fun originalDisplayName(localeTag: String): String = pack.displayNameFor(localeTag)

    fun primaryDisplayName(localeTag: String): String =
        alias?.takeIf { it.isNotBlank() } ?: originalDisplayName(localeTag)

    val previewAudioFile: File
        get() = File(directory, OfflineVoiceModelManager.MODEL_PREVIEW_FILE_NAME)

    val hasPreviewAudio: Boolean
        get() = previewAudioFile.isFile && previewAudioFile.length() > 0L

    fun modelDirectorySizeBytes(): Long {
        if (!directory.isDirectory) return 0L
        return directory.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    val hasModelWeights: Boolean
        get() = resolveModelFile("modelFile", "model.onnx").exists()

    val isPartiallyInstalled: Boolean
        get() = hasModelWeights && !isReady

    /** 是否依赖 espeak-ng-data 音素前端（可由模型自带目录或应用全局共享目录满足）。 */
    val requiresEspeakData: Boolean
        get() {
            val explicit = File(directory, "config.json").readJsonBooleanField("needsEspeak")
            if (explicit != null) return explicit
            return when (pack.format) {
                OfflineVoiceModelFormat.KOKORO, OfflineVoiceModelFormat.KITTEN -> true
                OfflineVoiceModelFormat.PIPER -> !File(directory, "lexicon.txt").isFile
                OfflineVoiceModelFormat.KIGVPK -> {
                    val cfg = File(directory, "model.onnx.json").takeIf { it.isFile }
                    val parsed = cfg?.let { PiperPackagePreparer.parsePiperConfig(it) }
                    val hasDict = File(directory, "phonemizer.dict").isFile
                    parsed == null || !parsed.phonemeType.equals(
                        "text", ignoreCase = true
                    ) || !hasDict
                }

                OfflineVoiceModelFormat.MATCHA -> {
                    !File(directory, "lexicon.txt").isFile && directory.listFiles()?.none {
                        it.isFile && it.name.startsWith("lexicon", ignoreCase = true)
                    } != false
                }

                OfflineVoiceModelFormat.VITS, OfflineVoiceModelFormat.UNSUPPORTED -> false
            }
        }

    fun hasLocalEspeakData(): Boolean {
        val dataDirName =
            File(directory, "config.json").readJsonStringField("dataDir") ?: "espeak-ng-data"
        return SmartModelDetector.isValidEspeakDataDir(File(directory, dataDirName))
    }

    fun hasAvailableEspeakData(context: Context): Boolean {
        return !requiresEspeakData || hasLocalEspeakData() || EspeakData.isReady(context)
    }

    fun resolveModelFile(configField: String, defaultName: String): File {
        val configured = File(directory, "config.json").readJsonStringField(configField)
        if (!configured.isNullOrBlank()) {
            val candidate = File(directory, configured)
            if (candidate.exists()) return candidate
        }
        return File(directory, defaultName)
    }

    val runtimeCompatibilityIssue: UiText?
        get() {
            if (pack.format == OfflineVoiceModelFormat.UNSUPPORTED) {
                return UiText.resource(R.string.voice_format_unsupported)
            }
            if (!directory.isDirectory) return null
            val detected = SmartModelDetector.detectPackage(directory, pack.name)
            val compatibleFormats = when (pack.format) {
                OfflineVoiceModelFormat.KIGVPK -> setOf(
                    OfflineVoiceModelFormat.KIGVPK,
                    OfflineVoiceModelFormat.PIPER,
                    OfflineVoiceModelFormat.VITS
                )

                OfflineVoiceModelFormat.PIPER -> setOf(
                    OfflineVoiceModelFormat.PIPER,
                    OfflineVoiceModelFormat.KIGVPK,
                    OfflineVoiceModelFormat.VITS
                )

                OfflineVoiceModelFormat.KITTEN -> setOf(
                    OfflineVoiceModelFormat.KITTEN, OfflineVoiceModelFormat.KOKORO
                )

                OfflineVoiceModelFormat.KOKORO -> setOf(
                    OfflineVoiceModelFormat.KOKORO, OfflineVoiceModelFormat.KITTEN
                )

                else -> setOf(pack.format)
            }
            if (detected.isSupported && detected.format !in compatibleFormats) {
                return UiText.resource(
                    R.string.voice_model_format_mismatch,
                    UiText.Resource(detected.format.labelRes),
                    UiText.Resource(pack.format.labelRes)
                )
            }
            return null
        }

    val isRuntimeCompatible: Boolean
        get() = runtimeCompatibilityIssue == null

    /** 新导入模型写入 pack；旧模型从 config.json 补读，避免 Kokoro 继续使用空语言。 */
    val languageTag: String?
        get() = pack.languageTag?.takeIf { it.isNotBlank() } ?: File(
            directory, "config.json"
        ).readJsonStringField("languageTag")

    /**
     * 模型支持的语言标签列表（如 `["zh-CN", "en"]`）。
     * 优先读取 pack 定义，再读取 `config.json`，最后回退到单语言 `languageTag`。
     */
    val supportedLanguages: List<String>
        get() {
            val fromPack = pack.supportedLanguages.filter { it.isNotBlank() }.distinct()
            if (fromPack.isNotEmpty()) return fromPack
            val fromConfig =
                File(directory, "config.json").readJsonStringListField("supportedLanguages")
            if (fromConfig.isNotEmpty()) return fromConfig
            return listOfNotNull(languageTag?.takeIf { it.isNotBlank() })
        }

    val isLanguageUnknown: Boolean
        get() = supportedLanguages.isEmpty()

    val supportsCodeSwitching: Boolean
        get() {
            if (pack.supportsCodeSwitching) return true
            val explicit =
                File(directory, "config.json").readJsonBooleanField("supportsCodeSwitching")
            if (explicit != null) return explicit
            val langs = supportedLanguages.map { canonicalLanguageBucket(it) }.toSet()
            return "zh" in langs && "en" in langs
        }

    fun supportsLanguage(targetLanguageTag: String): Boolean {
        val targetBucket = canonicalLanguageBucket(targetLanguageTag) ?: return false
        return supportedLanguages.any { canonicalLanguageBucket(it) == targetBucket }
    }

    fun supportsTraditionalChineseNatively(): Boolean {
        return supportedLanguages.any { tag ->
            val normalized = tag.replace('_', '-').lowercase()
            normalized == "zh-tw" || normalized == "zh-hk" || normalized == "zh-hant"
        }
    }

    val sourceUrl: String?
        get() = File(directory, "config.json").readJsonStringField("sourceUrl")

    val fileSignatures: List<String>
        get() = listOf(
            "model.onnx", "vocoder.onnx", "tokens.txt", "lexicon.txt", "voices.bin"
        ).mapNotNull { fileName ->
            File(directory, fileName).takeIf { it.isFile && it.length() > 0L }?.signature()
        }

    fun modelFileSignature(): String? {
        return resolveModelFile("modelFile", "model.onnx").takeIf { it.isFile && it.length() > 0L }
            ?.signature()
    }

    fun toSharedModelRef(): SharedVoiceModelRef {
        return SharedVoiceModelRef(
            modelId = pack.id,
            name = pack.name,
            format = pack.format.name,
            sourceUrl = sourceUrl,
            modelFileSignature = modelFileSignature(),
            fileSignatures = fileSignatures
        )
    }
}

data class RemoteVoiceModelCatalogEntry(
    val pack: OfflineVoiceModelPack,
    val licenseName: String,
    val sourceName: String,
    val sourceUrl: String,
    val files: List<RemoteVoiceModelFile> = emptyList(),
    val archiveUrl: String? = null,
    val mirrorUrls: List<String> = emptyList(),
    val sizeBytes: Long? = null,
    val sha256: String? = null,
    val checksumKey: String? = null,
    val licenseUrl: String? = null,
    val recommended: Boolean = false
)

data class RemoteVoiceModelFile(
    val url: String, val outputName: String
)

fun OfflineVoiceModelFormat.defaultRequiredFiles(): List<String> {
    return when (this) {
        OfflineVoiceModelFormat.VITS -> listOf(
            "model.onnx", "lexicon.txt", "tokens.txt", "config.json"
        )

        OfflineVoiceModelFormat.PIPER -> listOf(
            "model.onnx", "tokens.txt", "config.json"
        )

        OfflineVoiceModelFormat.KOKORO -> listOf(
            "model.onnx", "voices.bin", "tokens.txt", "config.json"
        )

        OfflineVoiceModelFormat.MATCHA -> listOf(
            "model.onnx", "vocoder.onnx", "tokens.txt", "config.json"
        )

        OfflineVoiceModelFormat.KITTEN -> listOf(
            "model.onnx", "voices.bin", "tokens.txt", "config.json"
        )

        OfflineVoiceModelFormat.KIGVPK -> listOf("model.onnx", "model.onnx.json")
        OfflineVoiceModelFormat.UNSUPPORTED -> listOf("model.onnx", "config.json")
    }
}

// 只读取文件头部并带上文件大小，避免为百 MB 级模型做完整哈希。
internal fun File.signature(maxBytes: Int = 1024 * 1024): String {
    val digest = MessageDigest.getInstance("SHA-256")
    inputStream().use { input ->
        val buffer = ByteArray(64 * 1024)
        var remaining = maxBytes
        while (remaining > 0) {
            val read = input.read(buffer, 0, minOf(buffer.size, remaining))
            if (read <= 0) break
            digest.update(buffer, 0, read)
            remaining -= read
        }
    }
    val hash = digest.digest().joinToString("") { "%02x".format(it) }
    return "$name:${length()}:$hash"
}

internal fun File.readJsonStringField(fieldName: String): String? {
    if (!isFile) return null
    return runCatching {
        JsonParser.parseString(readText(Charsets.UTF_8)).asJsonObject.get(fieldName)
            ?.takeIf { it.isJsonPrimitive }?.asString?.takeIf { it.isNotBlank() }
    }.getOrNull()
}

internal fun File.readJsonBooleanField(fieldName: String): Boolean? {
    if (!isFile) return null
    return runCatching {
        JsonParser.parseString(readText(Charsets.UTF_8)).asJsonObject.get(fieldName)
            ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean
    }.getOrNull()
}

internal fun File.readJsonStringListField(fieldName: String): List<String> {
    if (!isFile) return emptyList()
    return runCatching {
        JsonParser.parseString(readText(Charsets.UTF_8)).asJsonObject.get(fieldName)
            ?.takeIf { it.isJsonArray }?.asJsonArray?.mapNotNull { elem ->
                elem.takeIf { it.isJsonPrimitive }?.asString?.takeIf { it.isNotBlank() }
            }?.distinct().orEmpty()
    }.getOrDefault(emptyList())
}

/** 将 BCP-47 语言标签归并为主语言桶（zh / en / ja 等）。 */
fun canonicalLanguageBucket(tag: String?): String? {
    val raw = tag?.replace('_', '-')?.trim()?.lowercase().orEmpty()
    if (raw.isEmpty()) return null
    return when {
        raw == "zh" || raw.startsWith("zh-") || raw == "cmn" || raw == "chinese" || raw == "mandarin" -> "zh"
        raw == "ja" || raw.startsWith("ja-") || raw == "jpn" || raw == "japanese" -> "ja"
        raw == "en" || raw.startsWith("en-") || raw == "eng" || raw == "english" -> "en"
        else -> raw.substringBefore('-')
    }
}
