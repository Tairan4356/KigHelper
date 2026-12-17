package com.ziegler.kighelper.media

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.ziegler.kighelper.MainActivity
import com.ziegler.kighelper.R
import com.ziegler.kighelper.data.SettingsRepository
import com.ziegler.kighelper.i18n.AppLocaleStore
import com.ziegler.kighelper.utils.NotificationActionReceiver
import com.ziegler.kighelper.utils.TTSManager
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 蓝牙 / 系统通用歌词发布器。
 *
 * 同一个 [MediaSession] 同时发布标准 MediaMetadata（供蓝牙 AVRCP 与系统媒体控制读取）
 * 和 `lyricInfo` JSON（供 ColorOS/OPlus 等系统歌词组件读取）。
 * 发布后显示媒体通知，并在超时、手动清除、关闭开关或 Activity 销毁时撤下会话。
 */
@Singleton
class BluetoothLyricsController @Inject constructor(
    @ApplicationContext context: Context,
    private val settingsRepository: SettingsRepository,
    private val ttsManager: TTSManager
) {
    private val appContext = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private val notificationManager =
        appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private val sessionToken = UUID.randomUUID().toString().replace("-", "").take(12)

    private var mediaSession: MediaSession? = null
    private var generation = 0L

    private val clearOnTimeout = Runnable { clearInternal() }

    /**
     * 发布朗读文本。会替换上一条歌词并重新开始超时计时。
     * 功能关闭或文本为空时不发布。
     */
    fun publish(text: String) {
        if (!isMainThread()) {
            handler.post { publish(text) }
            return
        }
        val settings = settingsRepository.currentSettings
        if (!settings.bluetoothLyricsEnabled) {
            clearInternal()
            return
        }

        val nextGeneration = generation + 1
        val payload = LyricsPayloadBuilder.build(
            text = text,
            appName = localizedString(R.string.app_name),
            packageName = appContext.packageName,
            sessionToken = sessionToken,
            generation = nextGeneration
        ) ?: return
        generation = nextGeneration

        val session = mediaSession ?: createSession().also { mediaSession = it }
        session.setMetadata(buildMetadata(payload))
        session.setPlaybackState(buildPlayingState())
        session.isActive = true
        postNotification(payload, session)
        scheduleClear(settings.bluetoothLyricsTimeoutSeconds)
    }

    /**
     * 通知栏停止按钮和系统媒体控制暂停/停止时调用：同时停止 TTS 并清除歌词。
     */
    fun stopAndClear() {
        ttsManager.stop()
        clear()
    }

    /** 撤下歌词、停止媒体会话并取消通知，不停止正在进行的 TTS。 */
    fun clear() {
        if (!isMainThread()) {
            handler.post { clearInternal() }
            return
        }
        clearInternal()
    }

    /** Activity 销毁时释放 MediaSession 与通知资源。 */
    fun release() {
        if (!isMainThread()) {
            handler.post { releaseInternal() }
            return
        }
        releaseInternal()
    }

    private fun createSession(): MediaSession {
        return MediaSession(appContext, SESSION_TAG).apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPause() {
                    stopAndClear()
                }

                override fun onStop() {
                    stopAndClear()
                }
            }, handler)
            setSessionActivity(createOpenPendingIntent())
        }
    }

    private fun buildMetadata(payload: LyricsPayload): MediaMetadata {
        return MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_MEDIA_ID, payload.mediaId)
            .putString(MediaMetadata.METADATA_KEY_TITLE, payload.title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, payload.artist)
            .putString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE, payload.title)
            .putString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE, payload.artist)
            .putString(LyricsPayloadBuilder.LYRIC_INFO_KEY, payload.lyricInfoJson).build()
    }

    private fun buildPlayingState(): PlaybackState {
        return PlaybackState.Builder().setActions(
                PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_STOP
            ).setState(
                PlaybackState.STATE_PLAYING, 0L, 1f, SystemClock.elapsedRealtime()
            ).build()
    }

    private fun scheduleClear(timeoutSeconds: Long) {
        handler.removeCallbacks(clearOnTimeout)
        handler.postDelayed(clearOnTimeout, timeoutDelayMillis(timeoutSeconds))
    }

    private fun clearInternal() {
        handler.removeCallbacks(clearOnTimeout)
        runCatching { notificationManager.cancel(LYRICS_NOTIFICATION_ID) }
        val session = mediaSession ?: return
        runCatching {
            session.setPlaybackState(
                PlaybackState.Builder().setState(
                        PlaybackState.STATE_STOPPED, 0L, 0f, SystemClock.elapsedRealtime()
                    ).build()
            )
            session.setMetadata(null)
            session.isActive = false
        }
    }

    private fun releaseInternal() {
        clearInternal()
        mediaSession?.let { session ->
            runCatching {
                session.setActive(false)
                session.release()
            }
        }
        mediaSession = null
    }

    private fun postNotification(payload: LyricsPayload, session: MediaSession) {
        ensureNotificationChannel()
        val stopAction = Notification.Action.Builder(
            Icon.createWithResource(appContext, R.drawable.ic_bubble),
            localizedString(R.string.notification_stop_lyrics),
            createStopPendingIntent()
        ).build()
        val builder =
            Notification.Builder(appContext, LYRICS_CHANNEL_ID).setSmallIcon(R.drawable.ic_bubble)
                .setContentTitle(payload.title).setContentText(payload.artist)
                .setContentIntent(createOpenPendingIntent())
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setCategory(Notification.CATEGORY_TRANSPORT).setOngoing(true).setShowWhen(false)
                .setOnlyAlertOnce(true).addAction(stopAction)
        builder.setStyle(
            Notification.MediaStyle().setMediaSession(session.sessionToken)
                .setShowActionsInCompactView(0)
        )
        if (!canPostNotification()) return
        runCatching {
            notificationManager.notify(LYRICS_NOTIFICATION_ID, builder.build())
        }
    }

    private fun ensureNotificationChannel() {
        val channel = NotificationChannel(
            LYRICS_CHANNEL_ID,
            localizedString(R.string.notification_lyrics_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = localizedString(R.string.notification_lyrics_channel_description)
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        notificationManager.createNotificationChannel(channel)
    }

    private fun canPostNotification(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && ContextCompat.checkSelfPermission(
                appContext, Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return NotificationManagerCompat.from(appContext).areNotificationsEnabled()
    }

    private fun createOpenPendingIntent(): PendingIntent {
        val intent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            appContext,
            OPEN_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun createStopPendingIntent(): PendingIntent {
        val intent = Intent(appContext, NotificationActionReceiver::class.java).apply {
            action = NotificationActionReceiver.ACTION_STOP_LYRICS
        }
        return PendingIntent.getBroadcast(
            appContext,
            STOP_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun localizedString(resId: Int, vararg args: Any): String {
        val localizedContext = AppLocaleStore.currentLocalizedContext(appContext)
        return localizedContext.getString(resId, *args)
    }

    private fun isMainThread(): Boolean = Looper.myLooper() == Looper.getMainLooper()

    private companion object {
        const val SESSION_TAG = "KigHelperBluetoothLyrics"
        const val LYRICS_CHANNEL_ID = "bluetooth_lyrics_channel"
        const val LYRICS_NOTIFICATION_ID = 889
        const val OPEN_REQUEST_CODE = 201
        const val STOP_REQUEST_CODE = 202
    }
}

/**
 * 将秒数转换为 Handler 可安全投递的毫秒延时，避免超大输入导致 Long 溢出。
 */
internal fun timeoutDelayMillis(seconds: Long): Long {
    if (seconds <= 0L) return 0L
    val maxDelayMillis = Long.MAX_VALUE / 4L
    val maxSeconds = maxDelayMillis / 1000L
    return seconds.coerceAtMost(maxSeconds) * 1000L
}
