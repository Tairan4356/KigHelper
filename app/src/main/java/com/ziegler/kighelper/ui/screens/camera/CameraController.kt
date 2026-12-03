package com.ziegler.kighelper.ui.screens.camera

import android.content.Context
import android.util.Log
import androidx.camera.core.Camera
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.MeteringPoint
import androidx.camera.core.ZoomState
import androidx.camera.video.Recorder
import androidx.camera.video.VideoCapture
import androidx.lifecycle.Observer
import com.ziegler.kighelper.R
import com.ziegler.kighelper.data.camera.CAMERA_LOG_TAG
import com.ziegler.kighelper.data.camera.CameraCaptureError
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * 连接 Compose 页面与当前 CameraX 会话的轻量控制器。
 *
 * 页面只持有该对象，不直接访问 Camera/ImageCapture；会话重建时通过 [attach]
 * 原子替换底层引用，拍照与扫码分析器则交给 [CameraCaptureCoordinator] 管理。
 */
internal class CameraController {
    /** 同时用于拍照回调与二维码分析，串行执行避免多个分析任务抢占解码器。 */
    val analysisExecutor: ExecutorService = Executors.newSingleThreadExecutor()

    private val captureCoordinator = CameraCaptureCoordinator(analysisExecutor)
    private var camera: Camera? = null
    private var imageCapture: ImageCapture? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var analyzer: QrImageAnalyzer? = null
    private var flashOn: Boolean = false
    private var scanMode: Boolean = false
    private var physicalLensRatios: List<Float> = emptyList()
    private var lastLoggedLensRatio: Float? = null

    private val _zoomState = MutableStateFlow(CameraZoomState())

    /** CameraX 的变焦状态镜像；会话重建时自动切换到新 Camera 的 LiveData。 */
    val zoomState: StateFlow<CameraZoomState> = _zoomState.asStateFlow()

    private val zoomStateObserver = Observer<ZoomState> { state ->
        updateZoomState(state)
    }

    internal fun attach(
        camera: Camera,
        imageCapture: ImageCapture,
        analyzer: QrImageAnalyzer?,
        videoCapture: VideoCapture<Recorder>?
    ) {
        val previousAnalyzer = this.analyzer
        this.camera?.cameraInfo?.zoomState?.removeObserver(zoomStateObserver)
        this.camera = camera
        this.imageCapture = imageCapture
        this.analyzer = analyzer
        this.videoCapture = videoCapture
        if (previousAnalyzer !== analyzer) {
            previousAnalyzer?.close()
        }

        physicalLensRatios = detectPhysicalLensRatios(camera)
        lastLoggedLensRatio = null
        camera.cameraInfo.zoomState.observeForever(zoomStateObserver)

        applyFlash()
    }

    fun setFlash(on: Boolean) {
        flashOn = on
        applyFlash()
    }

    fun setScanMode(enabled: Boolean) {
        scanMode = enabled
        applyFlash()
    }

    fun setScanningEnabled(enabled: Boolean) {
        analyzer?.enabled = enabled
    }

    /** 同步物理设备方向；系统锁定竖屏时也要让照片按实际横竖方向写入。 */
    fun setTargetRotation(rotation: Int) {
        imageCapture?.targetRotation = rotation
        videoCapture?.targetRotation = rotation
    }

    /** 滑条、镜头按钮和双指缩放统一通过 CameraX 的逻辑相机变焦，跨镜切换交给系统 HAL。 */
    fun setZoomRatio(ratio: Float) {
        val state = _zoomState.value
        if (!state.isAvailable || !ratio.isFinite()) return
        val target = ratio.coerceIn(state.minRatio, state.maxRatio)
        runCatching {
            camera?.cameraControl?.setZoomRatio(target)
        }.onFailure { error ->
            Log.w(CAMERA_LOG_TAG, "setZoomRatio failed: $target", error)
        }
    }

    /** 滑条位置（0..1）按当前镜头刻度换算成倍率，保证镜头锚点等距分布。 */
    fun setZoomSliderPosition(position: Float) {
        val scale = _zoomState.value.sliderScale
        if (!scale.isAvailable || !position.isFinite()) return
        setZoomRatio(scale.ratioFor(position))
    }

    /**
     * 双指缩放。
     *
     * 与 CameraX 自带 PreviewView 手势保持一致的 2 倍加速，并统一走 [setZoomRatio]，
     * 避免手势与滑条产生两个独立的倍率来源。
     */
    fun zoomBy(scaleFactor: Float) {
        val state = _zoomState.value
        if (!state.isAvailable || !scaleFactor.isFinite() || scaleFactor <= 0f) return
        val accelerated = if (scaleFactor > 1f) {
            1f + (scaleFactor - 1f) * 2f
        } else {
            1f - (1f - scaleFactor) * 2f
        }
        if (accelerated == 1f) return
        setZoomRatio(state.ratio * accelerated)
    }

    /**
     * 在预览画面上手动对焦和测光。
     *
     * 3 秒后自动取消，让相机恢复连续自动对焦，避免用户离开点击位置后画面长期失焦。
     */
    fun focus(point: MeteringPoint) {
        val control = camera?.cameraControl ?: return
        val action = FocusMeteringAction.Builder(
            point, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
        ).setAutoCancelDuration(3, TimeUnit.SECONDS).build()
        runCatching {
            control.startFocusAndMetering(action)
        }.onFailure { error ->
            Log.w(CAMERA_LOG_TAG, "focus failed", error)
        }
    }

    fun capture(
        context: Context,
        livePhotoEnabled: Boolean,
        onSaved: (File, File?) -> Unit,
        onError: (CameraCaptureError) -> Unit
    ) {
        val capture = imageCapture
        if (capture == null) {
            onError(CameraCaptureError(context.getString(R.string.camera_not_ready)))
            return
        }
        val recorder = videoCapture
        Log.i(CAMERA_LOG_TAG, "capture requested, livePhoto=$livePhotoEnabled, video=$recorder")
        runCatching {
            captureCoordinator.capture(
                context = context,
                imageCapture = capture,
                videoCapture = recorder,
                livePhotoEnabled = livePhotoEnabled,
                onSaved = onSaved,
                onError = onError
            )
        }.onFailure { error ->
            Log.e(CAMERA_LOG_TAG, "capture failed before callback", error)
            onError(
                CameraCaptureError(
                    error.message ?: context.getString(R.string.camera_capture_failed)
                )
            )
        }
    }

    /** 解绑当前用例；由 Compose 的 DisposableEffect 在离开页面时调用。 */
    fun detach() {
        analyzer?.close()
        analyzer = null
        captureCoordinator.cancel()
        // 会话即将解绑时取消未完成的手动对焦。
        runCatching { camera?.cameraControl?.cancelFocusAndMetering() }
        camera?.cameraInfo?.zoomState?.removeObserver(zoomStateObserver)
        camera = null
        imageCapture = null
        videoCapture = null
        physicalLensRatios = emptyList()
        lastLoggedLensRatio = null
        _zoomState.value = CameraZoomState()
    }

    /** 释放线程池，页面彻底销毁后该实例不再可用。 */
    fun release() {
        detach()
        analysisExecutor.shutdown()
    }

    /**
     * 读取逻辑相机背后的物理镜头倍率。
     *
     * CameraX 1.7 的物理 CameraInfo 才真正实现 intrinsicZoomRatio；旧版本会直接抛异常，
     * 因此这里仍统一 runCatching，任何厂商异常都退化为“只有主摄”。
     */
    private fun detectPhysicalLensRatios(camera: Camera): List<Float> {
        val lensFacing = runCatching { camera.cameraInfo.lensFacing }.getOrNull()
        val ratios = runCatching {
            camera.cameraInfo.physicalCameraInfos.mapNotNull { info ->
                if (lensFacing != null && runCatching { info.lensFacing }.getOrNull() != lensFacing) {
                    return@mapNotNull null
                }
                runCatching { info.intrinsicZoomRatio }.getOrNull()
            }
        }.onFailure { error ->
            Log.w(CAMERA_LOG_TAG, "physical lens detection failed", error)
        }.getOrDefault(emptyList())

        Log.i(CAMERA_LOG_TAG, "detected physical lens ratios: $ratios")
        return ratios
    }

    private fun updateZoomState(state: ZoomState?) {
        if (state == null) return
        val lenses = resolveCameraLenses(
            physicalRatios = physicalLensRatios,
            minRatio = state.minZoomRatio,
            maxRatio = state.maxZoomRatio
        )
        val next = CameraZoomState(
            minRatio = state.minZoomRatio,
            maxRatio = state.maxZoomRatio,
            ratio = state.zoomRatio,
            lenses = lenses,
            sliderScale = resolveZoomSliderScale(
                lenses = lenses, minRatio = state.minZoomRatio, maxRatio = state.maxZoomRatio
            )
        )
        _zoomState.value = next

        val activeLens = next.activeLens
        if (activeLens?.ratio != lastLoggedLensRatio) {
            lastLoggedLensRatio = activeLens?.ratio
            Log.i(
                CAMERA_LOG_TAG,
                "active lens: ${activeLens?.label ?: "none"}, " + "zoom=${next.ratioLabel}, range=${state.minZoomRatio}..${state.maxZoomRatio}, " + "lenses=${lenses.joinToString { it.label }}"
            )
        }
    }

    /**
     * 扫码时用常亮代替拍照闪光灯；拍照模式才让 ImageCapture 使用 FLASH_MODE_ON。
     */
    private fun applyFlash() {
        if (scanMode) {
            imageCapture?.flashMode = ImageCapture.FLASH_MODE_OFF
            camera?.cameraControl?.enableTorch(flashOn)
        } else {
            camera?.cameraControl?.enableTorch(false)
            imageCapture?.flashMode = if (flashOn) {
                ImageCapture.FLASH_MODE_ON
            } else {
                ImageCapture.FLASH_MODE_OFF
            }
        }
    }
}
