package com.ziegler.kighelper.data.camera

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.camera.camera2.Camera2Config
import androidx.camera.core.CameraIdentifier
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraXConfig
import androidx.camera.core.concurrent.CameraCoordinator
import androidx.camera.core.impl.CameraFactory
import androidx.camera.core.impl.CameraInternal
import androidx.camera.core.impl.CameraThreadConfig
import androidx.camera.core.impl.Observable
import androidx.camera.core.internal.StreamSpecsCalculator

/**
 * 部分厂商（如 Nubia/RedMagic）不会把逻辑多摄 ID 放进 CameraManager.cameraIdList，
 * 但相机服务仍允许通过该 ID 打开设备。CameraX 默认只枚举 cameraIdList，导致第三方
 * 应用只能看到 1× 主摄。这里在 CameraX 初始化时做一层最小包装，把“可打开但未公开”
 * 的逻辑多摄相机追加进可用列表；绑定失败时上层仍会回退到默认相机。
 */
internal object HiddenCameraConfig {

    @RequiresApi(Build.VERSION_CODES.R)
    @SuppressLint("RestrictedApi")
    fun create(
        context: Context, base: CameraXConfig = Camera2Config.defaultConfig()
    ): CameraXConfig {
        if (!isKnownHiddenCameraVendor()) return base
        val hiddenIds = findHiddenLogicalBackCameras(context)
        if (hiddenIds.isEmpty()) return base
        val baseProvider = base.getCameraFactoryProvider(null) ?: return base
        return CameraXConfig.Builder.fromConfig(base)
            .setCameraFactoryProvider(HiddenCameraFactoryProvider(baseProvider, hiddenIds)).build()
    }

    private fun isKnownHiddenCameraVendor(): Boolean {
        val manufacturer = Build.MANUFACTURER.lowercase()
        val brand = Build.BRAND.lowercase()
        return "nubia" in manufacturer || "redmagic" in brand || "nubia" in brand
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun findHiddenLogicalBackCameras(context: Context): Set<String> = runCatching {
        val manager = context.getSystemService(CameraManager::class.java) ?: return emptySet()
        val publicIds = manager.cameraIdList.toSet()
        (0..15).mapNotNull { index ->
            val id = index.toString()
            if (id in publicIds) return@mapNotNull null
            runCatching {
                val characteristics = manager.getCameraCharacteristics(id)
                val facing = characteristics.get(CameraCharacteristics.LENS_FACING)
                val zoomRange = characteristics.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
                val physicalIds = characteristics.physicalCameraIds
                if (facing == CameraCharacteristics.LENS_FACING_BACK && zoomRange != null && zoomRange.lower < 0.99f && physicalIds.isNotEmpty()) {
                    id
                } else {
                    null
                }
            }.getOrNull()
        }.toSet()
    }.getOrDefault(emptySet())

    @SuppressLint("RestrictedApi")
    private class HiddenCameraFactoryProvider(
        private val delegate: CameraFactory.Provider, private val hiddenCameraIds: Set<String>
    ) : CameraFactory.Provider {
        override fun newInstance(
            context: Context,
            threadConfig: CameraThreadConfig,
            availableCamerasLimiter: CameraSelector?,
            cameraOpenRetryMaxTimeoutInMs: Long,
            cameraXConfig: CameraXConfig?,
            streamSpecsCalculator: StreamSpecsCalculator
        ): CameraFactory {
            return HiddenCameraFactory(
                delegate.newInstance(
                    context,
                    threadConfig,
                    availableCamerasLimiter,
                    cameraOpenRetryMaxTimeoutInMs,
                    cameraXConfig,
                    streamSpecsCalculator
                ), hiddenCameraIds
            )
        }
    }

    @SuppressLint("RestrictedApi")
    private class HiddenCameraFactory(
        private val delegate: CameraFactory, private val hiddenCameraIds: Set<String>
    ) : CameraFactory {
        override fun getCamera(cameraId: String): CameraInternal = delegate.getCamera(cameraId)

        override fun getAvailableCameraIds(): Set<String> =
            delegate.availableCameraIds + hiddenCameraIds

        override fun getCameraCoordinator(): CameraCoordinator = delegate.cameraCoordinator

        override fun getCameraManager(): Any? = delegate.cameraManager

        override fun getCameraPresenceSource(): Observable<List<CameraIdentifier>> =
            delegate.cameraPresenceSource

        override fun onCameraIdsUpdated(cameraIds: List<String>) {
            delegate.onCameraIdsUpdated(cameraIds)
        }

        override fun shutdown() {
            delegate.shutdown()
        }
    }
}
