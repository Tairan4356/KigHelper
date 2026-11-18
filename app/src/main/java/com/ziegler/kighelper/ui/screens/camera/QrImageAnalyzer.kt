package com.ziegler.kighelper.ui.screens.camera

import android.util.Log
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.common.InputImage
import com.ziegler.kighelper.data.scan.MlKitQrDecoder
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 用 ML Kit 分析 CameraX 预览帧。
 *
 * ImageProxy 必须等 ML Kit 任务完成后再关闭；关闭分析器时同时释放识别器资源。
 */
class QrImageAnalyzer(
    private val onQrDetected: (String) -> Unit
) : ImageAnalysis.Analyzer, Closeable {

    @Volatile
    var enabled: Boolean = true

    private val scanner: BarcodeScanner = MlKitQrDecoder.createScanner()
    private val processing = AtomicBoolean(false)
    private val closed = AtomicBoolean(false)
    private var lastScanAt = 0L

    @ExperimentalGetImage
    override fun analyze(image: ImageProxy) {
        val now = System.currentTimeMillis()
        if (!enabled || now - lastScanAt < SCAN_INTERVAL_MS) {
            image.close()
            return
        }
        val mediaImage = image.image
        if (mediaImage == null) {
            image.close()
            return
        }
        if (!processing.compareAndSet(false, true)) {
            image.close()
            return
        }
        lastScanAt = now

        val input = InputImage.fromMediaImage(mediaImage, image.imageInfo.rotationDegrees)
        val task = runCatching {
            scanner.process(input)
        }.getOrElse { error ->
            processing.set(false)
            image.close()
            Log.w(LOG_TAG, "ML Kit QR decode failed to start", error)
            return
        }
        task.addOnSuccessListener { barcodes ->
            if (enabled) {
                MlKitQrDecoder.extractRawValue(barcodes)?.let(onQrDetected)
            }
        }.addOnFailureListener { error ->
            Log.w(LOG_TAG, "ML Kit QR decode failed", error)
        }.addOnCompleteListener {
            processing.set(false)
            image.close()
        }
    }

    override fun close() {
        enabled = false
        if (closed.compareAndSet(false, true)) {
            scanner.close()
        }
    }

    private companion object {
        const val LOG_TAG = "QrImageAnalyzer"
        const val SCAN_INTERVAL_MS = 300L
    }
}
