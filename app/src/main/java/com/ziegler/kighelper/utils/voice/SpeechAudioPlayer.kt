package com.ziegler.kighelper.utils.voice

import android.media.AudioDeviceInfo
import android.media.MediaPlayer
import java.io.File

class SpeechAudioPlayer {
    private var player: MediaPlayer? = null

    fun play(
        file: File, deviceInfo: AudioDeviceInfo? = null, onComplete: (() -> Unit)? = null
    ): Boolean {
        if (!file.exists() || file.length() == 0L) return false

        stop()
        player = MediaPlayer().apply {
            setDataSource(file.absolutePath)
            setOnCompletionListener {
                it.release()
                if (player === it) {
                    player = null
                }
                onComplete?.invoke()
            }
            setOnErrorListener { mp, _, _ ->
                mp.release()
                if (player === mp) {
                    player = null
                }
                onComplete?.invoke()
                true
            }
            prepare()
            if (deviceInfo != null) setPreferredDevice(deviceInfo)
            start()
        }
        return true
    }

    fun stop() {
        player?.runCatching {
            if (isPlaying) {
                stop()
            }
            release()
        }
        player = null
    }
}
