package com.ziegler.kighelper.data.voice

import androidx.annotation.StringRes
import com.ziegler.kighelper.R
import java.util.UUID

/**
 * 全局声线预设。
 *
 * 当前先基于 Android 原生 TextToSpeech 做自然范围内的参数映射；后续接入神经网络
 * TTS 时可以复用这套业务模型，不需要重做 UI 和持久化。
 */
data class VoiceProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val engine: VoiceEngineType? = VoiceEngineType.SYSTEM_TTS,
    val modelId: String? = null,
    val speakerId: Int = 0,
    val age: Float = 0.5f,
    val speechRate: Float = 1.0f,
    val pitch: Float = 1.0f,
    val warmth: Float = 0.5f,
    val expressiveness: Float = 0.5f,
    val kigvpkNoiseScale: Float? = null,
    val kigvpkNoiseW: Float? = null,
    val kigvpkLengthScale: Float? = null,
    val kigvpkSentenceSilenceSec: Float? = null,
    val languageModelOverrides: Map<String, LanguageVoiceBinding>? = null,
    val autoLanguageRoutingEnabled: Boolean? = true
) {
    fun toTtsParams(): VoiceTtsParams {
        val agePitchOffset = (0.5f - age) * 0.14f
        val warmthPitchOffset = (warmth - 0.5f) * -0.04f
        val expressivenessRateOffset = (expressiveness - 0.5f) * 0.05f

        return VoiceTtsParams(
            speechRate = (speechRate + expressivenessRateOffset).coerceIn(MIN_RATE, MAX_RATE),
            pitch = (pitch + agePitchOffset + warmthPitchOffset).coerceIn(MIN_PITCH, MAX_PITCH)
        )
    }

    val engineOrDefault: VoiceEngineType
        get() = engine ?: VoiceEngineType.SYSTEM_TTS

    val languageOverridesOrEmpty: Map<String, LanguageVoiceBinding>
        get() = languageModelOverrides.orEmpty()

    val isAutoLanguageRoutingEnabled: Boolean
        get() = autoLanguageRoutingEnabled ?: true

    companion object {
        private const val MIN_RATE = 0.75f
        private const val MAX_RATE = 1.25f
        private const val MIN_PITCH = 0.82f
        private const val MAX_PITCH = 1.18f

        fun defaultProfile(name: String = "Natural default") = VoiceProfile(
            id = DEFAULT_PROFILE_ID,
            name = name,
            engine = VoiceEngineType.SYSTEM_TTS,
            age = 0.45f,
            speechRate = 1.0f,
            pitch = 1.0f,
            warmth = 0.55f,
            expressiveness = 0.45f
        )

        /**
         * 模型预览专用的纯默认参数配置，不受用户自定义滑块影响（语速 1.0、音高 1.0、中性后处理）。
         */
        fun neutralModelPreviewProfile(modelId: String, speakerId: Int = 0) = VoiceProfile(
            id = "model_preview_$modelId",
            name = "Model Preview",
            engine = VoiceEngineType.OFFLINE_NEURAL,
            modelId = modelId,
            speakerId = speakerId,
            age = 0.5f,
            speechRate = 1.0f,
            pitch = 1.0f,
            warmth = 0.5f,
            expressiveness = 0.5f
        )
    }
}

enum class VoiceEngineType(@field:StringRes val labelRes: Int) {
    DISABLED(R.string.voice_engine_disabled), SYSTEM_TTS(R.string.voice_engine_system_tts), OFFLINE_NEURAL(
        R.string.voice_engine_offline
    ),
    CLOUD_API(R.string.voice_engine_cloud)
}

data class VoiceTtsParams(
    val speechRate: Float, val pitch: Float
)

/**
 * 按语言绑定的首选端侧模型（用于多语言自动路由覆盖）。
 * key 为规范化语言代码（如 `"zh"` / `"en"` / `"ja"`）。
 */
data class LanguageVoiceBinding(
    val modelId: String, val speakerId: Int = 0
)

const val DEFAULT_PROFILE_ID = "default_voice_profile"
const val DEFAULT_OFFLINE_MODEL_ID = "sherpa_onnx_vits_zh_ll"
const val LEGACY_DEFAULT_OFFLINE_MODEL_ID = "vits_aishell3_int8"
