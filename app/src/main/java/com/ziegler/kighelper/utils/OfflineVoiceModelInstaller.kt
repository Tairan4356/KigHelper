package com.ziegler.kighelper.utils

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.lhtstudio.kigtts.app.data.EspeakData
import com.ziegler.kighelper.R
import com.ziegler.kighelper.data.RemoteChecksums
import com.ziegler.kighelper.i18n.AppLocaleStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream

class OfflineVoiceModelInstaller(context: Context) {
    private val appContext = context.applicationContext
    private val resources
        get() = AppLocaleStore.currentLocalizedContext(appContext).resources
    private val modelManager = OfflineVoiceModelManager(appContext)
    private val gson = GsonBuilder().setPrettyPrinting().create()
    private val httpClient =
        OkHttpClient.Builder().connectTimeout(30, TimeUnit.SECONDS).readTimeout(5, TimeUnit.MINUTES)
            .writeTimeout(2, TimeUnit.MINUTES).callTimeout(0, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(true).build()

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
                val firstDisplayName = appContext.displayNameForUri(uris.first())
                if (uris.size == 1) {
                    val uri = uris.first()
                    val archiveKind = detectUriArchiveKind(uri, firstDisplayName)
                    if (archiveKind != SmartModelDetector.ArchiveKind.NONE) {
                        extractUriArchive(uri, tempDir, archiveKind) { p ->
                            progressCallback?.invoke(p * 0.8f)
                        }
                    } else {
                        copyUriToFile(uri, tempDir, firstDisplayName)
                        progressCallback?.invoke(0.8f)
                    }
                } else {
                    var totalBytes = 0L
                    uris.forEachIndexed { index, uri ->
                        val name = appContext.displayNameForUri(uri)
                        totalBytes += copyUriToFile(uri, tempDir, name)
                        if (totalBytes > MAX_MODEL_ARCHIVE_BYTES) {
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
                val folderName =
                    queryTreeFolderName(treeUri, rootDocId) ?: rootDocId.substringAfterLast('/')
                        .substringAfterLast(':')
                        .ifBlank { resources.getString(R.string.voice_model_imported_default_name) }

                val totalBytes = LongArray(1)
                val copiedCount = IntArray(1)
                copyDocumentTreeRecursive(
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
                    downloadArchiveFromAnyUrl(
                        urls = urls,
                        tempDir = tempDir,
                        fileNameHint = archiveName,
                        expectedSha256 = expectedSha256
                    ) { p ->
                        progressCallback?.invoke(p * 0.85f)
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
                    return@withContext finalizeIntoDirectory(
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
                }

                val totalFiles = entry.files.size.coerceAtLeast(1)
                entry.files.forEachIndexed { index, file ->
                    val target = File(tempDir, file.outputName)
                    downloadFile(url = file.url, target = target)
                    progressCallback?.invoke(((index + 1).toFloat() / totalFiles) * 0.85f)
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
                    error.downloadFailureMessage(resources.getString(R.string.voice_model_install_failed))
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

                downloadArchiveFromAnyUrl(listOf(normalizedUrl), tempDir, archiveName) { p ->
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
                    error.downloadFailureMessage(resources.getString(R.string.voice_model_download_failed))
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
        copySupplementalFiles(sourceRoot, stagedDir)

        var needsEspeak = detected.needsEspeak
        var speakerCount = detected.speakerCount
        var languageTag = detected.languageTag

        if (detected.needsPiperPatch) {
            val piperConfig = File(stagedDir, "model.onnx.json")
            val dictFile = File(stagedDir, "phonemizer.dict").takeIf { it.isFile }
            val prep = OnnxMetadataPatcher.preparePiperPackage(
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

    private fun detectUriArchiveKind(
        uri: Uri, displayName: String
    ): SmartModelDetector.ArchiveKind {
        val header = ByteArray(264)
        val readCount = appContext.contentResolver.openInputStream(uri)?.use { input ->
            input.read(header)
        } ?: 0
        val slice = if (readCount > 0) header.copyOf(readCount) else ByteArray(0)
        return SmartModelDetector.detectArchiveKind(displayName, slice)
    }

    private fun extractUriArchive(
        uri: Uri,
        tempDir: File,
        archiveKind: SmartModelDetector.ArchiveKind,
        progressCallback: ((Float) -> Unit)?
    ) {
        val totalSize = appContext.contentResolver.query(
            uri, arrayOf(OpenableColumns.SIZE), null, null, null
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getLong(0) else -1L
        } ?: -1L

        appContext.contentResolver.openInputStream(uri)?.use { input ->
            val progressInput = if (totalSize > 0 && progressCallback != null) {
                ProgressInputStream(input, totalSize, progressCallback)
            } else {
                input
            }
            extractArchiveToDirectory(progressInput, tempDir, archiveKind)
        } ?: throw IOException(resources.getString(R.string.voice_model_import_unreadable))
    }

    private fun copyUriToFile(uri: Uri, targetDir: File, displayName: String): Long {
        val safeName = displayName.substringAfterLast('/').substringAfterLast('\\')
            .ifBlank { "file_${System.nanoTime()}" }
        val target = targetDir.resolveSafeArchiveTarget(safeName) {
            resources.getString(R.string.voice_model_archive_path_unsafe, it)
        }
        target.parentFile?.mkdirs()
        var bytes = 0L
        appContext.contentResolver.openInputStream(uri)?.use { input ->
            target.outputStream().buffered().use { output ->
                val buffer = ByteArray(COPY_BUFFER_SIZE)
                while (true) {
                    val read = input.read(buffer)
                    if (read == -1) break
                    bytes += read
                    if (bytes > MAX_SINGLE_MODEL_FILE_BYTES) {
                        throw IOException(
                            resources.getString(R.string.voice_model_file_too_large, safeName)
                        )
                    }
                    output.write(buffer, 0, read)
                }
            }
        } ?: throw IOException(resources.getString(R.string.voice_model_import_unreadable))
        return bytes
    }

    private fun queryTreeFolderName(treeUri: Uri, docId: String): String? {
        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
        return runCatching {
            appContext.contentResolver.query(
                docUri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
    }

    private fun copyDocumentTreeRecursive(
        treeUri: Uri,
        parentDocId: String,
        targetDir: File,
        depth: Int,
        totalBytes: LongArray,
        copiedCount: IntArray
    ) {
        if (depth > MAX_FOLDER_DEPTH) return
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        appContext.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            while (cursor.moveToNext()) {
                val childId = cursor.getString(idIdx) ?: continue
                val childName = cursor.getString(nameIdx)?.trim().orEmpty()
                if (childName.isEmpty() || childName == "__MACOSX" || childName.startsWith("._")) {
                    continue
                }
                val mime = cursor.getString(mimeIdx).orEmpty()
                val childTarget = targetDir.resolveSafeArchiveTarget(childName) {
                    resources.getString(R.string.voice_model_archive_path_unsafe, it)
                }
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    childTarget.mkdirs()
                    copyDocumentTreeRecursive(
                        treeUri = treeUri,
                        parentDocId = childId,
                        targetDir = childTarget,
                        depth = depth + 1,
                        totalBytes = totalBytes,
                        copiedCount = copiedCount
                    )
                } else {
                    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                    childTarget.parentFile?.mkdirs()
                    appContext.contentResolver.openInputStream(docUri)?.use { input ->
                        childTarget.outputStream().buffered().use { output ->
                            val buffer = ByteArray(COPY_BUFFER_SIZE)
                            while (true) {
                                val read = input.read(buffer)
                                if (read == -1) break
                                totalBytes[0] += read
                                if (totalBytes[0] > MAX_MODEL_ARCHIVE_BYTES) {
                                    throw IOException(
                                        resources.getString(
                                            R.string.voice_model_archive_unpacked_too_large
                                        )
                                    )
                                }
                                output.write(buffer, 0, read)
                            }
                        }
                    }
                    copiedCount[0]++
                }
            }
        }
    }

    private fun extractArchiveToDirectory(
        input: InputStream, tempDir: File, archiveKind: SmartModelDetector.ArchiveKind
    ) {
        when (archiveKind) {
            SmartModelDetector.ArchiveKind.ZIP -> extractZipToDirectory(input, tempDir)
            SmartModelDetector.ArchiveKind.TAR -> extractTarToDirectory(
                BufferedInputStream(input), tempDir
            )

            SmartModelDetector.ArchiveKind.TAR_GZ -> extractTarToDirectory(
                GZIPInputStream(BufferedInputStream(input)), tempDir
            )

            SmartModelDetector.ArchiveKind.TAR_BZ2 -> extractTarToDirectory(
                BZip2CompressorInputStream(BufferedInputStream(input)), tempDir
            )

            SmartModelDetector.ArchiveKind.NONE -> {
                throw IOException(resources.getString(R.string.voice_model_unsupported_format))
            }
        }
    }

    private fun downloadArchiveFromAnyUrl(
        urls: List<String>,
        tempDir: File,
        fileNameHint: String,
        expectedSha256: String? = null,
        progressCallback: ((Float) -> Unit)? = null
    ) {
        var lastError: Throwable? = null
        urls.filter { it.isNotBlank() }.forEach { url ->
            repeat(DOWNLOAD_RETRY_COUNT) { attempt ->
                tempDir.replaceWithEmptyDirectory()
                runCatching {
                    downloadArchiveOnce(
                        url = url,
                        tempDir = tempDir,
                        fileNameHint = fileNameHint,
                        expectedSha256 = expectedSha256,
                        progressCallback = progressCallback
                    )
                    return
                }.onFailure { error ->
                    lastError = error
                    if (attempt < DOWNLOAD_RETRY_COUNT - 1) {
                        sleepBeforeRetry(attempt)
                    }
                }
            }
        }
        throw IOException(
            lastError.downloadFailureMessage(
                resources.getString(R.string.voice_model_download_failed)
            )
        )
    }

    private fun downloadArchiveOnce(
        url: String,
        tempDir: File,
        fileNameHint: String,
        expectedSha256: String? = null,
        progressCallback: ((Float) -> Unit)? = null
    ) {
        val archiveFile =
            File(tempDir.parentFile ?: appContext.cacheDir, "${tempDir.name}_archive.bin")
        archiveFile.delete()
        try {
            val request = Request.Builder().url(url).build()
            httpClient.executeWithRetry(request).use { response ->
                if (!response.isSuccessful) {
                    throw IOException(
                        resources.getString(R.string.voice_model_http_failed, response.code)
                    )
                }
                val body = response.body
                val contentLength = body.contentLength()
                if (contentLength > MAX_MODEL_ARCHIVE_BYTES) {
                    throw IOException(resources.getString(R.string.voice_model_archive_too_large))
                }

                val rawStream = body.byteStream()
                val progressInput = if (contentLength > 0 && progressCallback != null) {
                    ProgressInputStream(rawStream, contentLength) { p ->
                        progressCallback(p * 0.85f)
                    }
                } else {
                    rawStream
                }
                var downloadedBytes = 0L
                val buffer = ByteArray(COPY_BUFFER_SIZE)
                progressInput.use { input ->
                    archiveFile.outputStream().buffered().use { output ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            downloadedBytes += read
                            if (downloadedBytes > MAX_MODEL_ARCHIVE_BYTES) {
                                throw IOException(
                                    resources.getString(R.string.voice_model_archive_too_large)
                                )
                            }
                            output.write(buffer, 0, read)
                        }
                    }
                }
            }

            if (!expectedSha256.isNullOrBlank()) {
                val actual = RemoteChecksums.sha256Of(archiveFile)
                if (!actual.equals(expectedSha256, ignoreCase = true)) {
                    throw IOException(resources.getString(R.string.voice_model_checksum_failed))
                }
            }
            progressCallback?.invoke(0.92f)

            val header = ByteArray(264)
            val read = archiveFile.inputStream().use { it.read(header) }
            val archiveKind = SmartModelDetector.detectArchiveKind(
                fileName = fileNameHint,
                headerBytes = if (read > 0) header.copyOf(read) else ByteArray(0)
            )
            archiveFile.inputStream().buffered(64 * 1024).use { input ->
                extractArchiveToDirectory(input, tempDir, archiveKind)
            }
            progressCallback?.invoke(1f)
        } finally {
            archiveFile.delete()
        }
    }

    private fun extractZipToDirectory(input: InputStream, tempDir: File) {
        var totalBytes = 0L
        var extractedFiles = 0
        val buffer = ByteArray(COPY_BUFFER_SIZE)
        ZipInputStream(input).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val target = tempDir.resolveSafeArchiveTarget(entry.name) {
                        resources.getString(R.string.voice_model_archive_path_unsafe, it)
                    }
                    target.parentFile?.mkdirs()
                    target.outputStream().buffered().use { output ->
                        while (true) {
                            val read = zip.read(buffer)
                            if (read == -1) break
                            totalBytes += read
                            if (totalBytes > MAX_MODEL_ARCHIVE_BYTES) {
                                throw IOException(
                                    resources.getString(
                                        R.string.voice_model_archive_unpacked_too_large
                                    )
                                )
                            }
                            output.write(buffer, 0, read)
                        }
                    }
                    extractedFiles++
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        if (extractedFiles == 0) {
            throw IOException(resources.getString(R.string.voice_model_zip_invalid))
        }
    }

    private fun extractTarToDirectory(input: InputStream, tempDir: File) {
        var totalBytes = 0L
        var extractedFiles = 0
        val buffer = ByteArray(COPY_BUFFER_SIZE)
        TarArchiveInputStream(input).use { tar ->
            var entry = tar.nextEntry
            while (entry != null) {
                val target = tempDir.resolveSafeArchiveTarget(entry.name) {
                    resources.getString(R.string.voice_model_archive_path_unsafe, it)
                }
                when {
                    entry.isDirectory -> target.mkdirs()
                    entry.isFile -> {
                        target.parentFile?.mkdirs()
                        target.outputStream().buffered().use { output ->
                            while (true) {
                                val read = tar.read(buffer)
                                if (read == -1) break
                                totalBytes += read
                                if (totalBytes > MAX_MODEL_ARCHIVE_BYTES) {
                                    throw IOException(
                                        resources.getString(
                                            R.string.voice_model_archive_unpacked_too_large
                                        )
                                    )
                                }
                                output.write(buffer, 0, read)
                            }
                        }
                        extractedFiles++
                    }
                }
                entry = tar.nextEntry
            }
        }
        if (extractedFiles == 0) {
            throw IOException(resources.getString(R.string.voice_model_archive_empty))
        }
    }

    private fun copySupplementalFiles(sourceRoot: File, targetRoot: File) {
        sourceRoot.walkTopDown().forEach { source ->
            val rel =
                runCatching { source.relativeTo(sourceRoot).invariantSeparatorsPath }.getOrDefault("")
            if (rel.startsWith("_staged_model") || "__MACOSX" in rel || source.name.startsWith("._")) {
                return@forEach
            }
            val targetName = source.name
            when {
                source.isFile && (source.extension.equals(
                    "fst", ignoreCase = true
                ) || source.extension.equals("far", ignoreCase = true)) -> {
                    source.copyTo(File(targetRoot, targetName), overwrite = true)
                }

                source.isFile && (targetName.equals(
                    "manifest.json", ignoreCase = true
                ) || targetName.equals("voicepack.json", ignoreCase = true)) -> {
                    source.copyTo(File(targetRoot, targetName), overwrite = true)
                }
            }
        }
    }

    private fun downloadFile(url: String, target: File) {
        val request = Request.Builder().url(url).build()
        httpClient.executeWithRetry(request).use { response ->
            if (!response.isSuccessful) {
                throw IOException(
                    resources.getString(
                        R.string.voice_model_file_download_failed, target.name, response.code
                    )
                )
            }
            val body = response.body
            val contentLength = body.contentLength()
            if (contentLength > MAX_SINGLE_MODEL_FILE_BYTES) {
                throw IOException(
                    resources.getString(R.string.voice_model_file_too_large, target.name)
                )
            }
            target.parentFile?.mkdirs()
            body.byteStream().use { input ->
                target.outputStream().buffered().use { output ->
                    input.copyTo(output)
                }
            }
            if (target.length() == 0L) {
                throw IOException(resources.getString(R.string.voice_model_file_empty, target.name))
            }
        }
    }

    private fun File.resolveSafeArchiveTarget(
        entryName: String, unsafeMessage: (String) -> String
    ): File {
        val target = File(this, entryName).canonicalFile
        val safeRoot = canonicalFile
        if (target != safeRoot && !target.path.startsWith(safeRoot.path + File.separator)) {
            throw IOException(unsafeMessage(entryName))
        }
        return target
    }

    private fun Throwable?.downloadFailureMessage(defaultMessage: String): String {
        val error = this ?: return defaultMessage
        val message = error.message.orEmpty()
        return when {
            error is SocketTimeoutException || message.contains("timeout", ignoreCase = true) -> {
                resources.getString(R.string.voice_model_download_timeout, defaultMessage)
            }

            message.isNotBlank() -> resources.getString(
                R.string.voice_model_failure_detail, defaultMessage, message
            )

            else -> defaultMessage
        }
    }

    private fun Context.displayNameForUri(uri: Uri): String {
        return contentResolver.query(
            uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null
        )?.use { cursor ->
            val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (nameIndex >= 0 && cursor.moveToFirst()) {
                cursor.getString(nameIndex)
            } else {
                null
            }
        } ?: uri.lastPathSegment ?: resources.getString(R.string.voice_model_imported_default_name)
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

    private class ProgressInputStream(
        private val delegate: InputStream,
        private val totalBytes: Long,
        private val onProgress: (Float) -> Unit
    ) : InputStream() {
        private var bytesRead = 0L
        private var lastReportedPercent = -1

        override fun read(): Int {
            val b = delegate.read()
            if (b != -1) {
                bytesRead++
                report()
            }
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val read = delegate.read(b, off, len)
            if (read != -1) {
                bytesRead += read
                report()
            }
            return read
        }

        private fun report() {
            if (totalBytes > 0) {
                val percent = (bytesRead * 100 / totalBytes).toInt()
                if (percent != lastReportedPercent) {
                    lastReportedPercent = percent
                    onProgress((bytesRead.toFloat() / totalBytes).coerceIn(0f, 1f))
                }
            }
        }

        override fun close() = delegate.close()
        override fun available(): Int = delegate.available()
        override fun skip(n: Long): Long = delegate.skip(n).also {
            if (it > 0) {
                bytesRead += it
                report()
            }
        }
    }

    private companion object {
        private const val MAX_MODEL_ARCHIVE_BYTES = 1024L * 1024L * 1024L
        private const val MAX_SINGLE_MODEL_FILE_BYTES = 1024L * 1024L * 1024L
        private const val DOWNLOAD_RETRY_COUNT = 2
        private const val COPY_BUFFER_SIZE = 64 * 1024
        private const val MAX_FOLDER_DEPTH = 8
    }
}

private fun OkHttpClient.executeWithRetry(request: Request): okhttp3.Response {
    var lastError: IOException? = null
    repeat(2) { attempt ->
        try {
            return newCall(request).execute()
        } catch (error: IOException) {
            lastError = error
            if (attempt == 0) sleepBeforeRetry(attempt)
        }
    }
    throw lastError ?: IOException("Download failed")
}

private fun sleepBeforeRetry(attempt: Int) {
    runCatching {
        Thread.sleep((attempt + 1L) * 1500L)
    }.onFailure { error ->
        if (error is InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }
}

sealed class ModelInstallResult {
    data class Success(val message: String, val modelId: String? = null) : ModelInstallResult()
    data class Partial(val message: String, val modelId: String? = null) : ModelInstallResult()
    data class Failure(val message: String) : ModelInstallResult()
}
