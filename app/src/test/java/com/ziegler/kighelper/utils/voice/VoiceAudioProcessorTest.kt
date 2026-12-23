package com.ziegler.kighelper.utils.voice

import com.ziegler.kighelper.data.voice.VoiceProfile
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class VoiceAudioProcessorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun streamProcessorMatchesBatchProcessAcrossChunkBoundaries() {
        val profile = VoiceProfile.defaultProfile().copy(
            pitch = 1.0f, warmth = 0.85f, expressiveness = 0.75f
        )
        val samples = FloatArray(1000) { i -> kotlin.math.sin(i * 0.1f) * 0.8f }

        val batch = VoiceAudioProcessor.process(samples, profile)

        val stream = VoiceAudioProcessor.StreamProcessor(profile)
        val part1 = stream.process(samples.copyOfRange(0, 333))
        val part2 = stream.process(samples.copyOfRange(333, 777))
        val part3 = stream.process(samples.copyOfRange(777, 1000))
        val combined = part1 + part2 + part3

        assertArrayEquals(batch, combined, 1e-6f)
    }

    @Test
    fun writeWavChunksProducesValidRiffHeaderAndPcmPayload() {
        val outFile = File(tempFolder.root, "sample.wav")
        val chunk1 = floatArrayOf(0f, 0.5f, -0.5f)
        val chunk2 = floatArrayOf(1.5f, -1.5f)
        val sampleRate = 22050

        VoiceAudioProcessor.writeWavChunks(outFile, listOf(chunk1, chunk2), sampleRate)

        val bytes = outFile.readBytes()
        assertEquals(44 + 5 * 2, bytes.size)

        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val riff = ByteArray(4).also { buf.get(it) }
        assertEquals("RIFF", String(riff, Charsets.US_ASCII))
        assertEquals(36 + 10, buf.int)
        val wave = ByteArray(4).also { buf.get(it) }
        assertEquals("WAVE", String(wave, Charsets.US_ASCII))
        val fmt = ByteArray(4).also { buf.get(it) }
        assertEquals("fmt ", String(fmt, Charsets.US_ASCII))
        assertEquals(16, buf.int)
        assertEquals(1.toShort(), buf.short)
        assertEquals(1.toShort(), buf.short)
        assertEquals(sampleRate, buf.int)
        assertEquals(sampleRate * 2, buf.int)
        assertEquals(2.toShort(), buf.short)
        assertEquals(16.toShort(), buf.short)
        val data = ByteArray(4).also { buf.get(it) }
        assertEquals("data", String(data, Charsets.US_ASCII))
        assertEquals(10, buf.int)

        assertEquals(0.toShort(), buf.short)
        assertEquals(16384.toShort(), buf.short)
        assertEquals((-16383).toShort(), buf.short)
        assertEquals(Short.MAX_VALUE, buf.short)
        assertEquals((-Short.MAX_VALUE).toShort(), buf.short)
    }

    @Test
    fun sherpaAudioChunkCallbackExposesExactJniSignature() {
        val callback = SherpaAudioChunkCallback { samples -> samples.size }
        val method = callback.javaClass.getMethod("invoke", FloatArray::class.java)
        assertEquals(Int::class.javaObjectType, method.returnType)
        assertEquals(3, method.invoke(callback, floatArrayOf(0.1f, 0.2f, 0.3f)))
    }
}
