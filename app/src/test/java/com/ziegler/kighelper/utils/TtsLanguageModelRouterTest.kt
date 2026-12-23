package com.ziegler.kighelper.utils

import com.ziegler.kighelper.data.LanguageVoiceBinding
import com.ziegler.kighelper.data.TtsLanguageOption
import com.ziegler.kighelper.data.VoiceEngineType
import com.ziegler.kighelper.data.VoiceProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TtsLanguageModelRouterTest {

    private fun status(
        id: String,
        languages: List<String>,
        codeSwitching: Boolean = false,
        ready: Boolean = true,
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
                supportedLanguages = languages,
                supportsCodeSwitching = codeSwitching
            ),
            directory = File("/tmp/nonexistent_$id"),
            missingFiles = if (ready) emptyList() else listOf("model.onnx")
        )
    }

    @Test
    fun usesPrimaryModelWhenLanguageMatches() {
        val zhModel = status("zh_vits", listOf("zh-CN"))
        val profile = VoiceProfile(
            name = "Test",
            engine = VoiceEngineType.OFFLINE_NEURAL,
            modelId = "zh_vits",
            speakerId = 2
        )

        val decision = TtsLanguageModelRouter.resolve(
            text = "你好，可以合影吗？",
            profile = profile,
            ttsLanguageOption = TtsLanguageOption.AUTO,
            appLanguageTag = "zh-CN",
            installedModels = listOf(zhModel),
            normalizeModelId = { it ?: "zh_vits" },
            isModelUsable = { true })

        assertTrue(decision is TtsLanguageModelRouter.RouteDecision.UseOfflineModel)
        val offline = decision as TtsLanguageModelRouter.RouteDecision.UseOfflineModel
        assertEquals("zh_vits", offline.model.pack.id)
        assertEquals(2, offline.speakerId)
        assertFalse(offline.isAutoSwitched)
    }

    @Test
    fun fallsBackToSystemTtsWhenNoOfflineModelCoversJapanese() {
        val zhModel = status("zh_vits", listOf("zh-CN"))
        val profile = VoiceProfile(
            name = "Test", engine = VoiceEngineType.OFFLINE_NEURAL, modelId = "zh_vits"
        )

        val decision = TtsLanguageModelRouter.resolve(
            text = "こんにちは、ありがとう！",
            profile = profile,
            ttsLanguageOption = TtsLanguageOption.AUTO,
            appLanguageTag = "zh-CN",
            installedModels = listOf(zhModel),
            normalizeModelId = { it ?: "zh_vits" },
            isModelUsable = { true })

        assertTrue(decision is TtsLanguageModelRouter.RouteDecision.FallbackToSystemTts)
        val fallback = decision as TtsLanguageModelRouter.RouteDecision.FallbackToSystemTts
        assertEquals("ja", fallback.targetLanguage)
        assertEquals(TtsLanguageModelRouter.FallbackReason.NO_MODEL_FOR_LANGUAGE, fallback.reason)
    }

    @Test
    fun autoSwitchesToInstalledJapaneseModelWhenPrimaryIsChinese() {
        val zhModel = status("zh_vits", listOf("zh-CN"))
        val jaModel = status("kokoro_ja", listOf("ja"), format = OfflineVoiceModelFormat.KOKORO)
        val profile = VoiceProfile(
            name = "Test", engine = VoiceEngineType.OFFLINE_NEURAL, modelId = "zh_vits"
        )

        val decision = TtsLanguageModelRouter.resolve(
            text = "ありがとうございます！",
            profile = profile,
            ttsLanguageOption = TtsLanguageOption.AUTO,
            appLanguageTag = "zh-CN",
            installedModels = listOf(zhModel, jaModel),
            normalizeModelId = { it ?: "zh_vits" },
            isModelUsable = { true })

        assertTrue(decision is TtsLanguageModelRouter.RouteDecision.UseOfflineModel)
        val offline = decision as TtsLanguageModelRouter.RouteDecision.UseOfflineModel
        assertEquals("kokoro_ja", offline.model.pack.id)
        assertEquals("ja", offline.targetLanguage)
        assertTrue(offline.isAutoSwitched)
    }

    @Test
    fun respectsExplicitPerLanguageOverrideAndSpeakerId() {
        val zhModel = status("zh_vits", listOf("zh-CN"))
        val enModelA = status("en_a", listOf("en"))
        val enModelB = status("en_b", listOf("en"))
        val profile = VoiceProfile(
            name = "Test",
            engine = VoiceEngineType.OFFLINE_NEURAL,
            modelId = "zh_vits",
            languageModelOverrides = mapOf("en" to LanguageVoiceBinding("en_b", speakerId = 4))
        )

        val decision = TtsLanguageModelRouter.resolve(
            text = "Nice to meet you!",
            profile = profile,
            ttsLanguageOption = TtsLanguageOption.AUTO,
            appLanguageTag = "zh-CN",
            installedModels = listOf(zhModel, enModelA, enModelB),
            normalizeModelId = { it ?: "zh_vits" },
            isModelUsable = { true })

        val offline = decision as TtsLanguageModelRouter.RouteDecision.UseOfflineModel
        assertEquals("en_b", offline.model.pack.id)
        assertEquals(4, offline.speakerId)
        assertTrue(offline.isAutoSwitched)
    }

    @Test
    fun convertsTraditionalChineseWhenRoutingToSimplifiedOnlyModel() {
        val zhCnModel = status("zh_vits", listOf("zh-CN"))
        val profile = VoiceProfile(
            name = "Test", engine = VoiceEngineType.OFFLINE_NEURAL, modelId = "zh_vits"
        )

        val decision = TtsLanguageModelRouter.resolve(
            text = "請問可以一起拍照嗎？謝謝！",
            profile = profile,
            ttsLanguageOption = TtsLanguageOption.AUTO,
            appLanguageTag = "zh-TW",
            installedModels = listOf(zhCnModel),
            normalizeModelId = { it ?: "zh_vits" },
            isModelUsable = { true })

        val offline = decision as TtsLanguageModelRouter.RouteDecision.UseOfflineModel
        assertEquals("请问可以一起拍照吗？谢谢！", offline.synthesizedText)
    }

    @Test
    fun keepsLegacyUnknownLanguagePrimaryModelWorking() {
        val unknownCustom = status("custom_legacy", emptyList())
        val profile = VoiceProfile(
            name = "Test", engine = VoiceEngineType.OFFLINE_NEURAL, modelId = "custom_legacy"
        )

        val decision = TtsLanguageModelRouter.resolve(
            text = "Hello world",
            profile = profile,
            ttsLanguageOption = TtsLanguageOption.AUTO,
            appLanguageTag = "en",
            installedModels = listOf(unknownCustom),
            normalizeModelId = { it ?: "custom_legacy" },
            isModelUsable = { true })

        val offline = decision as TtsLanguageModelRouter.RouteDecision.UseOfflineModel
        assertEquals("custom_legacy", offline.model.pack.id)
    }

    @Test
    fun disablesAutoSwitchingAndOverridesWhenAutoRoutingIsOff() {
        val zhModel = status("zh_vits", listOf("zh-CN"))
        val enModel = status("en_piper", listOf("en-US"))
        val profile = VoiceProfile(
            name = "Test",
            engine = VoiceEngineType.OFFLINE_NEURAL,
            modelId = "zh_vits",
            languageModelOverrides = mapOf("en" to LanguageVoiceBinding("en_piper", speakerId = 1)),
            autoLanguageRoutingEnabled = false
        )

        val zhDecision = TtsLanguageModelRouter.resolve(
            text = "你好！",
            profile = profile,
            ttsLanguageOption = TtsLanguageOption.AUTO,
            appLanguageTag = "zh-CN",
            installedModels = listOf(zhModel, enModel),
            normalizeModelId = { it ?: "zh_vits" },
            isModelUsable = { true })
        assertTrue(zhDecision is TtsLanguageModelRouter.RouteDecision.UseOfflineModel)
        assertEquals(
            "zh_vits",
            (zhDecision as TtsLanguageModelRouter.RouteDecision.UseOfflineModel).model.pack.id
        )

        val enDecision = TtsLanguageModelRouter.resolve(
            text = "Hello there!",
            profile = profile,
            ttsLanguageOption = TtsLanguageOption.AUTO,
            appLanguageTag = "zh-CN",
            installedModels = listOf(zhModel, enModel),
            normalizeModelId = { it ?: "zh_vits" },
            isModelUsable = { true })
        assertTrue(enDecision is TtsLanguageModelRouter.RouteDecision.FallbackToSystemTts)
        val fallback = enDecision as TtsLanguageModelRouter.RouteDecision.FallbackToSystemTts
        assertEquals("en", fallback.targetLanguage)
        assertEquals(TtsLanguageModelRouter.FallbackReason.NO_MODEL_FOR_LANGUAGE, fallback.reason)
    }

    @Test
    fun defaultsAutoRoutingToEnabledForLegacyNullField() {
        val zhModel = status("zh_vits", listOf("zh-CN"))
        val enModel = status("en_piper", listOf("en-US"))
        val legacyProfile = VoiceProfile(
            name = "Legacy",
            engine = VoiceEngineType.OFFLINE_NEURAL,
            modelId = "zh_vits",
            autoLanguageRoutingEnabled = null
        )

        assertTrue(legacyProfile.isAutoLanguageRoutingEnabled)
        val decision = TtsLanguageModelRouter.resolve(
            text = "Good morning!",
            profile = legacyProfile,
            ttsLanguageOption = TtsLanguageOption.AUTO,
            appLanguageTag = "zh-CN",
            installedModels = listOf(zhModel, enModel),
            normalizeModelId = { it ?: "zh_vits" },
            isModelUsable = { true })
        assertTrue(decision is TtsLanguageModelRouter.RouteDecision.UseOfflineModel)
        assertEquals(
            "en_piper",
            (decision as TtsLanguageModelRouter.RouteDecision.UseOfflineModel).model.pack.id
        )
    }

    @Test
    fun fallsBackToSystemTtsForUnsupportedNonCjkLanguageAndRoutesWhenInstalled() {
        val zhModel = status("zh_vits", listOf("zh-CN"))
        val koModel = status("ko_piper", listOf("ko-KR"))
        val profile = VoiceProfile(
            name = "Test", engine = VoiceEngineType.OFFLINE_NEURAL, modelId = "zh_vits"
        )

        val fallbackDecision = TtsLanguageModelRouter.resolve(
            text = "안녕하세요!",
            profile = profile,
            ttsLanguageOption = TtsLanguageOption.AUTO,
            appLanguageTag = "zh-CN",
            installedModels = listOf(zhModel),
            normalizeModelId = { it ?: "zh_vits" },
            isModelUsable = { true })
        assertTrue(fallbackDecision is TtsLanguageModelRouter.RouteDecision.FallbackToSystemTts)
        val fallback = fallbackDecision as TtsLanguageModelRouter.RouteDecision.FallbackToSystemTts
        assertEquals("ko", fallback.targetLanguage)
        assertEquals(TtsLanguageModelRouter.FallbackReason.NO_MODEL_FOR_LANGUAGE, fallback.reason)

        val routedDecision = TtsLanguageModelRouter.resolve(
            text = "안녕하세요!",
            profile = profile,
            ttsLanguageOption = TtsLanguageOption.AUTO,
            appLanguageTag = "zh-CN",
            installedModels = listOf(zhModel, koModel),
            normalizeModelId = { it ?: "zh_vits" },
            isModelUsable = { true })
        assertTrue(routedDecision is TtsLanguageModelRouter.RouteDecision.UseOfflineModel)
        val offline = routedDecision as TtsLanguageModelRouter.RouteDecision.UseOfflineModel
        assertEquals("ko_piper", offline.model.pack.id)
        assertEquals("ko", offline.targetLanguage)
        assertTrue(offline.isAutoSwitched)
    }
}
