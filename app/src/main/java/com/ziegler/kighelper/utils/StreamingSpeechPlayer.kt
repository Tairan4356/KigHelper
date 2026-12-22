package com.ziegler.kighelper.utils

import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.time.Duration.Companion.milliseconds

/**
 * 基于 Android AudioTrack (MODE_STREAM) 的低延迟流式语音播放器。
 *
 * 线程安全约束：
 * - 写入线程通过 [openSession] -> [writeSamples] -> [closeSession] 顺序驱动播放。
 * - 任意线程调用 [stop] 会立即暂停并清空硬件缓冲、打断阻塞中的 write，
 *   但不会在写入线程仍持有轨道时直接 release，避免底层 native use-after-free。
 */
class StreamingSpeechPlayer {
    private val stateLock = Any()
    private val drainScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val nextSessionId = AtomicLong(0L)

    private var activeSession: Session? = null
    private var drainJob: Job? = null

    class Session internal constructor(
        val id: Long, val sampleRate: Int, internal val track: AudioTrack
    ) {
        internal val cancelled = AtomicBoolean(false)
        internal val released = AtomicBoolean(false)
        internal val releaseLock = Any()

        @Volatile
        internal var writerActive: Boolean = true

        @Volatile
        internal var totalFramesWritten: Long = 0L

        internal fun releaseOnce() {
            synchronized(releaseLock) {
                if (released.compareAndSet(false, true)) {
                    runCatching { track.release() }.onFailure {
                            Log.w(
                                TAG,
                                "释放 AudioTrack 失败",
                                it
                            )
                        }
                }
            }
        }
    }

    /**
     * 打开新的流式播放会话；会自动中断上一个未结束的会话。
     */
    fun openSession(sampleRate: Int, deviceInfo: AudioDeviceInfo? = null): Session? {
        if (sampleRate <= 0) return null
        stop()

        val minBufferBytes = AudioTrack.getMinBufferSize(
            sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBufferBytes <= 0) {
            Log.w(TAG, "AudioTrack 缓冲区计算失败: sampleRate=$sampleRate, code=$minBufferBytes")
            return null
        }

        // 至少保留 200ms 硬件缓冲，兼顾低延迟与抗抖动
        val bufferBytes = maxOf(minBufferBytes * 2, (sampleRate * 2) / 5)
        val track = runCatching {
            AudioTrack.Builder().setAudioAttributes(
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
                ).setAudioFormat(
                    AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                ).setBufferSizeInBytes(bufferBytes).setTransferMode(AudioTrack.MODE_STREAM).build()
        }.onFailure { error ->
            Log.w(TAG, "创建流式 AudioTrack 失败", error)
        }.getOrNull() ?: return null

        if (track.state != AudioTrack.STATE_INITIALIZED) {
            runCatching { track.release() }
            return null
        }

        if (deviceInfo != null) {
            track.setPreferredDevice(deviceInfo)
        }

        val started = runCatching { track.play() }.isSuccess
        if (!started) {
            runCatching { track.release() }
            return null
        }

        val session = Session(
            id = nextSessionId.incrementAndGet(), sampleRate = sampleRate, track = track
        )
        synchronized(stateLock) {
            activeSession = session
        }
        return session
    }

    /**
     * 将一段归一化的浮点 PCM 音频写入硬件缓冲。
     * 若会话已被中断，立即返回 false。
     */
    fun writeSamples(session: Session, samples: FloatArray): Boolean {
        if (session.cancelled.get()) return false
        if (samples.isEmpty()) return true

        val pcm = VoiceAudioProcessor.toPcm16(samples)
        var offset = 0
        while (offset < pcm.size) {
            if (session.cancelled.get()) return false
            val count = minOf(WRITE_CHUNK_SAMPLES, pcm.size - offset)
            val written = runCatching {
                session.track.write(pcm, offset, count, AudioTrack.WRITE_BLOCKING)
            }.getOrDefault(AudioTrack.ERROR_INVALID_OPERATION)
            if (written <= 0 || session.cancelled.get()) {
                return false
            }
            session.totalFramesWritten += written
            offset += written
        }
        return !session.cancelled.get()
    }

    /**
     * 写入线程结束时必须调用。
     * @param drain true 表示正常播完剩余缓冲再释放；false 表示立即释放。
     */
    fun closeSession(session: Session, drain: Boolean) {
        val shouldReleaseImmediately: Boolean
        synchronized(stateLock) {
            session.writerActive = false
            shouldReleaseImmediately =
                !drain || session.cancelled.get() || activeSession !== session
            if (shouldReleaseImmediately && activeSession === session) {
                activeSession = null
            }
        }

        if (shouldReleaseImmediately) {
            runCatching {
                session.track.pause()
                session.track.flush()
                session.track.stop()
            }
            session.releaseOnce()
            return
        }

        // MODE_STREAM 下调用 stop() 会等待已写入缓冲播完后自然停止
        runCatching { session.track.stop() }.onFailure {
            session.releaseOnce()
            return
        }

        val job = drainScope.launch {
            awaitDrainAndRelease(session)
        }
        synchronized(stateLock) {
            if (activeSession === session) {
                drainJob = job
            } else {
                job.cancel()
                session.releaseOnce()
            }
        }
    }

    /**
     * 立即中断当前播放（供切换卡片、点击停止或销毁时调用）。
     */
    fun stop() {
        val sessionToCancel: Session?
        val canReleaseNow: Boolean
        val previousDrainJob: Job?
        synchronized(stateLock) {
            sessionToCancel = activeSession
            activeSession = null
            previousDrainJob = drainJob
            drainJob = null
            if (sessionToCancel != null) {
                sessionToCancel.cancelled.set(true)
            }
            canReleaseNow = sessionToCancel != null && !sessionToCancel.writerActive
        }

        previousDrainJob?.cancel()
        if (sessionToCancel != null) {
            runCatching {
                sessionToCancel.track.pause()
                sessionToCancel.track.flush()
                sessionToCancel.track.stop()
            }
            if (canReleaseNow) {
                sessionToCancel.releaseOnce()
            }
        }
    }

    fun shutdown() {
        stop()
        drainScope.cancel()
    }

    private suspend fun awaitDrainAndRelease(session: Session) {
        val targetFrames = session.totalFramesWritten
        val maxWaitMs =
            ((targetFrames * 1000L) / session.sampleRate.coerceAtLeast(1)) + DRAIN_SAFETY_MS
        var waitedMs = 0L
        while (!session.cancelled.get() && waitedMs < maxWaitMs) {
            val headFrames = synchronized(session.releaseLock) {
                if (session.released.get()) {
                    targetFrames
                } else {
                    runCatching {
                        session.track.playbackHeadPosition.toLong() and 0xFFFFFFFFL
                    }.getOrDefault(targetFrames)
                }
            }
            if (headFrames >= targetFrames) break
            delay(DRAIN_POLL_INTERVAL_MS.milliseconds)
            waitedMs += DRAIN_POLL_INTERVAL_MS
        }

        synchronized(stateLock) {
            if (activeSession === session) {
                activeSession = null
                drainJob = null
            }
        }
        session.releaseOnce()
    }

    private companion object {
        private const val TAG = "StreamingSpeechPlayer"
        private const val WRITE_CHUNK_SAMPLES = 2048
        private const val DRAIN_POLL_INTERVAL_MS = 25L
        private const val DRAIN_SAFETY_MS = 400L
    }
}
