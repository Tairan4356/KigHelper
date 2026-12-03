package com.ziegler.kighelper.i18n

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import androidx.core.content.edit
import java.util.Locale

/**
 * 应用语言的唯一基础设施入口。
 *
 * 该对象不依赖 Hilt，因为 [android.app.Application.attachBaseContext] 和
 * [android.app.Activity.attachBaseContext] 在依赖注入容器建立之前就需要读取语言。
 */
object AppLocaleStore {
    const val SYSTEM_LANGUAGE = "system"
    const val DEFAULT_LANGUAGE_TAG = "en"

    private const val PREFS_NAME = "language_prefs"
    private const val KEY_APP_LANGUAGE = "app_language"

    /** 读取用户持久化的语言；null 表示跟随系统。 */
    fun readStoredTag(context: Context): String? {
        // 该函数会在 Application.attachBaseContext() 阶段调用，此时 applicationContext
        // 尚未建立，必须直接使用传入的 base context。
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return normalizeTag(prefs.getString(KEY_APP_LANGUAGE, null))
    }

    /**
     * 读取当前实际生效的应用语言。
     *
     * Android 13+ 优先读取系统级的 per-app locale，这样用户在系统设置里修改语言后
     * 应用也能正确跟随；老版本使用应用自己的偏好。
     */
    fun readTag(context: Context): String? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val locales = runCatching {
                context.getSystemService(LocaleManager::class.java)?.applicationLocales
            }.getOrNull()
            if (locales != null && !locales.isEmpty) {
                return normalizeTag(locales.get(0).toLanguageTag())
            }
        }
        return readStoredTag(context)
    }

    /**
     * 保存语言并同步 Android 13+ 的系统 per-app locale。
     *
     * 调用方负责在需要时重建 Activity，保证所有资源立即刷新。
     */
    fun setLanguage(context: Context, tag: String?) {
        val normalized = normalizeTag(tag)
        val appContext = context.applicationContext ?: context
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            if (normalized == null) {
                remove(KEY_APP_LANGUAGE)
            } else {
                putString(KEY_APP_LANGUAGE, normalized)
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching {
                val localeManager =
                    appContext.getSystemService(LocaleManager::class.java) ?: return@runCatching
                localeManager.applicationLocales = normalized?.let {
                    LocaleList.forLanguageTags(it)
                } ?: LocaleList.getEmptyLocaleList()
            }
        }
    }

    /** 用当前应用语言包装 Application / Activity 的 base context。 */
    fun wrapContext(base: Context): Context {
        val tag = readTag(base) ?: return base
        return localizedContext(base, tag)
    }

    /**
     * 按当前应用语言创建应用级 Context。
     *
     * 用于通知、ViewModel 等拿不到 Activity Context 的场景，避免 API 28–32
     * 在应用内切换语言后仍从旧的 Application 资源读取文案。
     */
    fun currentLocalizedContext(context: Context): Context {
        val appContext = context.applicationContext ?: context
        return localizedContext(appContext, readTag(appContext))
    }

    /**
     * 强制用指定语言创建 Context。
     *
     * [tag] 为 null 时表示系统语言，而不是“不包装”。欢迎页预览“跟随系统”时需要使用
     * 这个行为，否则会继续沿用当前 Activity 的应用语言覆盖。
     */
    fun localizedContext(base: Context, tag: String?): Context {
        val locale = if (tag == null) {
            LocaleList.getDefault()[0]
        } else {
            val normalized = normalizeTag(tag) ?: return base
            Locale.forLanguageTag(normalized)
        }
        val configuration = Configuration(base.resources.configuration).apply {
            setLocale(locale)
            setLocales(LocaleList(locale))
            setLayoutDirection(locale)
        }
        return base.createConfigurationContext(configuration)
    }

    /** 当前系统语言的受支持标签；不受应用内覆盖影响。 */
    fun systemLanguageTag(context: Context): String {
        val locales = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching {
                context.getSystemService(LocaleManager::class.java)?.systemLocales
            }.getOrNull()
        } else {
            null
        } ?: LocaleList.getDefault()

        if (locales.isEmpty) return DEFAULT_LANGUAGE_TAG
        return normalizeTag(locales.get(0).toLanguageTag()) ?: DEFAULT_LANGUAGE_TAG
    }

    /** 把系统或外部传入的各种中文标签统一到首批支持的语言。 */
    fun normalizeTag(raw: String?): String? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty() || value.equals(SYSTEM_LANGUAGE, ignoreCase = true)) return null

        val locale =
            runCatching { Locale.forLanguageTag(value.replace('_', '-')) }.getOrDefault(Locale.ROOT)
        return when (locale.language.lowercase(Locale.ROOT)) {
            "en" -> "en"
            "ja" -> "ja"
            "zh" -> {
                val traditional =
                    locale.script.equals("Hant", ignoreCase = true) || locale.country.uppercase(
                        Locale.ROOT
                    ) in TRADITIONAL_CHINESE_REGIONS
                if (traditional) "zh-TW" else "zh-CN"
            }

            else -> null
        }
    }

    /**
     * 在设置页、欢迎页切换语言后统一触发重建。
     *
     * 引导页完成时先导航到主页，再延迟重建，避免 Navigation 恢复旧的 onboarding 返回栈。
     */
    fun recreateForLanguage(context: Context, delayMillis: Long = 0L) {
        val activity = context.findActivity() ?: return
        if (delayMillis <= 0L) {
            activity.recreate()
            return
        }
        activity.window?.decorView?.postDelayed({
            if (!activity.isFinishing && !activity.isDestroyed) {
                activity.recreate()
            }
        }, delayMillis)
    }

    private fun Context.findActivity(): Activity? {
        var current: Context? = this
        while (current is ContextWrapper) {
            if (current is Activity) return current
            current = current.baseContext
        }
        return current as? Activity
    }

    private val TRADITIONAL_CHINESE_REGIONS = setOf("TW", "HK", "MO")
}
