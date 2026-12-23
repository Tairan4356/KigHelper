package com.ziegler.kighelper.data.voice

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.ziegler.kighelper.data.DefaultContent
import com.ziegler.kighelper.data.OnboardingState
import com.ziegler.kighelper.i18n.AppLocaleStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.lang.reflect.Type

interface VoiceProfileRepository {
    suspend fun getProfiles(): List<VoiceProfile>
    suspend fun saveProfiles(profiles: List<VoiceProfile>)

    /** 首次引导完成后按当前应用语言补齐默认声线；已有数据不覆盖。 */
    suspend fun ensureDefaults()
    suspend fun getActiveProfileId(): String
    suspend fun setActiveProfileId(id: String)
    suspend fun getAutoPregenEnabled(): Boolean
    suspend fun setAutoPregenEnabled(enabled: Boolean)
}

class SharedPreferencesVoiceProfileRepository(
    context: Context, private val gson: Gson = Gson()
) : VoiceProfileRepository {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(
        PREFS_NAME, Context.MODE_PRIVATE
    )
    private val profileListType: Type = object : TypeToken<List<VoiceProfile>>() {}.type

    override suspend fun getProfiles(): List<VoiceProfile> = withContext(Dispatchers.IO) {
        val json = prefs.getString(PROFILES_KEY, null)
            ?: return@withContext if (OnboardingState.isCompleted(appContext)) {
                createDefaults()
            } else {
                emptyList()
            }

        runCatching {
            gson.fromJson<List<VoiceProfile>>(json, profileListType)?.takeIf { it.isNotEmpty() }
                ?.map { it.normalizedModelId() } ?: createDefaults()
        }.getOrElse { error ->
            Log.w(TAG, "声线预设解析失败，已回退到默认预设", error)
            createDefaults()
        }
    }

    override suspend fun ensureDefaults() = withContext(Dispatchers.IO) {
        if (prefs.getString(PROFILES_KEY, null) == null) {
            createDefaults()
        }
    }

    override suspend fun saveProfiles(profiles: List<VoiceProfile>) = withContext(Dispatchers.IO) {
        prefs.edit(commit = true) {
            putString(PROFILES_KEY, gson.toJson(profiles))
        }
    }

    override suspend fun getActiveProfileId(): String = withContext(Dispatchers.IO) {
        prefs.getString(ACTIVE_PROFILE_ID_KEY, null) ?: DEFAULT_PROFILE_ID
    }

    override suspend fun setActiveProfileId(id: String) = withContext(Dispatchers.IO) {
        prefs.edit(commit = true) {
            putString(ACTIVE_PROFILE_ID_KEY, id)
        }
    }

    override suspend fun getAutoPregenEnabled(): Boolean = withContext(Dispatchers.IO) {
        prefs.getBoolean(AUTO_PREGEN_KEY, false)
    }

    override suspend fun setAutoPregenEnabled(enabled: Boolean) = withContext(Dispatchers.IO) {
        prefs.edit(commit = true) {
            putBoolean(AUTO_PREGEN_KEY, enabled)
        }
    }

    /** 首次读取时生成本地化预设并落盘，之后名称即视为用户内容。 */
    private fun createDefaults(): List<VoiceProfile> {
        val localizedContext = AppLocaleStore.currentLocalizedContext(appContext)
        val defaults = DefaultContent.voiceProfiles(localizedContext)
        prefs.edit(commit = true) { putString(PROFILES_KEY, gson.toJson(defaults)) }
        return defaults
    }

    private fun VoiceProfile.normalizedModelId(): VoiceProfile {
        return if (modelId == LEGACY_DEFAULT_OFFLINE_MODEL_ID) {
            copy(modelId = DEFAULT_OFFLINE_MODEL_ID)
        } else {
            this
        }
    }

    private companion object {
        private const val TAG = "VoiceProfileRepository"
        private const val PREFS_NAME = "voice_profile_prefs"
        private const val PROFILES_KEY = "voice_profiles"
        private const val ACTIVE_PROFILE_ID_KEY = "active_voice_profile_id"
        private const val AUTO_PREGEN_KEY = "auto_pregen_enabled"
    }
}
