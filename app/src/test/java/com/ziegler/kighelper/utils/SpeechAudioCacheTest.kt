package com.ziegler.kighelper.utils

import com.ziegler.kighelper.data.VoiceEngineType
import com.ziegler.kighelper.data.VoiceProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SpeechAudioCacheTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun writeWavAtomicallyPersistsFileWithoutTempLeftovers() {
        val cacheDir = File(tempFolder.root, "tts_audio")
        val cache = SpeechAudioCache(cacheDir = cacheDir, systemOutputFile = null)
        val profile = VoiceProfile.defaultProfile().copy(
            engine = VoiceEngineType.OFFLINE_NEURAL, modelId = "melo_zh_en"
        )

        val target = cache.resolve("你好世界", profile, "kigvpk|0.667")
        val written = cache.writeWavAtomically(
            targetFile = target,
            chunks = listOf(floatArrayOf(0.1f, -0.2f), floatArrayOf(0.3f)),
            sampleRate = 22050
        )

        assertNotNull(written)
        assertEquals(target, cache.getIfExists("你好世界", profile, "kigvpk|0.667"))
        assertTrue(cacheDir.listFiles()?.none { it.name.endsWith(".tmp") } == true)
    }

    @Test
    fun cacheKeyDistinguishesProfileParamsAndExtraKey() {
        val cache = SpeechAudioCache(
            cacheDir = File(tempFolder.root, "tts_audio"), systemOutputFile = null
        )
        val base = VoiceProfile.defaultProfile().copy(
            engine = VoiceEngineType.OFFLINE_NEURAL, modelId = "model_a", warmth = 0.5f
        )

        val keyBase = cache.cacheKey("hello", base, "kigvpk|a")
        val keyExtra = cache.cacheKey("hello", base, "kigvpk|b")
        val keyWarmth = cache.cacheKey("hello", base.copy(warmth = 0.9f), "kigvpk|a")
        val keyModel = cache.cacheKey("hello", base.copy(modelId = "model_b"), "kigvpk|a")

        assertNotEquals(keyBase, keyExtra)
        assertNotEquals(keyBase, keyWarmth)
        assertNotEquals(keyBase, keyModel)
    }

    @Test
    fun clearDeletesCachedAudioAndSystemOutput() {
        val cacheDir = File(tempFolder.root, "tts_audio")
        val systemFile = File(tempFolder.root, "tts_system_output.wav").apply {
            writeBytes(byteArrayOf(1, 2, 3))
        }
        val cache = SpeechAudioCache(cacheDir = cacheDir, systemOutputFile = systemFile)
        val profile = VoiceProfile.defaultProfile().copy(engine = VoiceEngineType.OFFLINE_NEURAL)
        val target = cache.resolve("test", profile)
        cache.writeWavAtomically(target, floatArrayOf(0.2f, 0.3f), 16000)

        cache.clear()

        assertNull(cache.getIfExists("test", profile))
        assertEquals(0L, cache.cacheSizeBytes())
        assertTrue(!systemFile.exists())
    }

    @Test
    fun perModelCacheTracksSizeAndClearsIndependently() {
        val cacheDir = File(tempFolder.root, "tts_audio")
        val cache = SpeechAudioCache(cacheDir = cacheDir, systemOutputFile = null)
        val profileA = VoiceProfile.defaultProfile().copy(
            engine = VoiceEngineType.OFFLINE_NEURAL, modelId = "model_alpha"
        )
        val profileB = VoiceProfile.defaultProfile().copy(
            engine = VoiceEngineType.OFFLINE_NEURAL, modelId = "model_beta"
        )

        val fileA = cache.resolve("你好", profileA, "extraA")
        val fileB = cache.resolve("hello", profileB, "extraB")
        cache.writeWavAtomically(fileA, floatArrayOf(0.1f, 0.2f, 0.3f), 16000)
        cache.writeWavAtomically(fileB, floatArrayOf(0.4f, 0.5f, 0.6f), 16000)

        assertTrue(cache.cacheSizeBytesForModel("model_alpha") > 0L)
        assertTrue(cache.cacheSizeBytesForModel("model_beta") > 0L)
        assertEquals(
            cache.cacheSizeBytesForModel("model_alpha") + cache.cacheSizeBytesForModel("model_beta"),
            cache.cacheSizeBytes()
        )

        cache.clearForModel("model_alpha")

        assertEquals(0L, cache.cacheSizeBytesForModel("model_alpha"))
        assertNull(cache.getIfExists("你好", profileA, "extraA"))
        assertNotNull(cache.getIfExists("hello", profileB, "extraB"))
        assertTrue(cache.cacheSizeBytesForModel("model_beta") > 0L)
    }
}
