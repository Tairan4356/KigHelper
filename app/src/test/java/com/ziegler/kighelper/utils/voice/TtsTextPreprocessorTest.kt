package com.ziegler.kighelper.utils.voice

import com.ziegler.kighelper.data.voice.TtsLanguageOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TtsTextPreprocessorTest {

    @Test
    fun stripsEmojiAndDecorativeSymbolsButPreservesText() {
        val cleaned = TtsTextPreprocessor.stripNonSpeechSymbols("你好✨😊！可以合照吗★☆♪")
        assertEquals("你好！可以合照吗", cleaned)
    }

    @Test
    fun stripsKaomojiWhileKeepingNormalParentheticalText() {
        val cleaned = TtsTextPreprocessor.stripNonSpeechSymbols("谢谢你 (*^▽^*) (拍照请站这边)")
        assertEquals("谢谢你 (拍照请站这边)", cleaned)

        val tableFlip = TtsTextPreprocessor.stripNonSpeechSymbols("太可爱了 (╯°□°）╯︵ ┻━┻")
        assertEquals("太可爱了", tableFlip)
    }

    @Test
    fun emojiOnlyReturnsBlank() {
        assertEquals("", TtsTextPreprocessor.stripNonSpeechSymbols("✨😊🎉❤️❤️"))
    }

    @Test
    fun analyzesJapaneseChineseEnglishAndCodeSwitching() {
        val ja = TtsTextPreprocessor.analyze("こんにちは、写真を撮ってもいいですか？", "zh-CN")
        assertEquals("ja", ja.primaryLanguage)
        assertFalse(ja.isMixedZhEn)

        val zh = TtsTextPreprocessor.analyze("你好，可以一起拍照吗？", "en")
        assertEquals("zh-CN", zh.primaryLanguage)
        assertFalse(zh.isMixedZhEn)
        assertFalse(zh.hasTraditionalChinese)

        val zhTw = TtsTextPreprocessor.analyze("請問可以一起拍照嗎？謝謝！", "zh-CN")
        assertEquals("zh-TW", zhTw.primaryLanguage)
        assertTrue(zhTw.hasTraditionalChinese)

        val en = TtsTextPreprocessor.analyze("Thank you so much!", "zh-CN")
        assertEquals("en", en.primaryLanguage)
        assertFalse(en.isMixedZhEn)

        val mixed = TtsTextPreprocessor.analyze("可以加一下微信或者 Instagram 吗？", "zh-CN")
        assertEquals("zh-CN", mixed.primaryLanguage)
        assertTrue(mixed.isMixedZhEn)
        assertTrue("zh-CN" in mixed.detectedLanguages && "en" in mixed.detectedLanguages)
    }

    @Test
    fun convertsTraditionalChineseToSimplifiedWithoutTouchingJapaneseOrEnglish() {
        assertEquals(
            "请问可以一起拍照吗？谢谢欢迎！",
            TtsTextPreprocessor.toSimplifiedChinese("請問可以一起拍照嗎？謝謝歡迎！")
        )
        assertEquals(
            "這是目前自訂音色的試聽效果。".let { TtsTextPreprocessor.toSimplifiedChinese(it) },
            "这是目前自订音色的试听效果。"
        )
        assertEquals("Hello world 123", TtsTextPreprocessor.toSimplifiedChinese("Hello world 123"))
    }

    @Test
    fun resolvesTargetLanguageRespectingExplicitOptionAndCrossScriptFollowApp() {
        val jaAnalysis = TtsTextPreprocessor.analyze("ありがとう！", "zh-CN")
        assertEquals(
            "ja",
            TtsTextPreprocessor.resolveTargetLanguage(jaAnalysis, TtsLanguageOption.AUTO, "zh-CN")
        )
        assertEquals(
            "ja", TtsTextPreprocessor.resolveTargetLanguage(
                jaAnalysis, TtsLanguageOption.FOLLOW_APP, "zh-CN"
            )
        )
        assertEquals(
            "en",
            TtsTextPreprocessor.resolveTargetLanguage(jaAnalysis, TtsLanguageOption.EN, "zh-CN")
        )

        val hanAnalysis = TtsTextPreprocessor.analyze("你好", "zh-TW")
        assertEquals(
            "zh-TW", TtsTextPreprocessor.resolveTargetLanguage(
                hanAnalysis, TtsLanguageOption.FOLLOW_APP, "zh-TW"
            )
        )
    }

    @Test
    fun detectsNonZhEnJaScriptsForFallbackAndRouting() {
        assertEquals("ko", TtsTextPreprocessor.analyze("안녕하세요", "zh-CN").primaryLanguage)
        assertEquals("ru", TtsTextPreprocessor.analyze("Привет мир", "zh-CN").primaryLanguage)
        assertEquals("th", TtsTextPreprocessor.analyze("สวัสดี", "zh-CN").primaryLanguage)
        assertEquals("ar", TtsTextPreprocessor.analyze("مرحبا", "zh-CN").primaryLanguage)
    }
}
