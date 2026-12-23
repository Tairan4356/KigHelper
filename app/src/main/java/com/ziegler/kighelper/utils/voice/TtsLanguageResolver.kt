package com.ziegler.kighelper.utils.voice

import com.ziegler.kighelper.data.voice.TtsLanguageOption
import java.util.Locale

/** 系统 TTS 使用语言的推导与回退顺序。 */
object TtsLanguageResolver {
    private val kanaRegex = Regex("[\\u3040-\\u30ff]")
    private val hangulRegex = Regex("[\\uac00-\\ud7af\\u1100-\\u11ff\\u3130-\\u318f]")
    private val hanRegex = Regex("[\\u3400-\\u9fff]")
    private val cyrillicRegex = Regex("[\\u0400-\\u04ff]")
    private val arabicRegex = Regex("[\\u0600-\\u06ff]")
    private val thaiRegex = Regex("[\\u0e00-\\u0e7f]")
    private val devanagariRegex = Regex("[\\u0900-\\u097f]")
    private val greekRegex = Regex("[\\u0370-\\u03ff]")
    private val hebrewRegex = Regex("[\\u0590-\\u05ff]")

    /**
     * 自动模式按文本脚本推断；无法判断时使用英文。
     * 跟随界面模式直接使用当前应用语言。
     */
    fun preferredLocale(
        option: TtsLanguageOption, appLanguageTag: String, text: String
    ): Locale {
        option.languageTag?.let { return Locale.forLanguageTag(it) }
        if (option == TtsLanguageOption.FOLLOW_APP) {
            return localeOrFallback(appLanguageTag, Locale.ENGLISH)
        }

        return when {
            kanaRegex.containsMatchIn(text) -> Locale.JAPANESE
            hangulRegex.containsMatchIn(text) -> Locale.KOREAN
            hanRegex.containsMatchIn(text) -> {
                val appLocale = localeOrFallback(appLanguageTag, Locale.SIMPLIFIED_CHINESE)
                if (appLocale.language == Locale.CHINESE.language) {
                    appLocale
                } else {
                    Locale.SIMPLIFIED_CHINESE
                }
            }

            cyrillicRegex.containsMatchIn(text) -> Locale.forLanguageTag("ru")
            arabicRegex.containsMatchIn(text) -> Locale.forLanguageTag("ar")
            thaiRegex.containsMatchIn(text) -> Locale.forLanguageTag("th")
            devanagariRegex.containsMatchIn(text) -> Locale.forLanguageTag("hi")
            greekRegex.containsMatchIn(text) -> Locale.forLanguageTag("el")
            hebrewRegex.containsMatchIn(text) -> Locale.forLanguageTag("he")
            else -> Locale.ENGLISH
        }
    }

    /**
     * 当前语言不可用时依次尝试界面语言、系统语言和英文，避免固定回退中文。
     */
    fun fallbackLocales(
        preferred: Locale, appLanguageTag: String, systemLanguageTag: String
    ): List<Locale> {
        val preferredLanguageOnly = if (preferred.country.isNotBlank()) {
            Locale.forLanguageTag(preferred.language)
        } else {
            null
        }
        val candidates = listOfNotNull(
            preferred,
            preferredLanguageOnly,
            localeOrFallback(appLanguageTag, Locale.ENGLISH),
            localeOrFallback(systemLanguageTag, Locale.ENGLISH),
            Locale.ENGLISH
        )
        return candidates.distinctBy { "${it.language}-${it.country}" }
    }

    fun displayName(locale: Locale, uiLocale: Locale): String {
        return locale.getDisplayName(uiLocale).ifBlank { locale.toLanguageTag() }
    }

    private fun localeOrFallback(tag: String, fallback: Locale): Locale {
        if (tag.isBlank()) return fallback
        val locale = runCatching { Locale.forLanguageTag(tag) }.getOrNull()
        return if (locale == null || locale.language.isBlank()) fallback else locale
    }
}
