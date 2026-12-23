package com.ziegler.kighelper.utils.voice

/**
 * 端侧 TTS 运行时性能调优。
 *
 * 移动端大小核架构下，2~4 线程通常是 ONNX Runtime CPU 推理的甜点区；
 * 盲目使用全部核心会因小核拖尾和线程调度开销导致延迟反增。
 */
object TtsRuntimeTuning {
    fun recommendedCpuThreads(
        availableProcessors: Int = Runtime.getRuntime().availableProcessors()
    ): Int {
        return when {
            availableProcessors >= 8 -> 4
            availableProcessors >= 4 -> 2
            else -> 1
        }
    }
}
