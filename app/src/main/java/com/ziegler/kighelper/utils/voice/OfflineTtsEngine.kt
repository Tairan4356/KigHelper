package com.ziegler.kighelper.utils.voice

import android.content.Context
import android.media.AudioDeviceInfo
import com.ziegler.kighelper.data.PlaybackDeviceProvider
import com.ziegler.kighelper.data.SettingsRepository
import com.ziegler.kighelper.data.voice.VoiceProfile
import com.ziegler.kighelper.i18n.UiText
import java.io.File

sealed interface OfflineTtsResult {
    data object Handled : OfflineTtsResult

    data class Fallback(
        val message: UiText, val targetLanguage: String? = null
    ) : OfflineTtsResult
}

interface OfflineTtsEngine {
    fun speak(
        text: String, profile: VoiceProfile, targetDevice: AudioDeviceInfo? = null
    ): OfflineTtsResult

    suspend fun generateToCache(text: String, profile: VoiceProfile): File?

    suspend fun generateModelPreview(modelId: String): File? = null

    fun evictModel(modelId: String) = Unit

    fun warmUp(profile: VoiceProfile) = Unit

    fun stop()

    fun shutdown()
}

fun interface OfflineTtsEngineFactory {
    fun create(
        context: Context,
        playbackDeviceProvider: PlaybackDeviceProvider,
        settingsRepository: SettingsRepository,
        onFallback: (UiText) -> Unit
    ): OfflineTtsEngine
}

object BundledOfflineTtsEngineFactory : OfflineTtsEngineFactory {
    override fun create(
        context: Context,
        playbackDeviceProvider: PlaybackDeviceProvider,
        settingsRepository: SettingsRepository,
        onFallback: (UiText) -> Unit
    ): OfflineTtsEngine {
        return OfflineNeuralTtsEngine(
            context = context,
            playbackDeviceProvider = playbackDeviceProvider,
            settingsRepository = settingsRepository,
            onFallback = onFallback
        )
    }
}
