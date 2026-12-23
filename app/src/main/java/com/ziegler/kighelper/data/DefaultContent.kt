package com.ziegler.kighelper.data

import android.content.Context
import com.ziegler.kighelper.R
import com.ziegler.kighelper.data.voice.DEFAULT_PROFILE_ID
import com.ziegler.kighelper.data.voice.VoiceEngineType
import com.ziegler.kighelper.data.voice.VoiceProfile

/**
 * 新安装用户的默认内容。
 *
 * 这些数据只在本地存储为空时生成一次并落盘，之后即视为用户内容，
 * 不随界面语言变化而迁移或重写。
 */
object DefaultContent {

    fun groups(context: Context): List<PhraseGroup> {
        val resources = context.resources
        return listOf(
            PhraseGroup(
                id = PhraseGroup.DEFAULT_ID,
                name = resources.getString(R.string.default_group_name),
                order = 0
            ), PhraseGroup(
                id = PhraseGroup.COMMON_ID,
                name = resources.getString(R.string.default_group_common),
                order = 1
            )
        )
    }

    fun phrases(context: Context): List<Phrase> {
        val resources = context.resources
        return listOf(
            Phrase(
                label = resources.getString(R.string.default_phrase_hello_label),
                speech = resources.getString(R.string.default_phrase_hello_speech)
            ), Phrase(
                label = resources.getString(R.string.default_phrase_thanks_label),
                speech = resources.getString(R.string.default_phrase_thanks_speech)
            ), Phrase(
                label = resources.getString(R.string.default_phrase_character_label),
                speech = resources.getString(R.string.default_phrase_character_speech)
            ), Phrase(
                label = resources.getString(R.string.default_phrase_cannot_speak_label),
                speech = resources.getString(R.string.default_phrase_cannot_speak_speech)
            ), Phrase(
                label = resources.getString(R.string.default_phrase_water_label),
                speech = resources.getString(R.string.default_phrase_water_speech),
                groupId = PhraseGroup.COMMON_ID
            ), Phrase(
                label = resources.getString(R.string.default_phrase_rest_label),
                speech = resources.getString(R.string.default_phrase_rest_speech),
                groupId = PhraseGroup.COMMON_ID
            ), Phrase(
                label = resources.getString(R.string.default_phrase_stamp_label),
                speech = resources.getString(R.string.default_phrase_stamp_speech),
                groupId = PhraseGroup.COMMON_ID
            ), Phrase(
                label = resources.getString(R.string.default_phrase_expand_label),
                speech = resources.getString(R.string.default_phrase_expand_speech),
                groupId = PhraseGroup.COMMON_ID
            )
        )
    }

    fun voiceProfiles(context: Context): List<VoiceProfile> {
        val resources = context.resources
        return listOf(
            VoiceProfile(
                id = DEFAULT_PROFILE_ID,
                name = resources.getString(R.string.voice_default_profile_name),
                engine = VoiceEngineType.SYSTEM_TTS,
                age = 0.45f,
                speechRate = 1.0f,
                pitch = 1.0f,
                warmth = 0.55f,
                expressiveness = 0.45f
            ), VoiceProfile(
                id = "builtin_clear",
                name = resources.getString(R.string.voice_clear_profile_name),
                engine = VoiceEngineType.SYSTEM_TTS,
                age = 0.5f,
                speechRate = 0.96f,
                pitch = 1.0f,
                warmth = 0.45f,
                expressiveness = 0.35f
            ), VoiceProfile(
                id = "builtin_lively",
                name = resources.getString(R.string.voice_lively_profile_name),
                engine = VoiceEngineType.SYSTEM_TTS,
                age = 0.32f,
                speechRate = 1.08f,
                pitch = 1.04f,
                warmth = 0.62f,
                expressiveness = 0.75f
            )
        )
    }
}
