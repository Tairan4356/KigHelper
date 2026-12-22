package com.ziegler.kighelper.utils

import org.junit.Assert.assertEquals
import org.junit.Test

class UpdateManagerTest {

    @Test
    fun parsesSingleLanguageUpdateFile() {
        val config = UpdateManager.parseUpdateConfig(
            """
            {
              "versionCode": 12,
              "versionName": "1.4.1",
              "updateContent": "1. Added zoom controls\n2. Reduced app size",
              "downloadUrl": "https://example.com/update"
            }
            """.trimIndent()
        )

        assertEquals(12, config.versionCode)
        assertEquals("1.4.1", config.versionName)
        assertEquals("1. Added zoom controls\n2. Reduced app size", config.updateContent)
        assertEquals("https://example.com/update", config.downloadUrl)
    }

    @Test
    fun missingOrBlankContentReturnsEmpty() {
        val missing = UpdateManager.parseUpdateConfig(
            """
            {
              "versionCode": 12,
              "versionName": "1.4.1",
              "downloadUrl": "https://example.com/update"
            }
            """.trimIndent()
        )
        val blank = UpdateManager.parseUpdateConfig(
            """
            {
              "versionCode": 12,
              "versionName": "1.4.1",
              "updateContent": "   ",
              "downloadUrl": "https://example.com/update"
            }
            """.trimIndent()
        )

        assertEquals("", missing.updateContent)
        assertEquals("", blank.updateContent)
    }

    @Test
    fun nonStringContentReturnsEmpty() {
        val config = UpdateManager.parseUpdateConfig(
            """
            {
              "versionCode": 12,
              "versionName": "1.4.1",
              "updateContent": {
                "en": "English notes"
              },
              "downloadUrl": "https://example.com/update"
            }
            """.trimIndent()
        )

        assertEquals("", config.updateContent)
    }

    @Test
    fun updateFileForLanguageFollowsCurrentAppLanguage() {
        assertEquals("update/en.json", UpdateManager.updateFileForLanguage("en"))
        assertEquals("update.json", UpdateManager.updateFileForLanguage("zh-CN"))
        assertEquals("update/zh-TW.json", UpdateManager.updateFileForLanguage("zh-HK"))
        assertEquals("update/zh-TW.json", UpdateManager.updateFileForLanguage("zh-Hant"))
        assertEquals("update/ja.json", UpdateManager.updateFileForLanguage("ja-JP"))
        assertEquals("update/en.json", UpdateManager.updateFileForLanguage("fr"))
        assertEquals("update/en.json", UpdateManager.updateFileForLanguage(null))
        assertEquals("update/en.json", UpdateManager.updateFileForLanguage(""))
    }
}
