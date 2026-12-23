package com.ziegler.kighelper.utils.voice

import org.junit.Assert.assertEquals
import org.junit.Test

class TtsTextNormalizerTest {

    @Test
    fun chineseUsesFullWidthPunctuation() {
        assertEquals(
            "你好。",
            TtsTextNormalizer.normalize("你好!", expressiveness = 0.2f, languageTag = "zh-CN")
        )
        assertEquals(
            "你好……",
            TtsTextNormalizer.normalize("你好...", expressiveness = 0.8f, languageTag = "zh-CN")
        )
    }

    @Test
    fun englishKeepsEnglishPunctuation() {
        assertEquals(
            "Hello.",
            TtsTextNormalizer.normalize("Hello!", expressiveness = 0.2f, languageTag = "en")
        )
        assertEquals(
            "Hello!",
            TtsTextNormalizer.normalize("Hello", expressiveness = 0.8f, languageTag = "en")
        )
        assertEquals(
            "Hello...",
            TtsTextNormalizer.normalize("Hello...", expressiveness = 0.5f, languageTag = "en")
        )
    }

    @Test
    fun existingTerminalPunctuationIsNotDuplicated() {
        assertEquals(
            "Hello?",
            TtsTextNormalizer.normalize("Hello?", expressiveness = 0.9f, languageTag = "en")
        )
        assertEquals(
            "你好？",
            TtsTextNormalizer.normalize("你好？", expressiveness = 0.9f, languageTag = "zh-TW")
        )
    }
}
