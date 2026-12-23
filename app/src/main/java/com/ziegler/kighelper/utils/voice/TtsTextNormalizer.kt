package com.ziegler.kighelper.utils.voice

import java.util.Locale

/** 按朗读语言调整标点，避免英文文本被追加中文全角标点。 */
object TtsTextNormalizer {
    fun normalize(text: String, expressiveness: Float, languageTag: String): String {
        val language = Locale.forLanguageTag(languageTag).language.lowercase(Locale.ROOT)
        val cjk = language == "zh" || language == "ja"
        var normalized = text.replace(Regex("\\s+"), " ").trim()
        if (normalized.isEmpty()) return normalized

        if (cjk) {
            normalized = normalized.replace("...", "……")
        }

        return when {
            expressiveness < 0.35f -> normalized.replace(Regex("[！!]+"), period(language))
            expressiveness > 0.7f && !normalized.endsWithAny(terminalPunctuation(language)) -> {
                normalized + exclamation(language)
            }

            else -> normalized
        }
    }

    private fun period(language: String): String = if (language == "en") "." else "。"

    private fun exclamation(language: String): String = if (language == "en") "!" else "！"

    private fun terminalPunctuation(language: String): Array<String> {
        return if (language == "en") {
            arrayOf(".", "!", "?", "…", "。", "！", "？")
        } else {
            arrayOf("。", "！", "？", "…", ".", "!", "?")
        }
    }

    private fun String.endsWithAny(suffixes: Array<String>): Boolean {
        return suffixes.any { endsWith(it) }
    }
}
