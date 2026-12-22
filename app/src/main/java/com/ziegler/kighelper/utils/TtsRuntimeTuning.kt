package com.ziegler.kighelper.utils

/**
 * 端侧 TTS 运行时性能调优与分句工具。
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

    /**
     * 将长文本按句末标点或换行切分为短句，供无原生分句回调的后端流式逐句输出。
     * 避免切分英文小数点（如 3.14）或连续省略号中间位置。
     */
    fun splitSentences(text: String): List<String> {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return emptyList()

        val result = mutableListOf<String>()
        val current = StringBuilder()
        for (index in trimmed.indices) {
            val ch = trimmed[index]
            current.append(ch)
            val isHardBreak = ch in HARD_SENTENCE_ENDINGS
            val isAsciiPeriodBreak = ch == '.' && isAsciiSentenceBoundary(trimmed, index)
            if (isHardBreak || isAsciiPeriodBreak) {
                val sentence = current.toString().trim()
                if (sentence.isNotEmpty()) {
                    result.add(sentence)
                }
                current.clear()
            }
        }
        val tail = current.toString().trim()
        if (tail.isNotEmpty()) {
            result.add(tail)
        }
        return result
    }

    private fun isAsciiSentenceBoundary(text: String, index: Int): Boolean {
        val prev = text.getOrNull(index - 1)
        val next = text.getOrNull(index + 1)
        if (prev?.isDigit() == true && next?.isDigit() == true) return false
        if (prev == '.' || next == '.') return false
        return next == null || next.isWhitespace()
    }

    private val HARD_SENTENCE_ENDINGS = setOf('。', '！', '？', '!', '?', '\n', '；', ';')
}
