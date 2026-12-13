package com.ziegler.kighelper.utils

import com.ziegler.kighelper.data.TtsLanguageOption
import java.util.Locale

/** 系统 TTS 使用语言的推导与回退顺序。 */
object TtsLanguageResolver {
    private val kanaRegex = Regex("[\\u3040-\\u30ff]")
    private val hanRegex = Regex("[\\u3400-\\u9fff]")

    /**
     * 自动模式按文本脚本推断；无法判断时使用英文。
     * 跟随界面模式直接使用当前应用语言。
     */
    fun preferredLocale(
        option: TtsLanguageOption, appLanguageTag: String, systemLanguageTag: String, text: String
    ): Locale {
        option.languageTag?.let { return Locale.forLanguageTag(it) }
        if (option == TtsLanguageOption.FOLLOW_APP) {
            return localeOrFallback(appLanguageTag, Locale.ENGLISH)
        }

        return when {
            kanaRegex.containsMatchIn(text) -> Locale.JAPANESE
            hanRegex.containsMatchIn(text) -> {
                val appLocale = localeOrFallback(appLanguageTag, Locale.SIMPLIFIED_CHINESE)
                if (appLocale.language == Locale.CHINESE.language) {
                    appLocale
                } else {
                    Locale.SIMPLIFIED_CHINESE
                }
            }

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
