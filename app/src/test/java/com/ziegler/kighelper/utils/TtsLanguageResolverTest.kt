package com.ziegler.kighelper.utils

import com.ziegler.kighelper.data.TtsLanguageOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class TtsLanguageResolverTest {

    @Test
    fun autoDetectsJapaneseFromKana() {
        val locale = TtsLanguageResolver.preferredLocale(
            option = TtsLanguageOption.AUTO,
            appLanguageTag = "en",
            systemLanguageTag = "en",
            text = "こんにちは"
        )
        assertEquals("ja", locale.language)
    }

    @Test
    fun autoUsesChineseForHanText() {
        val locale = TtsLanguageResolver.preferredLocale(
            option = TtsLanguageOption.AUTO,
            appLanguageTag = "en",
            systemLanguageTag = "en",
            text = "你好"
        )
        assertEquals("zh", locale.language)
    }

    @Test
    fun autoFallsBackToEnglishForLatinText() {
        val locale = TtsLanguageResolver.preferredLocale(
            option = TtsLanguageOption.AUTO,
            appLanguageTag = "ja",
            systemLanguageTag = "ja",
            text = "hello"
        )
        assertEquals(Locale.ENGLISH, locale)
    }

    @Test
    fun followAppKeepsRegionalVariant() {
        val locale = TtsLanguageResolver.preferredLocale(
            option = TtsLanguageOption.FOLLOW_APP,
            appLanguageTag = "zh-TW",
            systemLanguageTag = "en",
            text = "hello"
        )
        assertEquals("zh-TW", locale.toLanguageTag())
    }

    @Test
    fun fallbackOrderEndsWithEnglish() {
        val fallbacks = TtsLanguageResolver.fallbackLocales(
            preferred = Locale.JAPANESE, appLanguageTag = "zh-CN", systemLanguageTag = "zh-TW"
        )
        assertEquals("ja", fallbacks.first().language)
        assertEquals("zh", fallbacks[1].language)
        assertEquals("zh", fallbacks[2].language)
        assertEquals(Locale.ENGLISH, fallbacks.last())
        assertTrue(fallbacks.size >= 4)
    }
}
