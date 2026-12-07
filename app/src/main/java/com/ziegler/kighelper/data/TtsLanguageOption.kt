package com.ziegler.kighelper.data

import androidx.annotation.StringRes
import com.ziegler.kighelper.R

/**
 * TTS 朗读语言偏好。
 *
 * 该设置只影响系统 TTS；端侧模型和网络 TTS 使用模型自身的语言能力。
 */
enum class TtsLanguageOption(
    @field:StringRes val labelRes: Int, val languageTag: String?
) {
    AUTO(R.string.tts_language_auto, null), FOLLOW_APP(
        R.string.tts_language_follow_app,
        null
    ),
    ZH_CN(R.string.tts_language_zh_cn, "zh-CN"), ZH_TW(
        R.string.tts_language_zh_tw,
        "zh-TW"
    ),
    JA(R.string.tts_language_ja, "ja"), EN(R.string.tts_language_en, "en");

    companion object {
        fun fromStored(value: String?): TtsLanguageOption {
            return entries.firstOrNull { it.name == value } ?: AUTO
        }
    }
}
