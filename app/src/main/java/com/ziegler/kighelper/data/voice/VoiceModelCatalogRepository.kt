package com.ziegler.kighelper.data.voice

import android.content.Context
import android.util.Log
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.ziegler.kighelper.R
import com.ziegler.kighelper.data.RemoteAssets
import com.ziegler.kighelper.utils.voice.OfflineVoiceModelFormat
import com.ziegler.kighelper.utils.voice.OfflineVoiceModelManager
import com.ziegler.kighelper.utils.voice.OfflineVoiceModelPack
import com.ziegler.kighelper.utils.voice.RemoteVoiceModelCatalogEntry
import com.ziegler.kighelper.utils.voice.SpeakerMeta
import com.ziegler.kighelper.utils.voice.defaultRequiredFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * 端侧 TTS 在线模型目录仓库（完全由远端 Cloudflare R2 `tts/model_catalog.json` 驱动）。
 *
 * - 支持在线动态拉取与本地 JSON 缓存（默认 6 小时有效，可手动强制刷新）；
 * - 不内置硬编码模型清单，本地无缓存时返回空列表并由界面引导刷新。
 */
object VoiceModelCatalogRepository {
    private const val TAG = "VoiceModelCatalogRepo"
    private const val CACHE_FILE_NAME = "tts_model_catalog_cache.json"
    private const val CACHE_TTL_MS = 6L * 60L * 60L * 1000L

    private val lock = Any()
    private val httpClient by lazy {
        OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS).build()
    }

    @Volatile
    private var memoryCache: List<RemoteVoiceModelCatalogEntry>? = null

    @Volatile
    private var lastFetchAtMs: Long = 0L

    fun getCachedCatalog(context: Context): List<RemoteVoiceModelCatalogEntry> {
        memoryCache?.let { return it }
        synchronized(lock) {
            memoryCache?.let { return it }
            val cacheFile = File(context.applicationContext.filesDir, CACHE_FILE_NAME)
            val cached = if (cacheFile.isFile && cacheFile.length() > 0L) {
                runCatching {
                    parseCatalogJson(cacheFile.readText(Charsets.UTF_8))
                }.getOrDefault(emptyList())
            } else {
                emptyList()
            }
            memoryCache = cached
            return cached
        }
    }

    suspend fun refreshCatalog(
        context: Context, force: Boolean = false
    ): Result<List<RemoteVoiceModelCatalogEntry>> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (!force && lastFetchAtMs > 0L && now - lastFetchAtMs < CACHE_TTL_MS) {
            return@withContext Result.success(getCachedCatalog(context))
        }
        val url = RemoteAssets.ttsModelCatalogUrl
            ?: return@withContext Result.failure(IOException("Remote catalog URL is not configured"))

        try {
            val request = Request.Builder().url(url).header("Accept", "application/json")
                .header("Cache-Control", "no-cache").build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("model_catalog.json HTTP ${response.code}")
                }
                val json = response.body.string()
                val parsed = parseCatalogJson(json)
                if (parsed.isEmpty()) {
                    throw IOException("model_catalog.json contains no supported models")
                }
                val cacheFile = File(context.applicationContext.filesDir, CACHE_FILE_NAME)
                val tempFile = File(context.applicationContext.filesDir, "$CACHE_FILE_NAME.tmp")
                tempFile.writeText(json, Charsets.UTF_8)
                if (!tempFile.renameTo(cacheFile)) {
                    tempFile.copyTo(cacheFile, overwrite = true)
                    tempFile.delete()
                }
                synchronized(lock) {
                    memoryCache = parsed
                    lastFetchAtMs = System.currentTimeMillis()
                }
                OfflineVoiceModelManager.invalidateCache()
                Result.success(parsed)
            }
        } catch (error: Exception) {
            Log.w(TAG, "刷新在线 TTS 模型目录失败", error)
            Result.failure(error)
        }
    }

    fun clearMemoryCache() {
        synchronized(lock) {
            memoryCache = null
            lastFetchAtMs = 0L
        }
    }

    /**
     * 解析 `tts/model_catalog.json`。支持相对 R2 路径（`archivePath`）与绝对链接（`archiveUrl`），
     * 并自动跳过无法识别或不支持的格式条目。
     */
    internal fun parseCatalogJson(
        json: String, baseUrlOverride: String? = RemoteAssets.BASE_URL
    ): List<RemoteVoiceModelCatalogEntry> {
        val root = runCatching { JsonParser.parseString(json) }.getOrNull()
            ?.takeIf { it.isJsonObject }?.asJsonObject ?: return emptyList()
        val modelsArray = root.getAsJsonArray("models") ?: return emptyList()

        return modelsArray.mapNotNull { elem ->
            val obj = elem.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            parseEntry(obj, baseUrlOverride)
        }
    }

    private fun parseEntry(
        obj: JsonObject, baseUrlOverride: String?
    ): RemoteVoiceModelCatalogEntry? {
        val id = obj.stringField("id") ?: return null
        val name = obj.stringField("name") ?: id
        val format = parseFormat(obj.stringField("format")) ?: return null
        val archivePath = obj.stringField("archivePath")
        val rawArchiveUrl = obj.stringField("archiveUrl") ?: archivePath
        val resolvedArchiveUrl = rawArchiveUrl?.let { RemoteAssets.resolveUrl(it, baseUrlOverride) }
        val mirrorUrls = buildList {
            obj.stringField("mirrorUrl")?.let { add(it) }
            obj.stringListField("mirrorUrls").forEach { add(it) }
        }.distinct()
        val sourceUrl =
            obj.stringField("sourceUrl") ?: mirrorUrls.firstOrNull() ?: resolvedArchiveUrl
            ?: return null

        val localizedNames = obj.stringMapField("localizedNames")
        val localizedDescriptions = obj.stringMapField("localizedDescriptions")
        val description = obj.stringField("description").orEmpty()
        val supportedLanguages = obj.stringListField("supportedLanguages").ifEmpty {
            listOfNotNull(obj.stringField("languageTag"))
        }
        val languageTag = obj.stringField("languageTag") ?: supportedLanguages.firstOrNull()
        val supportsCodeSwitching =
            obj.booleanField("supportsCodeSwitching") ?: (supportedLanguages.any {
                it.startsWith(
                    "zh", ignoreCase = true
                )
            } && supportedLanguages.any { it.startsWith("en", ignoreCase = true) })
        val speakerCount = (obj.intField("speakerCount") ?: 1).coerceAtLeast(1)
        val defaultSpeakerId = (obj.intField("defaultSpeakerId") ?: 0).coerceIn(0, speakerCount - 1)
        val speakers = parseSpeakers(obj.get("speakers"))
        val requiredFiles =
            obj.stringListField("requiredFiles").filterNot { it == "espeak-ng-data" }
                .ifEmpty { format.defaultRequiredFiles() }
        val sizeBytes = obj.longField("sizeBytes")?.takeIf { it > 0L }
        val sha256 = obj.stringField("sha256")
        val checksumKey = obj.stringField("checksumKey") ?: archivePath?.trimStart('/')
        val licenseName = obj.stringField("licenseName") ?: "Apache-2.0"
        val licenseUrl = obj.stringField("licenseUrl")
        val sourceName = obj.stringField("sourceName") ?: "k2-fsa / sherpa-onnx"
        val recommended = obj.booleanField("recommended") ?: false

        val pack = OfflineVoiceModelPack(
            id = id,
            name = name,
            directoryName = obj.stringField("directoryName") ?: id,
            description = description,
            descriptionRes = if (description.isBlank() && localizedDescriptions.isEmpty()) {
                R.string.voice_model_catalog_description
            } else {
                null
            },
            requiredFiles = requiredFiles,
            format = format,
            speakerCount = speakerCount,
            defaultSpeakerId = defaultSpeakerId,
            usesJieba = false,
            languageTag = languageTag,
            supportedLanguages = supportedLanguages,
            supportsCodeSwitching = supportsCodeSwitching,
            speakers = speakers,
            localizedNames = localizedNames,
            localizedDescriptions = localizedDescriptions
        )

        return RemoteVoiceModelCatalogEntry(
            pack = pack,
            licenseName = licenseName,
            licenseUrl = licenseUrl,
            sourceName = sourceName,
            sourceUrl = sourceUrl,
            archiveUrl = resolvedArchiveUrl,
            mirrorUrls = mirrorUrls,
            sizeBytes = sizeBytes,
            sha256 = sha256,
            checksumKey = checksumKey,
            recommended = recommended
        )
    }

    private fun parseFormat(raw: String?): OfflineVoiceModelFormat? {
        return when (raw?.trim()?.lowercase()) {
            "vits" -> OfflineVoiceModelFormat.VITS
            "piper" -> OfflineVoiceModelFormat.PIPER
            "kokoro" -> OfflineVoiceModelFormat.KOKORO
            "matcha" -> OfflineVoiceModelFormat.MATCHA
            "kitten" -> OfflineVoiceModelFormat.KITTEN
            else -> null
        }
    }

    private fun parseSpeakers(element: JsonElement?): List<SpeakerMeta> {
        val array = element?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
        return array.mapNotNull { item ->
            val obj = item.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val id = obj.intField("id") ?: return@mapNotNull null
            val name = obj.stringField("name") ?: return@mapNotNull null
            SpeakerMeta(
                id = id,
                name = name,
                languageTag = obj.stringField("languageTag"),
                tags = obj.stringListField("tags")
            )
        }
    }

    private fun JsonObject.stringField(name: String): String? {
        return get(name)?.takeIf { it.isJsonPrimitive }?.asString?.trim()
            ?.takeIf { it.isNotEmpty() }
    }

    private fun JsonObject.intField(name: String): Int? {
        return get(name)?.takeIf { it.isJsonPrimitive }
            ?.let { runCatching { it.asInt }.getOrNull() }
    }

    private fun JsonObject.longField(name: String): Long? {
        return get(name)?.takeIf { it.isJsonPrimitive }
            ?.let { runCatching { it.asLong }.getOrNull() }
    }

    private fun JsonObject.booleanField(name: String): Boolean? {
        return get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean
    }

    private fun JsonObject.stringListField(name: String): List<String> {
        val arr = get(name)?.takeIf { it.isJsonArray }?.asJsonArray ?: return emptyList()
        return arr.mapNotNull { elem ->
            elem.takeIf { it.isJsonPrimitive }?.asString?.trim()?.takeIf { it.isNotEmpty() }
        }.distinct()
    }

    private fun JsonObject.stringMapField(name: String): Map<String, String> {
        val obj = get(name)?.takeIf { it.isJsonObject }?.asJsonObject ?: return emptyMap()
        return buildMap {
            obj.entrySet().forEach { (k, v) ->
                val value = v.takeIf { it.isJsonPrimitive }?.asString?.trim()
                if (k.isNotBlank() && !value.isNullOrEmpty()) {
                    put(k.trim(), value)
                }
            }
        }
    }
}
