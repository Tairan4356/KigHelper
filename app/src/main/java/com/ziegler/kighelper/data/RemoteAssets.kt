package com.ziegler.kighelper.data

/**
 * 在线资源根地址。
 *
 * 需要部署的对象：
 * - `font_catalog.json`
 * - `checksums.json`
 * - `tts/espeak-ng-data.zip`
 * - `tts/model_catalog.json`
 * - `tts/models/<archiveName>`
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

    val espeakDataUrl: String?
        get() = baseUrl()?.let { "$it/tts/espeak-ng-data.zip" }

    val ttsModelCatalogUrl: String?
        get() = baseUrl()?.let { "$it/tts/model_catalog.json" }

    fun resolveUrl(pathOrUrl: String, baseUrlOverride: String? = BASE_URL): String? {
        val trimmed = pathOrUrl.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("https://", ignoreCase = true) || trimmed.startsWith(
                "http://",
                ignoreCase = true
            )
        ) {
            return trimmed
        }
        val base = baseUrlOverride?.trim()?.takeIf { it.isNotBlank() }?.trimEnd('/') ?: return null
        return "$base/${trimmed.trimStart('/')}"
    }

    private fun baseUrl(): String? {
        return BASE_URL.trim().takeIf { it.isNotBlank() }?.trimEnd('/')
    }
}
