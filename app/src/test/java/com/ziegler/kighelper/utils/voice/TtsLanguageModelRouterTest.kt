package com.ziegler.kighelper.utils.voice

import com.ziegler.kighelper.data.voice.LanguageVoiceBinding
import com.ziegler.kighelper.data.voice.TtsLanguageOption
import com.ziegler.kighelper.data.voice.VoiceEngineType
import com.ziegler.kighelper.data.voice.VoiceProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TtsLanguageModelRouterTest {

    private fun status(
        id: String,
        languages: List<String>,
        format: OfflineVoiceModelFormat = OfflineVoiceModelFormat.VITS
    ): OfflineVoiceModelStatus {
        return OfflineVoiceModelStatus(
            pack = OfflineVoiceModelPack(
                id = id,
                name = id,
                directoryName = id,
                description = "",
                requiredFiles = listOf("model.onnx"),
                format = format,
                speakerCount = 10,
                languageTag = languages.firstOrNull(),
                supportedLanguages = languages
            ), directory = File("/tmp/nonexistent_$id"), missingFiles = emptyList()
        )
    }

    private fun route(
        text: String,
        profile: VoiceProfile,
        installed: List<OfflineVoiceModelStatus>,
        appLang: String = "zh-CN"
    ): TtsLanguageModelRouter.RouteDecision {
        val defaultId = installed.first().pack.id
        return TtsLanguageModelRouter.resolve(
            text = text,
            profile = profile,
            ttsLanguageOption = TtsLanguageOption.AUTO,
            appLanguageTag = appLang,
            installedModels = installed,
            normalizeModelId = { it ?: defaultId },
            isModelUsable = { true })
    }

    @Test
    fun usesPrimaryModelAndConvertsTraditionalChineseWhenNeeded() {
        val zhModel = status("zh_vits", listOf("zh-CN"))
        val profile = VoiceProfile(
            name = "Test",
            engine = VoiceEngineType.OFFLINE_NEURAL,
            modelId = "zh_vits",
            speakerId = 2
        )

        val simp = route(
            "你好，可以合影吗？", profile, listOf(zhModel)
        ) as TtsLanguageModelRouter.RouteDecision.UseOfflineModel
        assertEquals("zh_vits", simp.model.pack.id)
        assertEquals(2, simp.speakerId)
        assertFalse(simp.isAutoSwitched)

        val trad = route(
            "請問可以一起拍照嗎？謝謝！", profile, listOf(zhModel), appLang = "zh-TW"
        ) as TtsLanguageModelRouter.RouteDecision.UseOfflineModel
        assertEquals("请问可以一起拍照吗？谢谢！", trad.synthesizedText)
    }

    @Test
    fun autoSwitchesAndRespectsPerLanguageOverride() {
        val zhModel = status("zh_vits", listOf("zh-CN"))
        val jaModel = status("kokoro_ja", listOf("ja"), format = OfflineVoiceModelFormat.KOKORO)
        val enModelA = status("en_a", listOf("en"))
        val enModelB = status("en_b", listOf("en"))
        val profile = VoiceProfile(
            name = "Test",
            engine = VoiceEngineType.OFFLINE_NEURAL,
            modelId = "zh_vits",
            languageModelOverrides = mapOf("en" to LanguageVoiceBinding("en_b", speakerId = 4))
        )

        val jaDecision = route(
            "ありがとうございます！", profile, listOf(zhModel, jaModel)
        ) as TtsLanguageModelRouter.RouteDecision.UseOfflineModel
        assertEquals("kokoro_ja", jaDecision.model.pack.id)
        assertEquals("ja", jaDecision.targetLanguage)
        assertTrue(jaDecision.isAutoSwitched)

        val enDecision = route(
            "Nice to meet you!", profile, listOf(zhModel, enModelA, enModelB)
        ) as TtsLanguageModelRouter.RouteDecision.UseOfflineModel
        assertEquals("en_b", enDecision.model.pack.id)
        assertEquals(4, enDecision.speakerId)
        assertTrue(enDecision.isAutoSwitched)
    }

    @Test
    fun disablesAutoSwitchingWhenOffAndDefaultsLegacyNullToOn() {
        val zhModel = status("zh_vits", listOf("zh-CN"))
        val enModel = status("en_piper", listOf("en-US"))

        val offProfile = VoiceProfile(
            name = "Off",
            engine = VoiceEngineType.OFFLINE_NEURAL,
            modelId = "zh_vits",
            languageModelOverrides = mapOf("en" to LanguageVoiceBinding("en_piper", speakerId = 1)),
            autoLanguageRoutingEnabled = false
        )
        val zhOk = route(
            "你好！", offProfile, listOf(zhModel, enModel)
        ) as TtsLanguageModelRouter.RouteDecision.UseOfflineModel
        assertEquals("zh_vits", zhOk.model.pack.id)

        val enFallback = route(
            "Hello there!", offProfile, listOf(zhModel, enModel)
        ) as TtsLanguageModelRouter.RouteDecision.FallbackToSystemTts
        assertEquals("en", enFallback.targetLanguage)
        assertEquals(TtsLanguageModelRouter.FallbackReason.NO_MODEL_FOR_LANGUAGE, enFallback.reason)

        val legacyNullProfile = VoiceProfile(
            name = "Legacy",
            engine = VoiceEngineType.OFFLINE_NEURAL,
            modelId = "zh_vits",
            autoLanguageRoutingEnabled = null
        )
        assertTrue(legacyNullProfile.isAutoLanguageRoutingEnabled)
        val legacyRouted = route(
            "Good morning!", legacyNullProfile, listOf(zhModel, enModel)
        ) as TtsLanguageModelRouter.RouteDecision.UseOfflineModel
        assertEquals("en_piper", legacyRouted.model.pack.id)
    }

    @Test
    fun fallsBackToSystemTtsWhenNoInstalledModelSupportsLanguage() {
        val zhModel = status("zh_vits", listOf("zh-CN"))
        val koModel = status("ko_piper", listOf("ko-KR"))
        val profile = VoiceProfile(
            name = "Test", engine = VoiceEngineType.OFFLINE_NEURAL, modelId = "zh_vits"
        )

        val jaFallback = route(
            "こんにちは、ありがとう！", profile, listOf(zhModel)
        ) as TtsLanguageModelRouter.RouteDecision.FallbackToSystemTts
        assertEquals("ja", jaFallback.targetLanguage)
        assertEquals(TtsLanguageModelRouter.FallbackReason.NO_MODEL_FOR_LANGUAGE, jaFallback.reason)

        val koFallback = route(
            "안녕하세요!", profile, listOf(zhModel)
        ) as TtsLanguageModelRouter.RouteDecision.FallbackToSystemTts
        assertEquals("ko", koFallback.targetLanguage)

        val koRouted = route(
            "안녕하세요!", profile, listOf(zhModel, koModel)
        ) as TtsLanguageModelRouter.RouteDecision.UseOfflineModel
        assertEquals("ko_piper", koRouted.model.pack.id)
        assertTrue(koRouted.isAutoSwitched)
    }

    @Test
    fun keepsLegacyUnknownLanguagePrimaryModelWorking() {
        val unknownCustom = status("custom_legacy", emptyList())
        val profile = VoiceProfile(
            name = "Test", engine = VoiceEngineType.OFFLINE_NEURAL, modelId = "custom_legacy"
        )

        val decision = route(
            "Hello world", profile, listOf(unknownCustom), appLang = "en"
        ) as TtsLanguageModelRouter.RouteDecision.UseOfflineModel
        assertEquals("custom_legacy", decision.model.pack.id)
    }
}
