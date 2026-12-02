package com.ziegler.kighelper.i18n

import android.content.Context
import com.google.gson.Gson

/** 某个语言当前的翻译来源。 */
enum class TranslationQuality {
    HUMAN, MACHINE
}

/**
 * 语言选择器展示所需的静态信息。
 *
 * 语言名称不放进 Android 字符串资源，避免“中文名被当前界面语言翻译”的问题。
 */
data class AppLanguageOption(
    val tag: String,
    val nativeName: String,
    val englishName: String,
    val flagEmoji: String?,
    val badge: String?,
    val quality: TranslationQuality,
    val isSource: Boolean = false
)

private data class LanguageManifest(
    val schemaVersion: Int = 1, val languages: List<LanguageEntry> = emptyList()
)

private data class LanguageEntry(
    val tag: String = "",
    val resourceQualifier: String? = null,
    val nativeName: String = "",
    val englishName: String = "",
    val flagEmoji: String? = null,
    val badge: String? = null,
    val quality: String = "machine",
    val isSource: Boolean = false,
    val contributors: List<String> = emptyList(),
    val reviewers: List<String> = emptyList()
)

object LanguageCatalog {
    private const val ASSET_PATH = "i18n/languages.json"

    @Volatile
    private var cachedOptions: List<AppLanguageOption>? = null

    fun options(context: Context): List<AppLanguageOption> {
        cachedOptions?.let { return it }
        return synchronized(this) {
            cachedOptions ?: loadOptions(context.applicationContext).also { cachedOptions = it }
        }
    }

    /** 返回 null 表示“跟随系统”。 */
    fun optionForTag(context: Context, tag: String?): AppLanguageOption? {
        val normalized = AppLocaleStore.normalizeTag(tag) ?: return null
        return options(context).firstOrNull { it.tag == normalized }
    }

    fun systemOption(context: Context): AppLanguageOption {
        return optionForTag(context, AppLocaleStore.systemLanguageTag(context)) ?: optionForTag(
            context,
            AppLocaleStore.DEFAULT_LANGUAGE_TAG
        ) ?: options(context).first()
    }

    private fun loadOptions(context: Context): List<AppLanguageOption> {
        val parsed = runCatching {
            val json = context.assets.open(ASSET_PATH).bufferedReader(Charsets.UTF_8).use {
                it.readText()
            }
            Gson().fromJson(json, LanguageManifest::class.java)
        }.getOrNull()

        val options = parsed?.languages.orEmpty().mapNotNull { entry ->
                val tag = AppLocaleStore.normalizeTag(entry.tag) ?: return@mapNotNull null
                AppLanguageOption(
                    tag = tag,
                    nativeName = entry.nativeName.ifBlank { tag },
                    englishName = entry.englishName.ifBlank { tag },
                    flagEmoji = entry.flagEmoji?.takeIf { it.isNotBlank() },
                    badge = entry.badge?.takeIf { it.isNotBlank() },
                    quality = entry.quality.toQuality(),
                    isSource = entry.isSource
                )
            }.distinctBy { it.tag }

        return options.ifEmpty { fallbackOptions }
    }

    private fun String.toQuality(): TranslationQuality {
        return if (equals("human", ignoreCase = true)) {
            TranslationQuality.HUMAN
        } else {
            TranslationQuality.MACHINE
        }
    }

    private val fallbackOptions = listOf(
        AppLanguageOption(
            tag = "en",
            nativeName = "English",
            englishName = "English",
            flagEmoji = null,
            badge = "EN",
            quality = TranslationQuality.MACHINE
        ), AppLanguageOption(
            tag = "zh-CN",
            nativeName = "简体中文",
            englishName = "Simplified Chinese",
            flagEmoji = "🇨🇳",
            badge = null,
            quality = TranslationQuality.HUMAN,
            isSource = true
        ), AppLanguageOption(
            tag = "zh-TW",
            nativeName = "繁體中文",
            englishName = "Traditional Chinese",
            flagEmoji = "🇹🇼",
            badge = null,
            quality = TranslationQuality.MACHINE
        ), AppLanguageOption(
            tag = "ja",
            nativeName = "日本語",
            englishName = "Japanese",
            flagEmoji = "🇯🇵",
            badge = null,
            quality = TranslationQuality.MACHINE
        )
    )
}
