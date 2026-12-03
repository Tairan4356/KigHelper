package com.ziegler.kighelper

import android.app.Application
import android.content.Context
import android.os.Build
import androidx.camera.camera2.Camera2Config
import androidx.camera.core.CameraXConfig
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.ImageDecoderDecoder
import com.ziegler.kighelper.data.camera.HiddenCameraConfig
import com.ziegler.kighelper.i18n.AppLocaleStore
import dagger.hilt.android.HiltAndroidApp

/**
 * 应用入口类，使用 @HiltAndroidApp 启用 Hilt 依赖注入。
 * 实现 [ImageLoaderFactory] 以注册 GIF/Animated WebP 解码器，使图片内容可播放动画（API 28+）。
 * 实现 [CameraXConfig.Provider] 以便在部分隐藏多摄的 ROM 上追加逻辑相机。
 */
@HiltAndroidApp
class KigHelperApplication : Application(), ImageLoaderFactory, CameraXConfig.Provider {

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(AppLocaleStore.wrapContext(base))
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this).components { add(ImageDecoderDecoder.Factory()) }.build()
    }

    override fun getCameraXConfig(): CameraXConfig {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HiddenCameraConfig.create(this)
        } else {
            Camera2Config.defaultConfig()
        }
    }
}