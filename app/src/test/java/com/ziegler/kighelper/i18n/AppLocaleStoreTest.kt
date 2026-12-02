package com.ziegler.kighelper.i18n

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppLocaleStoreTest {

    @Test
    fun normalizesSimplifiedChineseTags() {
        assertEquals("zh-CN", AppLocaleStore.normalizeTag("zh"))
        assertEquals("zh-CN", AppLocaleStore.normalizeTag("zh-CN"))
        assertEquals("zh-CN", AppLocaleStore.normalizeTag("zh-Hans-CN"))
        assertEquals("zh-CN", AppLocaleStore.normalizeTag("zh_SG"))
    }

    @Test
    fun normalizesTraditionalChineseTags() {
        assertEquals("zh-TW", AppLocaleStore.normalizeTag("zh-TW"))
        assertEquals("zh-TW", AppLocaleStore.normalizeTag("zh-Hant"))
        assertEquals("zh-TW", AppLocaleStore.normalizeTag("zh-HK"))
        assertEquals("zh-TW", AppLocaleStore.normalizeTag("zh-Hant-MO"))
    }

    @Test
    fun normalizesEnglishAndJapanese() {
        assertEquals("en", AppLocaleStore.normalizeTag("en-US"))
        assertEquals("ja", AppLocaleStore.normalizeTag("ja-JP"))
    }

    @Test
    fun unsupportedAndSystemTagsMeanFollowSystem() {
        assertNull(AppLocaleStore.normalizeTag(null))
        assertNull(AppLocaleStore.normalizeTag(""))
        assertNull(AppLocaleStore.normalizeTag("system"))
        assertNull(AppLocaleStore.normalizeTag("fr-FR"))
    }
}
