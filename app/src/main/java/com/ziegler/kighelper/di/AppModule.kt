package com.ziegler.kighelper.di

import android.content.Context
import com.ziegler.kighelper.data.PhraseRepository
import com.ziegler.kighelper.data.PlaybackDeviceProvider
import com.ziegler.kighelper.data.SettingsRepository
import com.ziegler.kighelper.data.SharedPreferencesPhraseRepository
import com.ziegler.kighelper.data.voice.NetworkTtsRepository
import com.ziegler.kighelper.data.voice.SharedPreferencesNetworkTtsRepository
import com.ziegler.kighelper.data.voice.SharedPreferencesVoiceProfileRepository
import com.ziegler.kighelper.data.voice.VoiceProfileRepository
import com.ziegler.kighelper.utils.NotificationHelper
import com.ziegler.kighelper.utils.voice.BundledOnnxEngineInstaller
import com.ziegler.kighelper.utils.voice.OnnxEngineInstaller
import com.ziegler.kighelper.utils.voice.TTSManager
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Hilt 依赖模块，提供应用级别的单例依赖
 */
@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun providePhraseRepository(
        @ApplicationContext context: Context
    ): PhraseRepository {
        return SharedPreferencesPhraseRepository(context)
    }

    @Provides
    @Singleton
    fun provideVoiceProfileRepository(
        @ApplicationContext context: Context
    ): VoiceProfileRepository {
        return SharedPreferencesVoiceProfileRepository(context)
    }

    @Provides
    @Singleton
    fun provideNetworkTtsRepository(
        @ApplicationContext context: Context
    ): NetworkTtsRepository {
        return SharedPreferencesNetworkTtsRepository(context)
    }

    @Provides
    @Singleton
    fun provideTTSManager(
        @ApplicationContext context: Context,
        playbackDeviceProvider: PlaybackDeviceProvider,
        settingsRepository: SettingsRepository,
        networkTtsRepository: NetworkTtsRepository
    ): TTSManager {
        return TTSManager(
            context, playbackDeviceProvider, settingsRepository, networkTtsRepository
        )
    }

    @Provides
    @Singleton
    fun provideOnnxEngineInstaller(
        @ApplicationContext context: Context
    ): OnnxEngineInstaller {
        return BundledOnnxEngineInstaller(context)
    }

    @Provides
    @Singleton
    fun provideNotificationHelper(
        @ApplicationContext context: Context
    ): NotificationHelper {
        return NotificationHelper(context)
    }
}
