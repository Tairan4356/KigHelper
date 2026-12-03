package com.ziegler.kighelper.data.camera

/** 相机拍摄失败信息；[timedOut] 用于区分超时，避免依赖本地化文案判断。 */
data class CameraCaptureError(
    val message: String, val timedOut: Boolean = false
)
