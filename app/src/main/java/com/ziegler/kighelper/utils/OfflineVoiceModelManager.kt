package com.ziegler.kighelper.utils

import android.content.Context
import androidx.annotation.StringRes
import androidx.core.content.edit
import com.google.gson.Gson
import com.google.gson.JsonParser
import com.google.gson.reflect.TypeToken
import com.lhtstudio.kigtts.app.data.EspeakData
import com.ziegler.kighelper.R
import com.ziegler.kighelper.data.DEFAULT_OFFLINE_MODEL_ID
import com.ziegler.kighelper.data.LEGACY_DEFAULT_OFFLINE_MODEL_ID
import com.ziegler.kighelper.data.SharedVoiceModelRef
import com.ziegler.kighelper.i18n.AppLocaleStore
import com.ziegler.kighelper.i18n.UiText
import java.io.File
import java.security.MessageDigest
import java.util.UUID

/**
 * 管理端侧 TTS 模型包的文件布局。
 *
 * 本应用只维护上游模型文件链接和本地安装目录，不内置、不再分发训练好的模型文件。
 */
class OfflineVoiceModelManager(context: Context) {
    private val appContext = context.applicationContext
    private val modelRoot = File(context.applicationContext.filesDir, MODEL_ROOT_DIR)
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val gson = Gson()
    private val customModelListType = object : TypeToken<List<CustomVoiceModelRecord>>() {}.type

    fun getModelStatuses(forceRefresh: Boolean = false): List<OfflineVoiceModelStatus> {
        val rootPath = modelRoot.absolutePath
        if (!forceRefresh) {
            cachedStatuses?.takeIf { it.first == rootPath }?.let { return it.second }
        }
        val statuses = supportedModels().map { pack ->
            val directory = File(modelRoot, pack.directoryName)
            val missingFiles = pack.requiredFiles.filterNot { File(directory, it).exists() }
            OfflineVoiceModelStatus(
                pack = pack, directory = directory, missingFiles = missingFiles
            )
        }
        cachedStatuses = rootPath to statuses
        return statuses
    }

    fun invalidateCache() {
        OfflineVoiceModelManager.invalidateCache()
    }

    fun findReadyModel(modelId: String?): OfflineVoiceModelStatus? {
        val normalizedModelId = normalizeModelId(modelId)
        return getModelStatuses().firstOrNull { status ->
            status.pack.id == normalizedModelId && status.isReady
        }
    }

    fun getModelStatus(modelId: String?): OfflineVoiceModelStatus? {
        val normalizedModelId = normalizeModelId(modelId)
        return getModelStatuses().firstOrNull { status ->
            status.pack.id == normalizedModelId
        }
    }

    fun normalizeModelId(modelId: String?): String {
        return when (modelId) {
            null, LEGACY_DEFAULT_OFFLINE_MODEL_ID -> DEFAULT_OFFLINE_MODEL_ID
            else -> modelId
        }
    }

    fun buildSharedModelRef(modelId: String?): SharedVoiceModelRef? {
        val status = getModelStatus(modelId) ?: return null
        return status.toSharedModelRef()
    }

    fun resolveSharedModelRef(ref: SharedVoiceModelRef?): OfflineVoiceModelStatus? {
        if (ref == null) return null
        getModelStatus(ref.modelId)?.takeIf { it.isReady && it.isRuntimeCompatible }
            ?.let { return it }

        // 自定义模型在不同设备上的 id 不稳定，所以按强到弱逐级匹配。
        val installed = getModelStatuses().filter { it.isReady && it.isRuntimeCompatible }
        return installed.firstOrNull { status ->
            status.pack.format.name == ref.format && status.modelFileSignature() != null && status.modelFileSignature() == ref.modelFileSignature
        } ?: installed.firstOrNull { status ->
            status.pack.format.name == ref.format && ref.sourceUrl?.isNotBlank() == true && status.sourceUrl == ref.sourceUrl
        } ?: installed.firstOrNull { status ->
            status.pack.format.name == ref.format && status.pack.name == ref.name && status.fileSignatures.any { it in ref.fileSignatures }
        }
    }

    fun registerCustomModel(
        displayName: String,
        format: OfflineVoiceModelFormat,
        requiredFiles: List<String>,
        speakerCount: Int,
        languageTag: String? = null,
        supportedLanguages: List<String> = listOfNotNull(languageTag),
        supportsCodeSwitching: Boolean = false
    ): OfflineVoiceModelStatus {
        val id = "custom_${UUID.randomUUID()}"
        val sanitizedName = displayName.substringBeforeLast('.', displayName).trim().ifEmpty {
            AppLocaleStore.currentLocalizedContext(appContext)
                .getString(R.string.voice_model_imported_default_name)
        }
        val normalizedLanguages = supportedLanguages.filter { it.isNotBlank() }.distinct()
        val record = CustomVoiceModelRecord(
            id = id,
            name = sanitizedName,
            directoryName = id,
            format = format,
            requiredFiles = requiredFiles,
            speakerCount = speakerCount,
            languageTag = languageTag ?: normalizedLanguages.firstOrNull(),
            supportedLanguages = normalizedLanguages.ifEmpty { null },
            supportsCodeSwitching = supportsCodeSwitching
        )
        val records = getCustomModelRecords() + record
        prefs.edit(commit = true) {
            putString(CUSTOM_MODELS_KEY, gson.toJson(records))
        }
        invalidateCache()
        return getModelStatus(id) ?: error("自定义模型注册失败")
    }

    fun isBuiltInModel(modelId: String): Boolean {
        return remoteModelCatalog.any { it.pack.id == modelId }
    }

    fun deleteModel(modelId: String): Boolean {
        val status = getModelStatus(modelId) ?: return false
        status.directory.deleteRecursively()

        if (!isBuiltInModel(modelId)) {
            val records = getCustomModelRecords().filterNot { it.id == modelId }
            prefs.edit(commit = true) {
                putString(CUSTOM_MODELS_KEY, gson.toJson(records))
            }
        }
        invalidateCache()

        return true
    }

    private fun supportedModels(): List<OfflineVoiceModelPack> {
        return remoteModelCatalog.map { it.pack } + getCustomModelRecords().map { it.toPack() }
    }

    private fun getCustomModelRecords(): List<CustomVoiceModelRecord> {
        val json = prefs.getString(CUSTOM_MODELS_KEY, null) ?: return emptyList()
        return runCatching {
            gson.fromJson<List<CustomVoiceModelRecord>>(json, customModelListType).orEmpty()
        }.getOrDefault(emptyList())
    }

    companion object {
        private const val MODEL_ROOT_DIR = "voice_models"
        private const val PREFS_NAME = "offline_voice_models"
        private const val CUSTOM_MODELS_KEY = "custom_models"

        @Volatile
        private var cachedStatuses: Pair<String, List<OfflineVoiceModelStatus>>? = null

        fun invalidateCache() {
            cachedStatuses = null
        }

        private val remoteModelCatalog = listOf(
            RemoteVoiceModelCatalogEntry(
                pack = OfflineVoiceModelPack(
                    id = DEFAULT_OFFLINE_MODEL_ID,
                    name = "Sherpa-ONNX VITS 中文 ll",
                    directoryName = DEFAULT_OFFLINE_MODEL_ID,
                    description = "",
                    descriptionRes = R.string.voice_model_catalog_description,
                    requiredFiles = vitsBasicRequiredFiles(),
                    format = OfflineVoiceModelFormat.VITS,
                    speakerCount = 1,
                    usesJieba = false,
                    languageTag = "zh-CN",
                    supportedLanguages = listOf("zh-CN")
                ),
                licenseName = "Apache-2.0",
                sourceName = "k2-fsa / sherpa-onnx tts-models",
                sourceUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/sherpa-onnx-vits-zh-ll.tar.bz2",
                archiveUrl = "https://gh-proxy.org/https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/sherpa-onnx-vits-zh-ll.tar.bz2"
            )
        )

        private fun vitsBasicRequiredFiles() = listOf(
            "model.onnx", "lexicon.txt", "tokens.txt", "config.json"
        )
    }

    fun getRemoteModelCatalog(): List<RemoteVoiceModelCatalogEntry> = remoteModelCatalog
}

private data class CustomVoiceModelRecord(
    val id: String,
    val name: String,
    val directoryName: String,
    val format: OfflineVoiceModelFormat? = null,
    val requiredFiles: List<String>? = null,
    val speakerCount: Int = 1,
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
            it.key.equals(
                normalized,
                ignoreCase = true
            )
        }?.value?.takeIf { it.isNotBlank() }?.let { return it }
        val langOnly = normalized.substringBefore('-')
        map.entries.firstOrNull {
            it.key.equals(langOnly, ignoreCase = true) || it.key.startsWith(
                "$langOnly-", ignoreCase = true
            )
        }?.value?.takeIf { it.isNotBlank() }?.let { return it }
        return map.entries.firstOrNull {
            it.key.equals(
                "en",
                ignoreCase = true
            )
        }?.value?.takeIf { it.isNotBlank() }
    }
}

data class OfflineVoiceModelStatus(
    val pack: OfflineVoiceModelPack, val directory: File, val missingFiles: List<String>
) {
    val isReady: Boolean
        get() = missingFiles.isEmpty()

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
                    val parsed = cfg?.let { OnnxMetadataPatcher.parsePiperConfig(it) }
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
    val archiveUrl: String? = null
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
private fun File.signature(maxBytes: Int = 1024 * 1024): String {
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

private fun File.readJsonStringField(fieldName: String): String? {
    if (!isFile) return null
    return runCatching {
        JsonParser.parseString(readText(Charsets.UTF_8)).asJsonObject.get(fieldName)
            ?.takeIf { it.isJsonPrimitive }?.asString?.takeIf { it.isNotBlank() }
    }.getOrNull()
}

private fun File.readJsonBooleanField(fieldName: String): Boolean? {
    if (!isFile) return null
    return runCatching {
        JsonParser.parseString(readText(Charsets.UTF_8)).asJsonObject.get(fieldName)
            ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean
    }.getOrNull()
}

private fun File.readJsonStringListField(fieldName: String): List<String> {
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
