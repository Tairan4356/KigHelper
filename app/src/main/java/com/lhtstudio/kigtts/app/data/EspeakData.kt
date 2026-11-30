package com.lhtstudio.kigtts.app.data

import android.content.Context
import android.os.Looper
import android.util.Log
import com.ziegler.kighelper.data.RemoteAssets
import com.ziegler.kighelper.data.RemoteChecksums
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

class EspeakDataUnavailableException(message: String) : IllegalStateException(message)

data class EspeakInstallProgress(
    val phase: Phase, val progress: Float
) {
    enum class Phase {
        DOWNLOADING, VERIFYING, EXTRACTING
    }
}

object EspeakData {
    private const val TAG = "EspeakData"
    private const val DATA_DIR = "espeak-ng-data"
    private const val TEMP_DIR = "espeak-ng-data.tmp"
    private const val ZIP_FILE = "espeak-ng-data.zip"
    private const val MAX_DOWNLOAD_BYTES = 100L * 1024L * 1024L
    private const val MAX_EXTRACTED_BYTES = 200L * 1024L * 1024L

    private val lock = Any()
    private val client by lazy {
        OkHttpClient.Builder().connectTimeout(30, TimeUnit.SECONDS).readTimeout(5, TimeUnit.MINUTES)
            .callTimeout(10, TimeUnit.MINUTES).retryOnConnectionFailure(true).build()
    }

    /**
     * 返回已安装的 espeak 数据目录；不会触发下载。
     */
    fun ensure(context: Context): File? {
        val targetDir = File(context.applicationContext.filesDir, DATA_DIR)
        return targetDir.takeIf { isReady(it) }
    }

    fun isReady(context: Context): Boolean {
        return isReady(File(context.applicationContext.filesDir, DATA_DIR))
    }

    /**
     * 下载并安装 espeak 数据。该函数会阻塞网络与解压，只应在后台线程调用。
     */
    fun install(
        context: Context, onProgress: (EspeakInstallProgress) -> Unit = {}
    ): File? {
        val appContext = context.applicationContext
        val targetDir = File(appContext.filesDir, DATA_DIR)
        if (isReady(targetDir)) return targetDir

        if (Looper.myLooper() == Looper.getMainLooper()) {
            Log.w(TAG, "不能在主线程安装 espeak-ng-data")
            return null
        }

        val url = RemoteAssets.espeakDataUrl
        if (url == null) {
            Log.w(TAG, "espeak-ng-data 下载地址未配置")
            return null
        }

        synchronized(lock) {
            if (isReady(targetDir)) return targetDir
            return runCatching {
                downloadAndExtract(appContext, url, targetDir, onProgress)
            }.onFailure { error ->
                Log.e(TAG, "安装 espeak-ng-data 失败", error)
            }.getOrNull()
        }
    }

    private fun isReady(dir: File): Boolean {
        return dir.isDirectory && File(dir, "phontab").isFile && File(
            dir,
            "phondata"
        ).isFile && File(dir, "phonindex").isFile
    }

    private fun downloadAndExtract(
        context: Context, url: String, targetDir: File, onProgress: (EspeakInstallProgress) -> Unit
    ): File {
        val cacheDir = File(context.cacheDir, "espeak-ng-data-download").apply {
            deleteRecursively()
            mkdirs()
        }
        try {
            val zipFile = File(cacheDir, ZIP_FILE)
            onProgress(EspeakInstallProgress(EspeakInstallProgress.Phase.DOWNLOADING, 0f))
            download(url, zipFile) { progress ->
                onProgress(
                    EspeakInstallProgress(
                        EspeakInstallProgress.Phase.DOWNLOADING, progress * 0.8f
                    )
                )
            }

            onProgress(EspeakInstallProgress(EspeakInstallProgress.Phase.VERIFYING, 0.85f))
            RemoteChecksums.sha256For(RemoteChecksums.ESPEAK_DATA_KEY)?.let { expected ->
                val actual = zipFile.sha256()
                if (!actual.equals(expected, ignoreCase = true)) {
                    throw IOException("espeak-ng-data 校验失败")
                }
            } ?: Log.w(TAG, "在线校验清单中缺少 espeak-ng-data 的 SHA-256")

            onProgress(EspeakInstallProgress(EspeakInstallProgress.Phase.EXTRACTING, 0.9f))
            val tempDir = File(context.filesDir, TEMP_DIR).apply {
                deleteRecursively()
                mkdirs()
            }
            try {
                extractZip(zipFile, tempDir)
                if (!isReady(tempDir)) {
                    throw IOException("espeak-ng-data 压缩包内容不完整")
                }
                targetDir.deleteRecursively()
                if (!tempDir.renameTo(targetDir)) {
                    tempDir.copyRecursively(targetDir, overwrite = true)
                    tempDir.deleteRecursively()
                }
            } finally {
                tempDir.deleteRecursively()
            }

            if (!isReady(targetDir)) {
                throw IOException("espeak-ng-data 解压失败")
            }
            onProgress(EspeakInstallProgress(EspeakInstallProgress.Phase.EXTRACTING, 0.99f))
            return targetDir
        } finally {
            cacheDir.deleteRecursively()
        }
    }

    private fun download(url: String, target: File, onProgress: (Float) -> Unit) {
        val request = Request.Builder().url(url).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("espeak-ng-data 下载失败：HTTP ${response.code}")
            }
            val body = response.body
            val contentLength = body.contentLength()
            if (contentLength > MAX_DOWNLOAD_BYTES) {
                throw IOException("espeak-ng-data 压缩包过大")
            }

            body.byteStream().use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    var total = 0L
                    var lastPercent = -1
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        total += read
                        if (total > MAX_DOWNLOAD_BYTES) {
                            throw IOException("espeak-ng-data 压缩包过大")
                        }
                        output.write(buffer, 0, read)
                        if (contentLength > 0) {
                            val percent = (total * 100 / contentLength).toInt()
                            if (percent != lastPercent) {
                                lastPercent = percent
                                onProgress((total.toFloat() / contentLength).coerceIn(0f, 1f))
                            }
                        }
                    }
                }
            }
        }
        if (target.length() <= 0L) {
            throw IOException("espeak-ng-data 下载内容为空")
        }
    }

    private fun extractZip(zipFile: File, targetDir: File) {
        val root = targetDir.canonicalFile
        var totalBytes = 0L
        zipFile.inputStream().buffered().use { input ->
            ZipInputStream(input).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory) {
                        val target = File(targetDir, entry.name).canonicalFile
                        if (target != root && !target.path.startsWith(root.path + File.separator)) {
                            throw IOException("espeak-ng-data 包含不安全路径：${entry.name}")
                        }
                        target.parentFile?.mkdirs()
                        target.outputStream().use { output ->
                            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                            while (true) {
                                val read = zip.read(buffer)
                                if (read == -1) break
                                totalBytes += read
                                if (totalBytes > MAX_EXTRACTED_BYTES) {
                                    throw IOException("espeak-ng-data 解压后过大")
                                }
                                output.write(buffer, 0, read)
                            }
                        }
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
        }
    }

    private fun File.sha256(): String {
        val digest = MessageDigest.getInstance("SHA-256")
        inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
