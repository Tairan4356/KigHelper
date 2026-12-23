package com.ziegler.kighelper.utils.voice

import com.ziegler.kighelper.data.voice.VoiceProfile
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.roundToInt

object VoiceAudioProcessor {
    /**
     * 跨分块保持低通滤波器状态的有状态流式处理器，避免分块衔接处出现爆音。
     */
    class StreamProcessor(profile: VoiceProfile) {
        private val pitchShift = profile.pitch.coerceIn(0.9f, 1.1f)
        private val needsPitchShift = abs(pitchShift - 1f) > 0.015f
        private val warmthAmount = ((profile.warmth.coerceIn(0f, 1f) - 0.5f) * 2f).coerceIn(-1f, 1f)
        private val applyWarmthFilter = abs(warmthAmount) >= 0.04f
        private val gain = (0.98f + (profile.expressiveness - 0.5f) * 0.12f).coerceIn(0.92f, 1.06f)
        private var low = 0f

        fun process(samples: FloatArray): FloatArray {
            if (samples.isEmpty()) return samples

            val input = if (needsPitchShift) {
                resampleForPitch(samples, pitchShift)
            } else {
                samples
            }

            // 将温暖度滤波、增益与柔限幅合并为单遍遍历，减少中间数组分配
            val output = FloatArray(input.size)
            var currentLow = low
            for (index in input.indices) {
                var value = input[index]
                if (applyWarmthFilter) {
                    currentLow += WARMTH_ALPHA * (value - currentLow)
                    val high = value - currentLow
                    value = if (warmthAmount > 0f) {
                        value * (1f - warmthAmount * 0.28f) + currentLow * (warmthAmount * 0.28f)
                    } else {
                        value + high * (-warmthAmount * 0.18f)
                    }
                }
                val amplified = value * gain
                output[index] = amplified / (1f + abs(amplified) * 0.08f)
            }
            low = currentLow
            return output
        }
    }

    fun process(samples: FloatArray, profile: VoiceProfile): FloatArray {
        if (samples.isEmpty()) return samples
        return StreamProcessor(profile).process(samples)
    }

    fun toPcm16(samples: FloatArray): ShortArray {
        return ShortArray(samples.size) { index ->
            (samples[index].coerceIn(-1f, 1f) * Short.MAX_VALUE).roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
    }

    /**
     * 使用 64KB 缓冲流与小端 ByteBuffer 批量写入 WAV，无需把分块拼接为连续大数组。
     */
    fun writeWavChunks(file: File, chunks: List<FloatArray>, sampleRate: Int) {
        val totalSamples = chunks.sumOf { it.size.toLong() }
        val dataSize =
            (totalSamples * BYTES_PER_SAMPLE).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

        file.parentFile?.mkdirs()
        BufferedOutputStream(FileOutputStream(file), IO_BUFFER_BYTES).use { output ->
            val header = ByteBuffer.allocate(WAV_HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN)
            header.put("RIFF".toByteArray(Charsets.US_ASCII))
            header.putInt(36 + dataSize)
            header.put("WAVE".toByteArray(Charsets.US_ASCII))
            header.put("fmt ".toByteArray(Charsets.US_ASCII))
            header.putInt(16)
            header.putShort(1) // PCM
            header.putShort(1) // Mono
            header.putInt(sampleRate)
            header.putInt(sampleRate * BYTES_PER_SAMPLE)
            header.putShort(BYTES_PER_SAMPLE.toShort())
            header.putShort(16)
            header.put("data".toByteArray(Charsets.US_ASCII))
            header.putInt(dataSize)
            output.write(header.array())

            val pcmBytes = ByteArray(PCM_CHUNK_SAMPLES * BYTES_PER_SAMPLE)
            val pcmBuffer = ByteBuffer.wrap(pcmBytes).order(ByteOrder.LITTLE_ENDIAN)

            for (chunk in chunks) {
                var offset = 0
                while (offset < chunk.size) {
                    val count = minOf(PCM_CHUNK_SAMPLES, chunk.size - offset)
                    pcmBuffer.clear()
                    for (i in 0 until count) {
                        val sample = chunk[offset + i].coerceIn(-1f, 1f)
                        val pcm = (sample * Short.MAX_VALUE).roundToInt()
                            .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                        pcmBuffer.putShort(pcm)
                    }
                    output.write(pcmBytes, 0, count * BYTES_PER_SAMPLE)
                    offset += count
                }
            }
        }
    }

    private fun resampleForPitch(samples: FloatArray, pitchShift: Float): FloatArray {
        val outputSize = (samples.size / pitchShift).roundToInt().coerceAtLeast(1)
        val output = FloatArray(outputSize)
        val step = samples.size.toFloat() / outputSize

        for (index in output.indices) {
            val sourcePosition = index * step
            val left = sourcePosition.toInt().coerceIn(0, samples.lastIndex)
            val right = (left + 1).coerceAtMost(samples.lastIndex)
            val fraction = sourcePosition - left
            output[index] = samples[left] * (1f - fraction) + samples[right] * fraction
        }

        return output
    }

    private const val BYTES_PER_SAMPLE = 2
    private const val WAV_HEADER_BYTES = 44
    private const val IO_BUFFER_BYTES = 64 * 1024
    private const val PCM_CHUNK_SAMPLES = 4096
    private const val WARMTH_ALPHA = 0.08f
}
