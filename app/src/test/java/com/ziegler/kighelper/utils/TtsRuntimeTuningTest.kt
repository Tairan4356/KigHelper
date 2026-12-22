package com.ziegler.kighelper.utils

import org.junit.Assert.assertEquals
import org.junit.Test

class TtsRuntimeTuningTest {

    @Test
    fun recommendedCpuThreadsScalesConservatively() {
        assertEquals(1, TtsRuntimeTuning.recommendedCpuThreads(1))
        assertEquals(1, TtsRuntimeTuning.recommendedCpuThreads(2))
        assertEquals(2, TtsRuntimeTuning.recommendedCpuThreads(4))
        assertEquals(2, TtsRuntimeTuning.recommendedCpuThreads(6))
        assertEquals(4, TtsRuntimeTuning.recommendedCpuThreads(8))
        assertEquals(4, TtsRuntimeTuning.recommendedCpuThreads(12))
    }

    @Test
    fun splitSentencesHandlesCjkAndNewlines() {
        assertEquals(
            listOf("你好！", "请问可以合影吗？", "谢谢你。"),
            TtsRuntimeTuning.splitSentences("你好！请问可以合影吗？\n谢谢你。")
        )
    }

    @Test
    fun splitSentencesPreservesDecimalsAndEllipsis() {
        assertEquals(
            listOf("Version 3.14 is ready.", "Wait... okay!"),
            TtsRuntimeTuning.splitSentences("Version 3.14 is ready. Wait... okay!")
        )
    }

    @Test
    fun splitSentencesReturnsEmptyForBlankInput() {
        assertEquals(emptyList<String>(), TtsRuntimeTuning.splitSentences("   \n  "))
    }

    @Test
    fun sherpaAudioChunkCallbackExposesExactJniSignature() {
        val callback = SherpaAudioChunkCallback { samples -> samples.size }
        val method = callback.javaClass.getMethod("invoke", FloatArray::class.java)
        assertEquals(Int::class.javaObjectType, method.returnType)
        assertEquals(3, method.invoke(callback, floatArrayOf(0.1f, 0.2f, 0.3f)))
    }
}
