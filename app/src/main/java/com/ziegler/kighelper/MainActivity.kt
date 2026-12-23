package com.ziegler.kighelper

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ziegler.kighelper.data.OnboardingState
import com.ziegler.kighelper.data.PlaybackDeviceProvider
import com.ziegler.kighelper.i18n.AppLocaleStore
import com.ziegler.kighelper.media.BluetoothLyricsController
import com.ziegler.kighelper.ui.KigHelperApp
import com.ziegler.kighelper.ui.MainViewModel
import com.ziegler.kighelper.ui.OnboardingViewModel
import com.ziegler.kighelper.ui.SettingsViewModel
import com.ziegler.kighelper.ui.SocialCardViewModel
import com.ziegler.kighelper.ui.VoiceViewModel
import com.ziegler.kighelper.ui.components.PermissionHandler
import com.ziegler.kighelper.ui.components.PreviewDialog
import com.ziegler.kighelper.ui.components.UpdateHandler
import com.ziegler.kighelper.ui.navigation.AppRoutes
import com.ziegler.kighelper.ui.navigation.homeRoute
import com.ziegler.kighelper.ui.theme.KigHelperTheme
import com.ziegler.kighelper.utils.AudioPlayerManager
import com.ziegler.kighelper.utils.NotificationHelper
import com.ziegler.kighelper.utils.VolumeKeyDispatcher
import com.ziegler.kighelper.utils.voice.TTSManager
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * 应用主入口
 * 负责：生命周期管理、权限申请、TTS 初始化、锁屏通知协调
 * 使用 @AndroidEntryPoint 启用 Hilt 依赖注入
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var ttsManager: TTSManager

    @Inject
    lateinit var notificationHelper: NotificationHelper

    @Inject
    lateinit var playbackDeviceProvider: PlaybackDeviceProvider

    @Inject
    lateinit var bluetoothLyricsController: BluetoothLyricsController

    private lateinit var audioPlayerManager: AudioPlayerManager

    private var screenReceiverRegistered = false

    private val viewModel: MainViewModel by viewModels()
    private val voiceViewModel: VoiceViewModel by viewModels()
    private val settingsViewModel: SettingsViewModel by viewModels()
    private val socialCardViewModel: SocialCardViewModel by viewModels()
    private val onboardingViewModel: OnboardingViewModel by viewModels()

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) {
                notificationHelper.recreateSilentLockScreenNotification()
            }
        }
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocaleStore.wrapContext(newBase))
    }

    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge() // 开启边到边显示
        audioPlayerManager = AudioPlayerManager()

        startService(Intent(this, TaskRemovedCleanupService::class.java))
        registerScreenReceiver()

        setContent {
            PreviewDialog() // 开发版本提示

            val windowSizeClass = calculateWindowSizeClass(this)
            LaunchedEffect(Unit) {
                settingsViewModel.refreshAppLanguage()
            }
            val settingsState = settingsViewModel.settings.collectAsStateWithLifecycle()
            val settings = settingsState.value

            val initialRoute = remember {
                if (OnboardingState.isCompleted(this)) {
                    settingsViewModel.settings.value.homeRoute()
                } else {
                    AppRoutes.ONBOARDING
                }
            }

            // 根据锁屏显示设置控制窗口标志
            LaunchedEffect(settings.lockScreenEnabled) {
                setShowWhenLocked(settings.lockScreenEnabled)
                setTurnScreenOn(settings.lockScreenEnabled)
            }

            // 监听通知设置变化
            LaunchedEffect(settings.notificationEnabled) {
                notificationHelper.setNotificationsEnabled(settings.notificationEnabled)
            }

            // 关闭蓝牙歌词时立即撤下当前会话与通知
            LaunchedEffect(settings.bluetoothLyricsEnabled) {
                if (!settings.bluetoothLyricsEnabled) {
                    bluetoothLyricsController.clear()
                }
            }

            // 后台异步预热当前激活的端侧 TTS 模型，避免首次朗读冷启动卡顿
            val activeVoiceProfile = voiceViewModel.activeProfile
            LaunchedEffect(activeVoiceProfile.engineOrDefault, activeVoiceProfile.modelId) {
                ttsManager.warmUp(activeVoiceProfile)
            }

            KigHelperTheme(
                darkMode = settings.darkMode,
                colorMode = settings.colorMode,
                presetColorIndex = settings.presetColorIndex,
                customColor = settings.customColor,
                fontType = settings.fontType,
                fontWeight = settings.fontWeight,
                selectedCustomFont = settings.selectedCustomFont
            ) {
                PermissionHandler() // 检查必要权限（通知、悬浮窗）
                UpdateHandler(suppressDialog = initialRoute == AppRoutes.ONBOARDING) // 引导页不显示升级弹窗

                KigHelperApp(
                    windowSize = windowSizeClass,
                    viewModel = viewModel,
                    voiceViewModel = voiceViewModel,
                    settingsViewModel = settingsViewModel,
                    socialCardViewModel = socialCardViewModel,
                    notificationHelper = notificationHelper,
                    onboardingViewModel = onboardingViewModel,
                    initialRoute = initialRoute,
                    onSpeak = { text ->
                        audioPlayerManager.stop()
                        ttsManager.speak(text, voiceViewModel.activeProfile)
                    },
                    onSpeakWithLyrics = { text ->
                        bluetoothLyricsController.publish(text)
                        audioPlayerManager.stop()
                        ttsManager.speak(text, voiceViewModel.activeProfile)
                    },
                    onStop = {
                        ttsManager.stop()
                        audioPlayerManager.stop()
                        bluetoothLyricsController.clear()
                    },
                    onPhraseSpoken = { phrase ->
                        val mediaPath = if (phrase.hasVideo) phrase.videoPath
                        else if (phrase.hasAudio) phrase.audioPath
                        else null
                        notificationHelper.showSilentLockScreenNotification(
                            phraseLabel = phrase.label,
                            phraseSpeech = phrase.speech,
                            phraseMediaPath = mediaPath
                        )
                    },
                    onPlayAudio = { audioPath ->
                        bluetoothLyricsController.clear()
                        ttsManager.stop()
                        val deviceInfo =
                            playbackDeviceProvider.resolveAudioDeviceInfo(settings.playbackDeviceId)
                        audioPlayerManager.play(audioPath, deviceInfo)
                    },
                    onTestDevice = { deviceId ->
                        val deviceInfo =
                            if (deviceId == com.ziegler.kighelper.data.PLAYBACK_DEVICE_SYSTEM_DEFAULT_ID) {
                                null
                            } else {
                                playbackDeviceProvider.resolveAudioDeviceInfo(deviceId)
                            }
                        audioPlayerManager.stop()
                        ttsManager.speakTo(
                            getString(R.string.settings_playback_test_phrase),
                            voiceViewModel.activeProfile,
                            deviceInfo
                        )
                    },
                    onSynthesizeOnly = { text, profile ->
                        ttsManager.synthesizeOnly(text, profile)
                    },
                    onEnsureModelPreview = { modelId ->
                        ttsManager.ensureModelPreview(modelId)
                    },
                    onPlayPreviewFile = { file, onComplete ->
                        audioPlayerManager.stop()
                        ttsManager.playPreviewAudioFile(file, onComplete)
                    },
                    onStopPreviewAudio = {
                        ttsManager.stopPreviewAudio()
                    },
                    onModelDeleted = { modelId ->
                        ttsManager.onModelDeleted(modelId)
                    },
                    onWarmUpProfile = { profile ->
                        ttsManager.warmUp(profile)
                    })
            }
        }
    }

    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && (event.keyCode == KeyEvent.KEYCODE_VOLUME_UP || event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) && VolumeKeyDispatcher.handler?.invoke() == true) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onStart() {
        super.onStart()
        notificationHelper.cancelNotification()
    }

    override fun onStop() {
        super.onStop()
        notificationHelper.showSilentLockScreenNotification()
    }

    override fun onDestroy() {
        notificationHelper.clearPhraseAndRefresh()
        notificationHelper.cancelNotification()
        stopService(Intent(this, TaskRemovedCleanupService::class.java))
        if (screenReceiverRegistered) {
            unregisterReceiver(screenReceiver)
            screenReceiverRegistered = false
        }
        audioPlayerManager.release()
        bluetoothLyricsController.release()
        // TTSManager 为应用级 @Singleton，仅停止当前播放而不能销毁协程池，
        // 避免切换语言或配置变更触发 Activity recreate() 后离线引擎永久失效。
        ttsManager.stop()
        super.onDestroy()
    }

    private fun registerScreenReceiver() {
        ContextCompat.registerReceiver(
            this,
            screenReceiver,
            IntentFilter(Intent.ACTION_SCREEN_OFF),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        screenReceiverRegistered = true
    }

}
