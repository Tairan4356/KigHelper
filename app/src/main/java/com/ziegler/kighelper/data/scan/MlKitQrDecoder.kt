package com.ziegler.kighelper.data.scan

import android.graphics.Bitmap
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/** 实时取景与静态图片共用的 ML Kit 二维码识别入口。 */
object MlKitQrDecoder {

    private val options = BarcodeScannerOptions.Builder()
        .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
        .build()

    fun createScanner(): BarcodeScanner = BarcodeScanning.getClient(options)

    fun extractRawValue(barcodes: List<Barcode>): String? {
        return barcodes.firstNotNullOfOrNull { barcode ->
            barcode.rawValue?.takeIf { it.isNotBlank() }
        }
    }

    // 调用方在返回后会立即回收位图，因此这里必须等 ML Kit 任务真正结束再恢复。
    suspend fun decodeBitmap(bitmap: Bitmap): String? =
        suspendCancellableCoroutine { continuation ->
            val scanner = createScanner()
            val task = runCatching {
                scanner.process(InputImage.fromBitmap(bitmap, 0))
            }.getOrElse {
                scanner.close()
                continuation.resume(null)
                return@suspendCancellableCoroutine
            }
            task.addOnSuccessListener { barcodes ->
                continuation.resume(extractRawValue(barcodes))
            }.addOnFailureListener {
                continuation.resume(null)
            }.addOnCompleteListener {
                scanner.close()
            }
        }
}
