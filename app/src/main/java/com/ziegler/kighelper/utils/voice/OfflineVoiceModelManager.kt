package com.ziegler.kighelper.utils.voice

import android.content.Context
import androidx.core.content.edit
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.ziegler.kighelper.R
import com.ziegler.kighelper.data.voice.DEFAULT_OFFLINE_MODEL_ID
import com.ziegler.kighelper.data.voice.LEGACY_DEFAULT_OFFLINE_MODEL_ID
import com.ziegler.kighelper.data.voice.SharedVoiceModelRef
import com.ziegler.kighelper.data.voice.VoiceModelCatalogRepository
import com.ziegler.kighelper.i18n.AppLocaleStore
import java.io.File
import java.util.UUID

/**
 * 管理端侧 TTS 模型包的本地登记、别名、查重与删除。
 *
 * 本应用只维护上游模型文件链接和本地安装目录，不内置、不再分发训练好的模型文件。
 */
class OfflineVoiceModelManager(context: Context) {
    private val appContext = context.applicationContext
    private val modelRoot = File(context.applicationContext.filesDir, MODEL_ROOT_DIR)
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val gson = Gson()
    private val customModelListType = object : TypeToken<List<CustomVoiceModelRecord>>() {}.type
    private val aliasMapType = object : TypeToken<Map<String, String>>() {}.type

    fun getModelStatuses(forceRefresh: Boolean = false): List<OfflineVoiceModelStatus> {
        val rootPath = modelRoot.absolutePath
        if (!forceRefresh) {
            cachedStatuses?.takeIf { it.first == rootPath }?.let { return it.second }
        }
        val aliases = getModelAliases()
        val statuses = supportedModels().map { pack ->
            val directory = File(modelRoot, pack.directoryName)
            val missingFiles = pack.requiredFiles.filterNot { File(directory, it).exists() }
            OfflineVoiceModelStatus(
                pack = pack,
                directory = directory,
                missingFiles = missingFiles,
                alias = aliases[pack.id]?.takeIf { it.isNotBlank() })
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

    fun modelDirectoryFor(directoryName: String): File = File(modelRoot, directoryName)

    /**
     * 持久化已安装的在线目录模型元数据，确保离线或远端清单变动时本地已安装模型依然可见可用。
     */
    fun registerInstalledCatalogModel(pack: OfflineVoiceModelPack) {
        val record = CustomVoiceModelRecord(
            id = pack.id,
            name = pack.name,
            directoryName = pack.directoryName,
            format = pack.format,
            requiredFiles = pack.requiredFiles,
            speakerCount = pack.speakerCount,
            defaultSpeakerId = pack.defaultSpeakerId,
            languageTag = pack.languageTag,
            supportedLanguages = pack.supportedLanguages.ifEmpty { null },
            supportsCodeSwitching = pack.supportsCodeSwitching
        )
        val records = getInstalledCatalogRecords().filterNot { it.id == pack.id } + record
        prefs.edit(commit = true) {
            putString(INSTALLED_CATALOG_MODELS_KEY, gson.toJson(records))
        }
        invalidateCache()
    }

    /**
     * 检查待安装模型目录（或指定 ID）是否与已完整安装的端侧模型重复。
     * 先按 ID 匹配，再按主权重文件签名（含可选声码器/声纹文件签名）匹配，防止本地重复导入同一模型。
     */
    fun findDuplicateInstalledModel(
        stagedDir: File, candidateId: String? = null
    ): OfflineVoiceModelStatus? {
        val readyModels = getModelStatuses(forceRefresh = true).filter { it.isReady }
        if (candidateId != null) {
            readyModels.firstOrNull { it.pack.id == candidateId }?.let { return it }
        }
        return findDuplicateByDirectorySignature(stagedDir, readyModels)
    }

    fun getModelAliases(): Map<String, String> {
        val json = prefs.getString(MODEL_ALIASES_KEY, null) ?: return emptyMap()
        return runCatching {
            gson.fromJson<Map<String, String>>(json, aliasMapType).orEmpty()
        }.getOrDefault(emptyMap())
    }

    fun setModelAlias(modelId: String, alias: String?) {
        val updated = getModelAliases().toMutableMap()
        val trimmed = alias?.trim().orEmpty()
        if (trimmed.isEmpty()) {
            updated.remove(modelId)
        } else {
            updated[modelId] = trimmed
        }
        prefs.edit(commit = true) {
            putString(MODEL_ALIASES_KEY, gson.toJson(updated))
        }
        invalidateCache()
    }

    fun deleteModel(modelId: String): Boolean {
        val status = getModelStatus(modelId) ?: return false
        status.directory.deleteRecursively()
        SpeechAudioCache(appContext).clearForModel(modelId)

        val aliases = getModelAliases().toMutableMap()
        val aliasRemoved = aliases.remove(modelId) != null
        val customRecords = getCustomModelRecords()
        val nextCustomRecords = customRecords.filterNot { it.id == modelId }
        val installedCatalogRecords = getInstalledCatalogRecords()
        val nextInstalledCatalogRecords = installedCatalogRecords.filterNot { it.id == modelId }

        prefs.edit(commit = true) {
            if (nextCustomRecords.size != customRecords.size) {
                putString(CUSTOM_MODELS_KEY, gson.toJson(nextCustomRecords))
            }
            if (nextInstalledCatalogRecords.size != installedCatalogRecords.size) {
                putString(INSTALLED_CATALOG_MODELS_KEY, gson.toJson(nextInstalledCatalogRecords))
            }
            if (aliasRemoved) {
                putString(MODEL_ALIASES_KEY, gson.toJson(aliases))
            }
        }
        invalidateCache()

        return true
    }

    fun getRemoteModelCatalog(): List<RemoteVoiceModelCatalogEntry> {
        return VoiceModelCatalogRepository.getCachedCatalog(appContext)
    }

    private fun supportedModels(): List<OfflineVoiceModelPack> {
        val byId = LinkedHashMap<String, OfflineVoiceModelPack>()
        getRemoteModelCatalog().forEach { entry ->
            byId[entry.pack.id] = entry.pack
        }
        getInstalledCatalogRecords().forEach { record ->
            if (record.id !in byId) {
                byId[record.id] = record.toPack()
            }
        }
        getCustomModelRecords().forEach { record ->
            if (record.id !in byId) {
                byId[record.id] = record.toPack()
            }
        }
        // 兼容旧版本已落盘但尚未记录到 prefs 的目录，避免去除内置清单后丢失已安装模型
        discoverOrphanInstalledPacks(byId.keys).forEach { pack ->
            byId[pack.id] = pack
        }
        return byId.values.toList()
    }

    private fun discoverOrphanInstalledPacks(knownIds: Set<String>): List<OfflineVoiceModelPack> {
        val dirs = modelRoot.listFiles()?.filter { it.isDirectory } ?: return emptyList()
        return dirs.mapNotNull { dir ->
            val configFile = File(dir, "config.json")
            if (!configFile.isFile) return@mapNotNull null
            val id = configFile.readJsonStringField("id") ?: dir.name
            if (id in knownIds) return@mapNotNull null
            val name = configFile.readJsonStringField("name") ?: dir.name
            val format = parseFormatField(configFile.readJsonStringField("format"))
                ?: SmartModelDetector.detectPackage(dir, name).format
            val langs = configFile.readJsonStringListField("supportedLanguages").ifEmpty {
                listOfNotNull(configFile.readJsonStringField("languageTag"))
            }
            val codeSwitching =
                configFile.readJsonBooleanField("supportsCodeSwitching") ?: (langs.any {
                    it.startsWith("zh", ignoreCase = true)
                } && langs.any { it.startsWith("en", ignoreCase = true) })
            OfflineVoiceModelPack(
                id = id,
                name = name,
                directoryName = dir.name,
                description = "",
                descriptionRes = R.string.voice_model_imported_description,
                requiredFiles = format.defaultRequiredFiles(),
                format = format,
                speakerCount = 1,
                usesJieba = false,
                languageTag = langs.firstOrNull(),
                supportedLanguages = langs,
                supportsCodeSwitching = codeSwitching
            )
        }
    }

    private fun parseFormatField(raw: String?): OfflineVoiceModelFormat? {
        return when (raw?.trim()?.lowercase()) {
            "vits" -> OfflineVoiceModelFormat.VITS
            "piper" -> OfflineVoiceModelFormat.PIPER
            "kokoro" -> OfflineVoiceModelFormat.KOKORO
            "matcha" -> OfflineVoiceModelFormat.MATCHA
            "kitten" -> OfflineVoiceModelFormat.KITTEN
            "kigvpk" -> OfflineVoiceModelFormat.KIGVPK
            else -> null
        }
    }

    private fun getInstalledCatalogRecords(): List<CustomVoiceModelRecord> {
        val json = prefs.getString(INSTALLED_CATALOG_MODELS_KEY, null) ?: return emptyList()
        return runCatching {
            gson.fromJson<List<CustomVoiceModelRecord>>(json, customModelListType).orEmpty()
        }.getOrDefault(emptyList())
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
        private const val INSTALLED_CATALOG_MODELS_KEY = "installed_catalog_models"
        private const val MODEL_ALIASES_KEY = "model_aliases"
        const val MODEL_PREVIEW_FILE_NAME = "preview.wav"

        @Volatile
        private var cachedStatuses: Pair<String, List<OfflineVoiceModelStatus>>? = null

        fun invalidateCache() {
            cachedStatuses = null
        }

        internal fun findDuplicateByDirectorySignature(
            stagedDir: File, installedReadyModels: List<OfflineVoiceModelStatus>
        ): OfflineVoiceModelStatus? {
            val stagedModelSig =
                File(stagedDir, "model.onnx").takeIf { it.isFile && it.length() > 0L }?.signature()
                    ?: return null
            val stagedVocoderSig =
                File(stagedDir, "vocoder.onnx").takeIf { it.isFile && it.length() > 0L }
                    ?.signature()
            val stagedVoicesSig =
                File(stagedDir, "voices.bin").takeIf { it.isFile && it.length() > 0L }?.signature()

            return installedReadyModels.firstOrNull { installed ->
                if (!installed.isReady) return@firstOrNull false
                val existingModelSig = installed.modelFileSignature() ?: return@firstOrNull false
                if (existingModelSig != stagedModelSig) return@firstOrNull false

                if (stagedVocoderSig != null) {
                    val existingVocoderSig =
                        installed.resolveModelFile("vocoderFile", "vocoder.onnx")
                            .takeIf { it.isFile && it.length() > 0L }?.signature()
                    if (existingVocoderSig != stagedVocoderSig) return@firstOrNull false
                }
                if (stagedVoicesSig != null) {
                    val existingVoicesSig = installed.resolveModelFile("voicesFile", "voices.bin")
                        .takeIf { it.isFile && it.length() > 0L }?.signature()
                    if (existingVoicesSig != stagedVoicesSig) return@firstOrNull false
                }
                true
            }
        }
    }
}
