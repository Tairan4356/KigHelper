package com.ziegler.kighelper.utils.voice

import com.ziegler.kighelper.data.voice.TtsLanguageOption
import java.util.Locale

/**
 * 语音合成前的文本预处理、多语言脚本识别与繁简适配工具。
 *
 * 职责：
 * 1. 清洗会干扰端侧神经 TTS 音素前端的 Emoji、装饰符号和常见颜文字；
 * 2. 识别文本主语言（zh-CN / zh-TW / ja / en）及中英混排（code-switching）；
 * 3. 在将繁体中文文本路由至仅支持简体中文的端侧模型时，提供轻量繁转简适配，避免 OOV 静音或读错。
 */
object TtsTextPreprocessor {

    data class TextAnalysis(
        val cleanedText: String,
        val primaryLanguage: String,
        val detectedLanguages: Set<String>,
        val isMixedZhEn: Boolean,
        val hasTraditionalChinese: Boolean
    )

    // 常见颜文字括号片段（要求内部含典型装饰/颜文字元，避免误删普通括号注释如 "(拍照)" 或 "(hello)"）
    private val KAOMOJI_PAREN_REGEX = Regex(
        """[╮╭ヾﾉ\\/]?\s*[（(][^)）]{1,18}[)）]\s*[╯╰ﾉヾ\\/︵┻━┬☆♡♪~*]*"""
    )
    private val KAOMOJI_SIGNAL_CHARS = setOf(
        '▽',
        'ω',
        '・',
        '°',
        '□',
        '｡',
        '•',
        '︿',
        '≦',
        '≧',
        '´',
        '`',
        '╯',
        '╰',
        '╮',
        '╭',
        'Д',
        '∀',
        'ε',
        'з',
        'っ',
        'ﾉ',
        'ヾ',
        '☆',
        '★',
        '♡',
        '♥',
        '♪',
        '♫',
        '✿',
        '❀',
        '✧',
        '✦',
        'ಥ',
        '╥',
        '﹏',
        '＞',
        '＜',
        '＾',
        '^',
        '¬',
        '￣',
        '▽',
        '∇',
        '益',
        '皿',
        '｀',
        'ˊ',
        'ˋ',
        'ﾟ',
        'д',
        'ㅂ',
        'ㅅ',
        'ㅍ',
        'ㅁ',
        'ㅎ',
        '艸',
        'ゝ',
        '〃'
    )
    private val MULTI_SPACE_REGEX = Regex("""\s+""")
    private val SPACE_BEFORE_CJK_PUNCT_REGEX = Regex("""\s+([。，、！？；：）》」』])""")

    /**
     * 清除 Emoji、装饰符与颜文字，保留正常语言文字、数字及标点。
     */
    fun stripNonSpeechSymbols(raw: String): String {
        if (raw.isEmpty()) return ""
        val withoutKaomoji = KAOMOJI_PAREN_REGEX.replace(raw) { match ->
            val value = match.value
            if (looksLikeKaomoji(value)) " " else value
        }

        val sb = StringBuilder(withoutKaomoji.length)
        var i = 0
        while (i < withoutKaomoji.length) {
            val cp = withoutKaomoji.codePointAt(i)
            val charCount = Character.charCount(cp)
            if (!isNonSpeechCodePoint(cp)) {
                sb.appendCodePoint(cp)
            } else if (sb.isNotEmpty() && !sb.last().isWhitespace()) {
                sb.append(' ')
            }
            i += charCount
        }

        return sb.toString().replace(MULTI_SPACE_REGEX, " ")
            .replace(SPACE_BEFORE_CJK_PUNCT_REGEX, "$1").trim()
    }

    /**
     * 分析文本语言构成并返回清洗结果。
     */
    fun analyze(rawText: String, appLanguageTag: String = "zh-CN"): TextAnalysis {
        val cleaned = stripNonSpeechSymbols(rawText)
        var kanaCount = 0
        var hangulCount = 0
        var hanCount = 0
        var cyrillicCount = 0
        var arabicCount = 0
        var thaiCount = 0
        var devanagariCount = 0
        var greekCount = 0
        var hebrewCount = 0
        var latinCount = 0
        var hasTraditionalOnly = false

        var i = 0
        while (i < cleaned.length) {
            val ch = cleaned[i]
            val code = ch.code
            when {
                isKana(code) -> kanaCount++
                isHangul(code) -> hangulCount++
                isHan(code) -> {
                    hanCount++
                    if (ch in TraditionalToSimplifiedMap.CHAR_MAP) {
                        hasTraditionalOnly = true
                    }
                }

                isCyrillic(code) -> cyrillicCount++
                isArabic(code) -> arabicCount++
                isThai(code) -> thaiCount++
                isDevanagari(code) -> devanagariCount++
                isGreek(code) -> greekCount++
                isHebrew(code) -> hebrewCount++
                ch in 'A'..'Z' || ch in 'a'..'z' -> latinCount++
            }
            i++
        }

        val detected = linkedSetOf<String>()
        val prefersTraditional = hasTraditionalOnly || isTraditionalChineseTag(appLanguageTag)
        if (kanaCount > 0) {
            detected.add("ja")
        } else if (hangulCount > 0) {
            detected.add("ko")
        } else if (hanCount > 0) {
            detected.add(if (prefersTraditional) "zh-TW" else "zh-CN")
        }
        if (cyrillicCount > 0) detected.add("ru")
        if (arabicCount > 0) detected.add("ar")
        if (thaiCount > 0) detected.add("th")
        if (devanagariCount > 0) detected.add("hi")
        if (greekCount > 0) detected.add("el")
        if (hebrewCount > 0) detected.add("he")
        if (latinCount > 0) {
            detected.add("en")
        }

        val primaryLanguage = when {
            kanaCount > 0 -> "ja"
            hangulCount > 0 -> "ko"
            hanCount > 0 -> if (prefersTraditional) "zh-TW" else "zh-CN"
            cyrillicCount > 0 -> "ru"
            arabicCount > 0 -> "ar"
            thaiCount > 0 -> "th"
            devanagariCount > 0 -> "hi"
            greekCount > 0 -> "el"
            hebrewCount > 0 -> "he"
            latinCount > 0 -> "en"
            else -> normalizeAppLanguageFallback(appLanguageTag)
        }

        val isMixedZhEn = kanaCount == 0 && hangulCount == 0 && hanCount > 0 && latinCount >= 2

        return TextAnalysis(
            cleanedText = cleaned,
            primaryLanguage = primaryLanguage,
            detectedLanguages = detected,
            isMixedZhEn = isMixedZhEn,
            hasTraditionalChinese = hasTraditionalOnly
        )
    }

    /**
     * 结合用户 TTS 语言偏好与应用语言，推导本次朗读的目标语言标签。
     */
    fun resolveTargetLanguage(
        analysis: TextAnalysis, option: TtsLanguageOption, appLanguageTag: String
    ): String {
        option.languageTag?.let { return it }
        if (option == TtsLanguageOption.FOLLOW_APP) {
            val appFallback = normalizeAppLanguageFallback(appLanguageTag)
            val appBucket = canonicalLanguageBucket(appFallback)
            // 如果文本明显属于另一种脚本（例如中文界面下输入了日文或纯英文短语），优先按文本脚本路由
            if (analysis.detectedLanguages.isNotEmpty() && analysis.detectedLanguages.none {
                    canonicalLanguageBucket(
                        it
                    ) == appBucket
                }) {
                return analysis.primaryLanguage
            }
            return appFallback
        }
        return analysis.primaryLanguage
    }

    /**
     * 将常见繁体中文字符转换为简体中文，供仅覆盖简体字表的端侧中文模型使用。
     */
    fun toSimplifiedChinese(text: String): String {
        if (text.isEmpty()) return text
        var changed = false
        val sb = StringBuilder(text.length)
        for (ch in text) {
            val mapped = TraditionalToSimplifiedMap.CHAR_MAP[ch]
            if (mapped != null) {
                sb.append(mapped)
                changed = true
            } else {
                sb.append(ch)
            }
        }
        return if (changed) sb.toString() else text
    }

    private fun looksLikeKaomoji(segment: String): Boolean {
        val inner = segment.substringAfter('(').substringAfter('（').substringBeforeLast(')')
            .substringBeforeLast('）').trim()
        if (inner.isEmpty()) return false
        var signalCount = 0
        var wordCount = 0
        for (ch in inner) {
            when {
                ch in KAOMOJI_SIGNAL_CHARS -> signalCount++
                isHan(ch.code) || isKana(ch.code) -> wordCount++
                ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' -> wordCount++
            }
        }
        if (signalCount == 0) return false
        // 如果包含颜文字元且正常文字极少，认定为颜文字
        return wordCount <= 2 || signalCount >= wordCount
    }

    private fun isNonSpeechCodePoint(cp: Int): Boolean {
        return when (cp) {
            0x200D, // Zero Width Joiner
            0x20E3, // Combining Enclosing Keycap
            0xFE0E, 0xFE0F, // Variation Selectors
            0x200B, 0x200C, 0xFEFF -> true

            in 0x1F000..0x1FAFF, // Emoji / Pictographs / Emoticons / Symbols
            in 0x2300..0x23FF,   // Misc Technical (⌚⏰ etc.)
            in 0x2500..0x257F,   // Box Drawing (┻━┻ etc.)
            in 0x25A0..0x25FF,   // Geometric Shapes (★☆●■)
            in 0x2600..0x27BF,   // Misc Symbols & Dingbats (☀✨❤✔)
            in 0x2B00..0x2BFF,   // Misc Symbols & Arrows (⭐⬇)
            in 0xE0020..0xE007F -> true

            else -> false
        }
    }

    private fun isKana(code: Int): Boolean {
        return code in 0x3040..0x309F || // Hiragana
                code in 0x30A0..0x30FF ||    // Katakana
                code in 0x31F0..0x31FF ||    // Katakana Phonetic Extensions
                code in 0xFF66..0xFF9F       // Halfwidth Katakana
    }

    private fun isHan(code: Int): Boolean {
        return code in 0x3400..0x4DBF || code in 0x4E00..0x9FFF
    }

    private fun isHangul(code: Int): Boolean {
        return code in 0xAC00..0xD7AF || code in 0x1100..0x11FF || code in 0x3130..0x318F
    }

    private fun isCyrillic(code: Int): Boolean = code in 0x0400..0x04FF

    private fun isArabic(code: Int): Boolean = code in 0x0600..0x06FF

    private fun isThai(code: Int): Boolean = code in 0x0E00..0x0E7F

    private fun isDevanagari(code: Int): Boolean = code in 0x0900..0x097F

    private fun isGreek(code: Int): Boolean = code in 0x0370..0x03FF

    private fun isHebrew(code: Int): Boolean = code in 0x0590..0x05FF

    private fun isTraditionalChineseTag(tag: String): Boolean {
        val normalized = tag.replace('_', '-').lowercase(Locale.ROOT)
        return normalized == "zh-tw" || normalized == "zh-hk" || normalized == "zh-mo" || normalized.contains(
            "hant"
        )
    }

    private fun normalizeAppLanguageFallback(appLanguageTag: String): String {
        val normalized = appLanguageTag.replace('_', '-').trim()
        if (normalized.isEmpty()) return "en"
        val lower = normalized.lowercase(Locale.ROOT)
        return when {
            lower == "zh-tw" || lower == "zh-hk" || lower.contains("hant") -> "zh-TW"
            lower == "zh" || lower.startsWith("zh-") -> "zh-CN"
            lower == "ja" || lower.startsWith("ja-") -> "ja"
            lower == "en" || lower.startsWith("en-") -> "en"
            else -> normalized
        }
    }
}
