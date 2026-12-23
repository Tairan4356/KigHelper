package com.ziegler.kighelper.utils.voice

import android.content.Context
import android.content.res.Resources
import com.ziegler.kighelper.R
import com.ziegler.kighelper.data.RemoteChecksums
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

/**
 * 负责模型归档与单文件的 HTTP 下载、重试、SHA-256 校验与错误提示格式化。
 */
internal class VoiceModelDownloader(
    private val appContext: Context,
    private val archiveExtractor: VoiceModelArchiveExtractor,
    private val resourcesProvider: () -> Resources
) {
    private val resources: Resources get() = resourcesProvider()
    private val httpClient =
        OkHttpClient.Builder().connectTimeout(30, TimeUnit.SECONDS).readTimeout(5, TimeUnit.MINUTES)
            .writeTimeout(2, TimeUnit.MINUTES).callTimeout(0, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(true).build()

    fun downloadArchiveFromAnyUrl(
        urls: List<String>,
        tempDir: File,
        fileNameHint: String,
        expectedSha256: String? = null,
        progressCallback: ((Float) -> Unit)? = null
    ) {
        var lastError: Throwable? = null
        urls.filter { it.isNotBlank() }.forEach { url ->
            repeat(DOWNLOAD_RETRY_COUNT) { attempt ->
                tempDir.deleteRecursively()
                tempDir.mkdirs()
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
            downloadFailureMessage(
                lastError, resources.getString(R.string.voice_model_download_failed)
            )
        )
    }

    fun downloadFile(url: String, target: File) {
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
            if (contentLength > VoiceModelArchiveExtractor.MAX_SINGLE_MODEL_FILE_BYTES) {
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

    fun downloadFailureMessage(error: Throwable?, defaultMessage: String): String {
        val throwable = error ?: return defaultMessage
        val message = throwable.message.orEmpty()
        return when {
            throwable is SocketTimeoutException || message.contains(
                "timeout", ignoreCase = true
            ) -> {
                resources.getString(R.string.voice_model_download_timeout, defaultMessage)
            }

            message.isNotBlank() -> resources.getString(
                R.string.voice_model_failure_detail, defaultMessage, message
            )

            else -> defaultMessage
        }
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
                if (contentLength > VoiceModelArchiveExtractor.MAX_MODEL_ARCHIVE_BYTES) {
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
                val buffer = ByteArray(VoiceModelArchiveExtractor.COPY_BUFFER_SIZE)
                progressInput.use { input ->
                    archiveFile.outputStream().buffered().use { output ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            downloadedBytes += read
                            if (downloadedBytes > VoiceModelArchiveExtractor.MAX_MODEL_ARCHIVE_BYTES) {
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
                archiveExtractor.extractArchiveToDirectory(input, tempDir, archiveKind)
            }
            progressCallback?.invoke(1f)
        } finally {
            archiveFile.delete()
        }
    }

    private companion object {
        private const val DOWNLOAD_RETRY_COUNT = 2
    }
}

private fun OkHttpClient.executeWithRetry(request: Request): Response {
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
