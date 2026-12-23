package com.ziegler.kighelper.utils.voice

import android.content.Context
import android.content.res.Resources
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.ziegler.kighelper.R
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream

/**
 * 负责模型压缩包（ZIP / TAR / TAR.GZ / TAR.BZ2）的安全解压，以及 SAF 文件与目录树的读取复制。
 */
internal class VoiceModelArchiveExtractor(
    private val appContext: Context, private val resourcesProvider: () -> Resources
) {
    private val resources: Resources get() = resourcesProvider()

    fun displayNameForUri(uri: Uri): String {
        return appContext.contentResolver.query(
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

    fun detectUriArchiveKind(uri: Uri, displayName: String): SmartModelDetector.ArchiveKind {
        val header = ByteArray(264)
        val readCount = appContext.contentResolver.openInputStream(uri)?.use { input ->
            input.read(header)
        } ?: 0
        val slice = if (readCount > 0) header.copyOf(readCount) else ByteArray(0)
        return SmartModelDetector.detectArchiveKind(displayName, slice)
    }

    fun extractUriArchive(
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

    fun copyUriToFile(uri: Uri, targetDir: File, displayName: String): Long {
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

    fun queryTreeFolderName(treeUri: Uri, docId: String): String? {
        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
        return runCatching {
            appContext.contentResolver.query(
                docUri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
    }

    fun copyDocumentTreeRecursive(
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

    fun extractArchiveToDirectory(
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

    fun copySupplementalFiles(sourceRoot: File, targetRoot: File) {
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

    companion object {
        const val MAX_MODEL_ARCHIVE_BYTES = 1024L * 1024L * 1024L
        const val MAX_SINGLE_MODEL_FILE_BYTES = 1024L * 1024L * 1024L
        const val COPY_BUFFER_SIZE = 64 * 1024
        private const val MAX_FOLDER_DEPTH = 8
    }
}

internal class ProgressInputStream(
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
