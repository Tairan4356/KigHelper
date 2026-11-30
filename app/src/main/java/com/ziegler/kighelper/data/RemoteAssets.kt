package com.ziegler.kighelper.data

/**
 * 在线资源根地址。
 *
 * 需要部署的对象：
 * - `font_catalog.json`
 * - `checksums.json`
 * - `tts/espeak-ng-data.zip`
 * - `fonts/<fontId>/<fileName>`
 */
object RemoteAssets {
    const val BASE_URL = "https://pub-fc45081aab3248cc968e5bc809830dd8.r2.dev/"

    val isConfigured: Boolean
        get() = BASE_URL.isNotBlank()

    val fontCatalogUrl: String?
        get() = baseUrl()?.let { "$it/font_catalog.json" }

    val checksumsUrl: String?
        get() = baseUrl()?.let { "$it/checksums.json" }

    val onnxEngineManifestUrl: String?
        get() = baseUrl()?.let { "$it/onnx_engine.json" }

    val espeakDataUrl: String?
        get() = baseUrl()?.let { "$it/tts/espeak-ng-data.zip" }

    private fun baseUrl(): String? {
        return BASE_URL.trim().takeIf { it.isNotBlank() }?.trimEnd('/')
    }
}
