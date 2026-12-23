package com.ziegler.kighelper.utils.voice

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.lhtstudio.kigtts.app.data.EspeakData
import com.ziegler.kighelper.R
import com.ziegler.kighelper.data.RemoteChecksums
import com.ziegler.kighelper.i18n.AppLocaleStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * 端侧语音模型安装编排器：
 * 协调归档读取 ([VoiceModelArchiveExtractor])、网络下载 ([VoiceModelDownloader])、
 * 自动识别 ([SmartModelDetector])、Piper 就地转换 ([PiperPackagePreparer]) 与本地登记 ([OfflineVoiceModelManager])。
 */
class OfflineVoiceModelInstaller(context: Context) {
    private val appContext = context.applicationContext
    private val resources
        get() = AppLocaleStore.currentLocalizedContext(appContext).resources
    private val modelManager = OfflineVoiceModelManager(appContext)
    private val archiveExtractor = VoiceModelArchiveExtractor(appContext) { resources }
    private val downloader = VoiceModelDownloader(appContext, archiveExtractor) { resources }
    private val gson = GsonBuilder().setPrettyPrinting().create()

    /**
     * 支持单选压缩包（.zip / .tar / .tar.gz / .tar.bz2 / .kigvpk）或多选原始模型文件
     * （例如同时选中 HuggingFace Piper 的 `.onnx` + `.onnx.json`）。
     * `forcedFormat == null` 表示按内容自动识别格式。
     */
    suspend fun importFromUris(
        uris: List<Uri>,
        forcedFormat: OfflineVoiceModelFormat? = null,
        progressCallback: ((Float) -> Unit)? = null
    ): ModelInstallResult = withContext(Dispatchers.IO) {
        if (uris.isEmpty()) {
            return@withContext ModelInstallResult.Failure(
                resources.getString(R.string.voice_import_zip_none)
            )
        }
        val tempDir = File(appContext.cacheDir, "voice_model_import_files").apply {
            deleteRecursively()
            mkdirs()
        }
        try {
            runCatching {
                val firstDisplayName = archiveExtractor.displayNameForUri(uris.first())
                if (uris.size == 1) {
                    val uri = uris.first()
                    val archiveKind = archiveExtractor.detectUriArchiveKind(uri, firstDisplayName)
                    if (archiveKind != SmartModelDetector.ArchiveKind.NONE) {
                        archiveExtractor.extractUriArchive(uri, tempDir, archiveKind) { p ->
                            progressCallback?.invoke(p * 0.8f)
                        }
                    } else {
                        archiveExtractor.copyUriToFile(uri, tempDir, firstDisplayName)
                        progressCallback?.invoke(0.8f)
                    }
                } else {
                    var totalBytes = 0L
                    uris.forEachIndexed { index, uri ->
                        val name = archiveExtractor.displayNameForUri(uri)
                        totalBytes += archiveExtractor.copyUriToFile(uri, tempDir, name)
                        if (totalBytes > VoiceModelArchiveExtractor.MAX_MODEL_ARCHIVE_BYTES) {
                            throw IOException(
                                resources.getString(R.string.voice_model_archive_unpacked_too_large)
                            )
                        }
                        progressCallback?.invoke(((index + 1).toFloat() / uris.size) * 0.8f)
                    }
                }

                installDetectedCustomModel(
                    tempDir = tempDir,
                    displayNameHint = firstDisplayName,
                    forcedFormat = forcedFormat,
                    sourceUrl = uris.first().toString(),
                    successMessageBuilder = { name ->
                        resources.getString(R.string.voice_model_imported, name)
                    },
                    progressCallback = progressCallback
                )
            }.getOrElse { error ->
                ModelInstallResult.Failure(
                    error.message ?: resources.getString(R.string.voice_model_import_failed)
                )
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    /**
     * 导入用户通过系统目录选择器（SAF OpenDocumentTree）选择的已解压模型文件夹。
     */
    suspend fun importFromDirectoryTree(
        treeUri: Uri,
        forcedFormat: OfflineVoiceModelFormat? = null,
        progressCallback: ((Float) -> Unit)? = null
    ): ModelInstallResult = withContext(Dispatchers.IO) {
        val tempDir = File(appContext.cacheDir, "voice_model_import_folder").apply {
            deleteRecursively()
            mkdirs()
        }
        try {
            runCatching {
                val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
                val folderName = archiveExtractor.queryTreeFolderName(treeUri, rootDocId)
                    ?: rootDocId.substringAfterLast('/').substringAfterLast(':')
                        .ifBlank { resources.getString(R.string.voice_model_imported_default_name) }

                val totalBytes = LongArray(1)
                val copiedCount = IntArray(1)
                archiveExtractor.copyDocumentTreeRecursive(
                    treeUri = treeUri,
                    parentDocId = rootDocId,
                    targetDir = tempDir,
                    depth = 0,
                    totalBytes = totalBytes,
                    copiedCount = copiedCount
                )
                if (copiedCount[0] == 0) {
                    return@withContext ModelInstallResult.Failure(
                        resources.getString(R.string.voice_model_archive_empty)
                    )
                }
                progressCallback?.invoke(0.8f)

                installDetectedCustomModel(
                    tempDir = tempDir,
                    displayNameHint = folderName,
                    forcedFormat = forcedFormat,
                    sourceUrl = treeUri.toString(),
                    successMessageBuilder = { name ->
                        resources.getString(R.string.voice_model_imported, name)
                    },
                    progressCallback = progressCallback
                )
            }.getOrElse { error ->
                ModelInstallResult.Failure(
                    error.message ?: resources.getString(R.string.voice_model_import_failed)
                )
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    suspend fun installRemoteModel(
        entry: RemoteVoiceModelCatalogEntry, progressCallback: ((Float) -> Unit)? = null
    ): ModelInstallResult = withContext(Dispatchers.IO) {
        val existingReady = modelManager.findReadyModel(entry.pack.id)
        if (existingReady != null) {
            return@withContext ModelInstallResult.Failure(
                resources.getString(
                    R.string.voice_model_already_installed,
                    existingReady.primaryDisplayName(currentLocaleTag())
                )
            )
        }
        val tempDir = File(appContext.cacheDir, "voice_model_${entry.pack.id}").apply {
            deleteRecursively()
            mkdirs()
        }
        try {
            runCatching {
                val targetDir = modelManager.modelDirectoryFor(entry.pack.directoryName)

                val archiveUrl = entry.archiveUrl
                if (archiveUrl != null) {
                    val archiveName = archiveUrl.substringBefore('?').substringAfterLast('/')
                        .ifBlank { "model.tar.bz2" }
                    val urls = buildList {
                        add(archiveUrl)
                        addAll(entry.mirrorUrls)
                        add(entry.sourceUrl)
                    }.filter { it.isNotBlank() }.distinct()
                    val expectedSha256 = entry.sha256?.takeIf { it.isNotBlank() }
                        ?: entry.checksumKey?.let { RemoteChecksums.sha256For(it) }
                    downloader.downloadArchiveFromAnyUrl(
                        urls = urls,
                        tempDir = tempDir,
                        fileNameHint = archiveName,
                        expectedSha256 = expectedSha256
                    ) { p ->
                        progressCallback?.invoke(p * 0.85f)
                    }
                } else {
                    val totalFiles = entry.files.size.coerceAtLeast(1)
                    entry.files.forEachIndexed { index, file ->
                        val target = File(tempDir, file.outputName)
                        downloader.downloadFile(url = file.url, target = target)
                        progressCallback?.invoke(((index + 1).toFloat() / totalFiles) * 0.85f)
                    }
                }

                val detected = SmartModelDetector.detectPackage(
                    rootDir = tempDir,
                    displayNameHint = entry.pack.name,
                    forcedFormat = entry.pack.format
                )
                if (!detected.isSupported) {
                    return@withContext ModelInstallResult.Failure(
                        failureMessageFor(detected.failure)
                    )
                }
                finalizeIntoDirectory(
                    detected = detected,
                    tempDir = tempDir,
                    targetDir = targetDir,
                    pack = entry.pack,
                    sourceUrl = entry.sourceUrl,
                    successMessage = resources.getString(
                        R.string.voice_model_installed,
                        entry.pack.displayNameFor(currentLocaleTag())
                    ),
                    progressCallback = progressCallback
                )
            }.getOrElse { error ->
                ModelInstallResult.Failure(
                    downloader.downloadFailureMessage(
                        error, resources.getString(R.string.voice_model_install_failed)
                    )
                )
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    suspend fun downloadAndInstallArchive(
        url: String,
        format: OfflineVoiceModelFormat? = null,
        progressCallback: ((Float) -> Unit)? = null
    ): ModelInstallResult = withContext(Dispatchers.IO) {
        val tempDir = File(appContext.cacheDir, "voice_model_download").apply {
            deleteRecursively()
            mkdirs()
        }
        try {
            runCatching {
                val normalizedUrl = url.trim()
                if (!normalizedUrl.startsWith("https://") && !normalizedUrl.startsWith("http://")) {
                    return@withContext ModelInstallResult.Failure(
                        resources.getString(R.string.voice_model_url_invalid)
                    )
                }
                val archiveName = normalizedUrl.substringBefore('?').substringAfterLast('/')
                    .ifBlank { "model.zip" }

                downloader.downloadArchiveFromAnyUrl(
                    listOf(normalizedUrl), tempDir, archiveName
                ) { p ->
                    progressCallback?.invoke(p * 0.8f)
                }
                installDetectedCustomModel(
                    tempDir = tempDir,
                    displayNameHint = archiveName,
                    forcedFormat = format,
                    sourceUrl = normalizedUrl,
                    successMessageBuilder = { name ->
                        resources.getString(R.string.voice_model_downloaded_installed, name)
                    },
                    progressCallback = progressCallback
                )
            }.getOrElse { error ->
                ModelInstallResult.Failure(
                    downloader.downloadFailureMessage(
                        error, resources.getString(R.string.voice_model_download_failed)
                    )
                )
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    /**
     * 先完成自动识别、暂存、Piper ONNX 元数据补丁、必要文件检查和共享 espeak-ng-data 安装，
     * 校验通过后再注册自定义模型，彻底杜绝失败后残留坏条目。
     */
    private fun installDetectedCustomModel(
        tempDir: File,
        displayNameHint: String,
        forcedFormat: OfflineVoiceModelFormat?,
        sourceUrl: String,
        successMessageBuilder: (String) -> String,
        progressCallback: ((Float) -> Unit)?
    ): ModelInstallResult {
        val detected = SmartModelDetector.detectPackage(
            rootDir = tempDir, displayNameHint = displayNameHint, forcedFormat = forcedFormat
        )
        if (!detected.isSupported) {
            return ModelInstallResult.Failure(failureMessageFor(detected.failure))
        }

        val stagedDir = File(tempDir, "_staged_model").apply {
            deleteRecursively()
            mkdirs()
        }
        val prepared =
            stageAndPrepareModel(detected, tempDir, stagedDir) ?: return ModelInstallResult.Failure(
                resources.getString(R.string.voice_model_onnx_missing)
            )

        val requiredFiles = requiredFilesFor(prepared.format, prepared.needsEspeak)
        val missingFiles =
            requiredFiles.filterNot { it == "config.json" || File(stagedDir, it).exists() }
        if (missingFiles.isNotEmpty()) {
            return ModelInstallResult.Failure(
                resources.getString(
                    R.string.voice_model_partial_import, missingFiles.joinToString()
                )
            )
        }

        val duplicate = modelManager.findDuplicateInstalledModel(stagedDir)
        if (duplicate != null) {
            return ModelInstallResult.Failure(
                resources.getString(
                    R.string.voice_model_already_installed,
                    duplicate.primaryDisplayName(currentLocaleTag())
                )
            )
        }

        val espeakReady = ensureEspeakIfNeeded(
            needsEspeak = prepared.needsEspeak,
            modelDir = stagedDir,
            progressCallback = progressCallback
        )

        val status = modelManager.registerCustomModel(
            displayName = prepared.displayName.ifBlank { displayNameHint },
            format = prepared.format,
            requiredFiles = requiredFiles,
            speakerCount = prepared.speakerCount,
            languageTag = prepared.languageTag,
            supportedLanguages = prepared.supportedLanguages,
            supportsCodeSwitching = prepared.supportsCodeSwitching
        )
        try {
            status.directory.replaceWithEmptyDirectory()
            stagedDir.copyRecursively(status.directory, overwrite = true)
            status.directory.writeModelConfig(
                id = status.pack.id,
                name = status.pack.name,
                format = prepared.format,
                sourceUrl = sourceUrl,
                needsEspeak = prepared.needsEspeak,
                languageTag = prepared.languageTag,
                supportedLanguages = prepared.supportedLanguages,
                supportsCodeSwitching = prepared.supportsCodeSwitching
            )
            OfflineVoiceModelManager.invalidateCache()
            progressCallback?.invoke(1f)
        } catch (error: Throwable) {
            modelManager.deleteModel(status.pack.id)
            throw error
        }

        if (prepared.needsEspeak && !espeakReady) {
            return ModelInstallResult.Partial(
                message = resources.getString(
                    R.string.voice_model_installed_needs_espeak, status.pack.name
                ), modelId = status.pack.id
            )
        }
        return ModelInstallResult.Success(successMessageBuilder(status.pack.name), status.pack.id)
    }

    private fun finalizeIntoDirectory(
        detected: SmartModelDetector.DetectedModelPackage,
        tempDir: File,
        targetDir: File,
        pack: OfflineVoiceModelPack,
        sourceUrl: String,
        successMessage: String,
        progressCallback: ((Float) -> Unit)?
    ): ModelInstallResult {
        val stagedDir = File(tempDir, "_staged_model").apply {
            deleteRecursively()
            mkdirs()
        }
        val prepared =
            stageAndPrepareModel(detected, tempDir, stagedDir) ?: return ModelInstallResult.Failure(
                resources.getString(R.string.voice_model_onnx_missing)
            )

        val requiredFiles = requiredFilesFor(prepared.format, prepared.needsEspeak)
        val missingFiles =
            requiredFiles.filterNot { it == "config.json" || File(stagedDir, it).exists() }
        if (missingFiles.isNotEmpty()) {
            return ModelInstallResult.Failure(
                resources.getString(
                    R.string.voice_model_partial_import, missingFiles.joinToString()
                )
            )
        }

        val duplicate = modelManager.findDuplicateInstalledModel(stagedDir, candidateId = pack.id)
        if (duplicate != null) {
            return ModelInstallResult.Failure(
                resources.getString(
                    R.string.voice_model_already_installed,
                    duplicate.primaryDisplayName(currentLocaleTag())
                )
            )
        }

        val espeakReady = ensureEspeakIfNeeded(
            needsEspeak = prepared.needsEspeak,
            modelDir = stagedDir,
            progressCallback = progressCallback
        )

        val finalLanguages = pack.supportedLanguages.ifEmpty { prepared.supportedLanguages }
        val finalCodeSwitching = pack.supportsCodeSwitching || prepared.supportsCodeSwitching

        targetDir.replaceWithEmptyDirectory()
        stagedDir.copyRecursively(targetDir, overwrite = true)
        targetDir.writeModelConfig(
            id = pack.id,
            name = pack.name,
            format = prepared.format,
            sourceUrl = sourceUrl,
            needsEspeak = prepared.needsEspeak,
            languageTag = finalLanguages.firstOrNull() ?: prepared.languageTag,
            supportedLanguages = finalLanguages,
            supportsCodeSwitching = finalCodeSwitching
        )
        modelManager.registerInstalledCatalogModel(
            pack.copy(
                requiredFiles = requiredFiles,
                languageTag = finalLanguages.firstOrNull() ?: prepared.languageTag,
                supportedLanguages = finalLanguages,
                supportsCodeSwitching = finalCodeSwitching
            )
        )
        OfflineVoiceModelManager.invalidateCache()
        progressCallback?.invoke(1f)

        if (prepared.needsEspeak && !espeakReady) {
            return ModelInstallResult.Partial(
                message = resources.getString(
                    R.string.voice_model_installed_needs_espeak,
                    pack.displayNameFor(currentLocaleTag())
                ), modelId = pack.id
            )
        }
        return ModelInstallResult.Success(successMessage, pack.id)
    }

    private fun currentLocaleTag(): String {
        return AppLocaleStore.readTag(appContext) ?: AppLocaleStore.systemLanguageTag(appContext)
    }

    private data class PreparedPackageInfo(
        val displayName: String,
        val format: OfflineVoiceModelFormat,
        val needsEspeak: Boolean,
        val speakerCount: Int,
        val languageTag: String?,
        val supportedLanguages: List<String>,
        val supportsCodeSwitching: Boolean
    )

    private fun stageAndPrepareModel(
        detected: SmartModelDetector.DetectedModelPackage, sourceRoot: File, stagedDir: File
    ): PreparedPackageInfo? {
        val modelSrc = detected.modelFile ?: return null
        val targetModel = File(stagedDir, "model.onnx")
        modelSrc.copyTo(targetModel, overwrite = true)

        detected.vocoderFile?.copyTo(File(stagedDir, "vocoder.onnx"), overwrite = true)
        detected.voicesFile?.copyTo(File(stagedDir, "voices.bin"), overwrite = true)
        detected.tokensFile?.copyTo(File(stagedDir, "tokens.txt"), overwrite = true)

        detected.lexiconFiles.forEach { lex ->
            lex.copyTo(File(stagedDir, lex.name), overwrite = true)
        }
        if (detected.format == OfflineVoiceModelFormat.VITS && !File(
                stagedDir, "lexicon.txt"
            ).isFile && detected.lexiconFiles.isNotEmpty()
        ) {
            detected.lexiconFiles.first().copyTo(File(stagedDir, "lexicon.txt"), overwrite = true)
        }

        detected.dictDir?.copyRecursively(File(stagedDir, "dict"), overwrite = true)
        detected.espeakDir?.copyRecursively(File(stagedDir, "espeak-ng-data"), overwrite = true)
        detected.piperConfigFile?.copyTo(File(stagedDir, "model.onnx.json"), overwrite = true)
        detected.dictFile?.copyTo(File(stagedDir, "phonemizer.dict"), overwrite = true)
        archiveExtractor.copySupplementalFiles(sourceRoot, stagedDir)

        var needsEspeak = detected.needsEspeak
        var speakerCount = detected.speakerCount
        var languageTag = detected.languageTag

        if (detected.needsPiperPatch) {
            val piperConfig = File(stagedDir, "model.onnx.json")
            val dictFile = File(stagedDir, "phonemizer.dict").takeIf { it.isFile }
            val prep = PiperPackagePreparer.preparePiperPackage(
                onnxFile = targetModel,
                configJsonFile = piperConfig,
                targetDir = stagedDir,
                dictFile = dictFile
            )
            if (prep != null) {
                needsEspeak = prep.usesEspeak
                speakerCount = prep.numSpeakers
                languageTag = prep.languageTag ?: languageTag
            }
        }

        val mergedLanguages = buildList {
            languageTag?.takeIf { it.isNotBlank() }?.let { add(it) }
            detected.supportedLanguages.forEach { if (it.isNotBlank()) add(it) }
        }.distinct()

        return PreparedPackageInfo(
            displayName = detected.displayName,
            format = detected.format,
            needsEspeak = needsEspeak,
            speakerCount = speakerCount.coerceAtLeast(1),
            languageTag = languageTag ?: mergedLanguages.firstOrNull(),
            supportedLanguages = mergedLanguages,
            supportsCodeSwitching = detected.supportsCodeSwitching
        )
    }

    private fun requiredFilesFor(
        format: OfflineVoiceModelFormat, needsEspeak: Boolean
    ): List<String> {
        return when (format) {
            OfflineVoiceModelFormat.PIPER -> if (needsEspeak) {
                listOf("model.onnx", "tokens.txt", "config.json")
            } else {
                listOf("model.onnx", "tokens.txt", "lexicon.txt", "config.json")
            }

            else -> format.defaultRequiredFiles()
        }
    }

    private fun ensureEspeakIfNeeded(
        needsEspeak: Boolean, modelDir: File, progressCallback: ((Float) -> Unit)?
    ): Boolean {
        if (!needsEspeak) return true
        if (SmartModelDetector.isValidEspeakDataDir(File(modelDir, "espeak-ng-data"))) return true
        if (EspeakData.isReady(appContext)) return true
        val installed = EspeakData.install(appContext) { p ->
            progressCallback?.invoke((0.85f + p.progress * 0.14f).coerceIn(0f, 0.99f))
        }
        return installed != null && EspeakData.isReady(appContext)
    }

    private fun failureMessageFor(failure: SmartModelDetector.DetectionFailure?): String {
        return when (failure) {
            SmartModelDetector.DetectionFailure.UNSUPPORTED_CHECKPOINT -> {
                resources.getString(R.string.voice_model_unsupported_checkpoint)
            }

            SmartModelDetector.DetectionFailure.MISSING_ONNX -> {
                resources.getString(R.string.voice_model_onnx_missing)
            }

            SmartModelDetector.DetectionFailure.MISSING_VOCODER -> {
                resources.getString(R.string.voice_model_matcha_missing_vocoder)
            }

            SmartModelDetector.DetectionFailure.UNRECOGNIZED_FORMAT, null -> {
                resources.getString(R.string.voice_model_unsupported_format)
            }
        }
    }

    private fun File.replaceWithEmptyDirectory() {
        deleteRecursively()
        mkdirs()
    }

    private fun File.writeModelConfig(
        id: String,
        name: String,
        format: OfflineVoiceModelFormat,
        sourceUrl: String?,
        needsEspeak: Boolean,
        languageTag: String?,
        supportedLanguages: List<String> = listOfNotNull(languageTag),
        supportsCodeSwitching: Boolean = false
    ) {
        val obj = JsonObject().apply {
            addProperty("id", id)
            addProperty("name", name)
            addProperty("sourceUrl", sourceUrl.orEmpty())
            addProperty("format", format.name.lowercase())
            addProperty("modelFile", "model.onnx")
            if (format == OfflineVoiceModelFormat.MATCHA) {
                addProperty("vocoderFile", "vocoder.onnx")
            }
            if (format == OfflineVoiceModelFormat.KOKORO || format == OfflineVoiceModelFormat.KITTEN) {
                addProperty("voicesFile", "voices.bin")
            }
            addProperty("lexiconFile", "lexicon.txt")
            addProperty("tokensFile", "tokens.txt")
            addProperty("dictDir", "dict")
            addProperty("dataDir", "espeak-ng-data")
            addProperty("needsEspeak", needsEspeak)
            addProperty("languageTag", languageTag.orEmpty())
            if (supportedLanguages.isNotEmpty()) {
                val langArray = JsonArray()
                supportedLanguages.distinct().forEach { langArray.add(it) }
                add("supportedLanguages", langArray)
            }
            if (supportsCodeSwitching) {
                addProperty("supportsCodeSwitching", true)
            }
        }
        File(this, "config.json").writeText(gson.toJson(obj), Charsets.UTF_8)
    }
}

sealed class ModelInstallResult {
    data class Success(val message: String, val modelId: String? = null) : ModelInstallResult()
    data class Partial(val message: String, val modelId: String? = null) : ModelInstallResult()
    data class Failure(val message: String) : ModelInstallResult()
}
