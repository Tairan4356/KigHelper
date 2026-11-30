package com.ziegler.kighelper.utils

import android.content.Context
import com.ziegler.kighelper.data.PlaybackDeviceProvider
import com.ziegler.kighelper.data.SettingsRepository
import com.ziegler.kighelper.data.VoiceProfile
import java.io.File

sealed interface OfflineTtsResult {
    data object Handled : OfflineTtsResult

    data class Fallback(val message: String) : OfflineTtsResult
}

interface OfflineTtsEngine {
    fun speak(text: String, profile: VoiceProfile): OfflineTtsResult

    suspend fun generateToCache(text: String, profile: VoiceProfile): File?

    fun stop()

    fun shutdown()
}

fun interface OfflineTtsEngineFactory {
    fun create(
        context: Context,
        playbackDeviceProvider: PlaybackDeviceProvider,
        settingsRepository: SettingsRepository,
        onFallback: (String) -> Unit
    ): OfflineTtsEngine
}

object BundledOfflineTtsEngineFactory : OfflineTtsEngineFactory {
    override fun create(
        context: Context,
        playbackDeviceProvider: PlaybackDeviceProvider,
        settingsRepository: SettingsRepository,
        onFallback: (String) -> Unit
    ): OfflineTtsEngine {
        return OfflineNeuralTtsEngine(
            context = context,
            playbackDeviceProvider = playbackDeviceProvider,
            settingsRepository = settingsRepository,
            onFallback = onFallback
        )
    }
}
