package com.ziegler.kighelper.data

import android.util.Log
import com.google.gson.JsonParser
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class RemoteChecksum(val sha256: String, val size: Long? = null)

object RemoteChecksums {
    const val ESPEAK_DATA_KEY = "tts/espeak-ng-data.zip"

    private const val TAG = "RemoteChecksums"
    private const val RETRY_AFTER_MS = 30_000L

    private val client = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS).build()

    private var cache: Map<String, RemoteChecksum>? = null
    private var lastFailureAt = 0L

    fun fontKey(fontId: String, fileName: String): String = "fonts/$fontId/$fileName"

    fun ttsModelKey(fileName: String): String = "tts/models/${fileName.trimStart('/')}"

    fun sha256Of(file: File): String = file.sha256()

    fun sha256For(key: String): String? = checksumFor(key)?.sha256

    fun checksumFor(key: String): RemoteChecksum? {
        return checksums()[key.trimStart('/')]
    }

    fun verify(file: File, key: String): Boolean? {
        val expected = checksumFor(key)?.sha256 ?: return null
        return file.sha256().equals(expected, ignoreCase = true)
    }

    fun clearCache() {
        synchronized(this) {
            cache = null
            lastFailureAt = 0L
        }
    }

    private fun checksums(): Map<String, RemoteChecksum> {
        synchronized(this) {
            cache?.let { return it }
            if (lastFailureAt != 0L && System.currentTimeMillis() - lastFailureAt < RETRY_AFTER_MS) {
                return emptyMap()
            }
            return runCatching { fetchChecksums() }.onSuccess {
                cache = it
                lastFailureAt = 0L
            }.onFailure {
                lastFailureAt = System.currentTimeMillis()
                Log.w(TAG, "读取在线校验清单失败", it)
            }.getOrDefault(emptyMap())
        }
    }

    private fun fetchChecksums(): Map<String, RemoteChecksum> {
        val url = RemoteAssets.checksumsUrl ?: return emptyMap()
        val request = Request.Builder().url(url).header("Accept", "application/json").build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("checksums.json HTTP ${response.code}")
            }
            val root = JsonParser.parseString(response.body.string()).asJsonObject
            val files = root.getAsJsonObject("files") ?: return emptyMap()
            return buildMap {
                files.entrySet().forEach { (path, value) ->
                    val entry = value.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
                    val sha256 =
                        entry.get("sha256")?.takeIf { it.isJsonPrimitive }?.asString?.trim()
                            ?.takeIf { it.isNotEmpty() } ?: return@forEach
                    val size = entry.get("size")?.takeIf { it.isJsonPrimitive }
                        ?.let { primitive -> runCatching { primitive.asLong }.getOrNull() }
                    put(path.trimStart('/'), RemoteChecksum(sha256, size))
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
