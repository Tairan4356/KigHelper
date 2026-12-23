package com.ziegler.kighelper.utils.voice

import android.content.Context
import com.ziegler.kighelper.data.voice.VoiceEngineType
import com.ziegler.kighelper.data.voice.VoiceProfile
import java.io.File
import java.security.MessageDigest
import java.util.UUID

class SpeechAudioCache internal constructor(
    private val cacheDir: File, private val systemOutputFile: File?
) {
    constructor(context: Context) : this(
        cacheDir = File(context.applicationContext.cacheDir, CACHE_DIR_NAME),
        systemOutputFile = File(context.applicationContext.cacheDir, SYSTEM_OUTPUT_FILE)
    )

    init {
        cacheDir.mkdirs()
    }

    fun resolve(text: String, profile: VoiceProfile, extraKey: String = ""): File {
        val fileName = "${cacheKey(text, profile, extraKey)}.wav"
        val modelId = profile.modelId?.takeIf {
            profile.engineOrDefault == VoiceEngineType.OFFLINE_NEURAL && it.isNotBlank()
        }
        return if (modelId != null) {
            File(modelCacheDir(modelId), fileName)
        } else {
            File(cacheDir, fileName)
        }
    }

    fun getIfExists(text: String, profile: VoiceProfile, extraKey: String = ""): File? {
        return resolve(text, profile, extraKey).takeIf { it.exists() && it.length() > 0L }
    }

    fun modelCacheDir(modelId: String): File {
        return File(File(cacheDir, MODEL_CACHE_SUBDIR), sanitizeModelDirName(modelId))
    }

    fun cacheSizeBytesForModel(modelId: String): Long {
        val dir = modelCacheDir(modelId)
        if (!dir.isDirectory) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    fun clearForModel(modelId: String) {
        modelCacheDir(modelId).deleteRecursively()
    }

    /**
     * 先写入临时文件再原子重命名，避免合成中途异常或进程终止在缓存中留下损坏音频。
     */
    fun writeWavAtomically(targetFile: File, chunks: List<FloatArray>, sampleRate: Int): File? {
        if (chunks.isEmpty() || chunks.all { it.isEmpty() } || sampleRate <= 0) return null
        targetFile.parentFile?.mkdirs()
        val tempFile = File(targetFile.parentFile, "${targetFile.name}.${UUID.randomUUID()}.tmp")
        return runCatching {
            VoiceAudioProcessor.writeWavChunks(tempFile, chunks, sampleRate)
            if (!tempFile.exists() || tempFile.length() <= 0L) {
                tempFile.delete()
                return null
            }
            if (targetFile.exists()) {
                targetFile.delete()
            }
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }
            targetFile.takeIf { it.exists() && it.length() > 0L }
        }.onFailure {
            tempFile.delete()
        }.getOrNull()
    }

    fun writeWavAtomically(targetFile: File, samples: FloatArray, sampleRate: Int): File? {
        return writeWavAtomically(targetFile, listOf(samples), sampleRate)
    }

    fun clear() {
        cacheDir.listFiles()?.forEach { it.deleteRecursively() }
        systemOutputFile?.delete()
    }

    fun cacheSizeBytes(): Long {
        return cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    internal fun cacheKey(text: String, profile: VoiceProfile, extraKey: String): String {
        val rawKey = buildString {
            append(CACHE_VERSION)
            append('|')
            append(profile.engineOrDefault.name)
            append('|')
            append(profile.modelId.orEmpty())
            append('|')
            append(profile.speakerId)
            append('|')
            append(profile.toTtsParams())
            append('|')
            append(profile.pitch)
            append('|')
            append(profile.warmth)
            append('|')
            append(profile.expressiveness)
            append('|')
            append(profile.age)
            append('|')
            append(extraKey)
            append('|')
            append(text.trim())
        }
        return rawKey.sha256()
    }

    private fun String.sha256(): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun sanitizeModelDirName(modelId: String): String {
        val sanitized = modelId.trim().replace(Regex("[^A-Za-z0-9._-]"), "_")
        return sanitized.ifBlank { "default" }
    }

    private companion object {
        private const val CACHE_DIR_NAME = "tts_audio"
        private const val MODEL_CACHE_SUBDIR = "models"
        private const val CACHE_VERSION = "v3"
        private const val SYSTEM_OUTPUT_FILE = "tts_system_output.wav"
    }
}
