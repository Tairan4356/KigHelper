package com.ziegler.kighelper.data.voice

import com.ziegler.kighelper.utils.voice.OfflineVoiceModelFormat
import com.ziegler.kighelper.utils.voice.OfflineVoiceModelManager
import com.ziegler.kighelper.utils.voice.OfflineVoiceModelPack
import com.ziegler.kighelper.utils.voice.OfflineVoiceModelStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class VoiceModelCatalogRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun parseCatalogJsonResolvesRelativePathsAndLocalizedMetadata() {
        val json = """
            {
              "schemaVersion": 1,
              "updatedAt": "2026-12-23",
              "models": [
                {
                  "id": "vits_melo_tts_zh_en",
                  "name": "MeloTTS ZH/EN",
                  "format": "vits",
                  "archivePath": "tts/models/vits-melo-tts-zh_en.tar.bz2",
                  "mirrorUrl": "https://example.com/mirror/melo.tar.bz2",
                  "sizeBytes": 167218472,
                  "sha256": "abc123",
                  "licenseName": "MIT",
                  "sourceName": "k2-fsa / sherpa-onnx",
                  "sourceUrl": "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/vits-melo-tts-zh_en.tar.bz2",
                  "speakerCount": 1,
                  "languageTag": "zh-CN",
                  "supportedLanguages": ["zh-CN", "en"],
                  "supportsCodeSwitching": true,
                  "recommended": true,
                  "localizedNames": {
                    "zh-CN": "MeloTTS 中英混读女声",
                    "en": "MeloTTS Bilingual Female"
                  },
                  "localizedDescriptions": {
                    "zh-CN": "中英文无缝混读",
                    "en": "Seamless ZH/EN code-switching"
                  }
                },
                {
                  "id": "unsupported_format_entry",
                  "name": "Bad Entry",
                  "format": "pth_checkpoint",
                  "archivePath": "tts/models/bad.zip"
                }
              ]
            }
        """.trimIndent()

        val entries = VoiceModelCatalogRepository.parseCatalogJson(
            json = json, baseUrlOverride = "https://cdn.example.com/"
        )

        assertEquals(1, entries.size)
        val entry = entries.first()
        assertEquals("vits_melo_tts_zh_en", entry.pack.id)
        assertEquals(OfflineVoiceModelFormat.VITS, entry.pack.format)
        assertEquals(
            "https://cdn.example.com/tts/models/vits-melo-tts-zh_en.tar.bz2", entry.archiveUrl
        )
        assertEquals("tts/models/vits-melo-tts-zh_en.tar.bz2", entry.checksumKey)
        assertEquals("abc123", entry.sha256)
        assertEquals(167218472L, entry.sizeBytes)
        assertEquals("MIT", entry.licenseName)
        assertTrue(entry.recommended)
        assertTrue(entry.pack.supportsCodeSwitching)
        assertEquals("MeloTTS 中英混读女声", entry.pack.displayNameFor("zh-CN"))
        assertEquals("MeloTTS Bilingual Female", entry.pack.displayNameFor("en-US"))
        assertEquals("中英文无缝混读", entry.pack.descriptionFor("zh-CN"))
    }

    @Test
    fun parseCatalogJsonReturnsEmptyForMalformedJson() {
        assertTrue(VoiceModelCatalogRepository.parseCatalogJson("{not valid json").isEmpty())
        assertTrue(VoiceModelCatalogRepository.parseCatalogJson("{}").isEmpty())
    }

    @Test
    fun duplicateDetectionMatchesIdenticalModelWeightsAndDistinguishesDifferentOnes() {
        val existingDir = File(tempFolder.root, "existing").apply { mkdirs() }
        File(existingDir, "model.onnx").writeBytes(byteArrayOf(1, 2, 3, 4, 5, 6))
        File(existingDir, "voices.bin").writeBytes(byteArrayOf(9, 8, 7))

        val installedStatus = OfflineVoiceModelStatus(
            pack = OfflineVoiceModelPack(
                id = "kitten_existing",
                name = "Kitten Existing",
                directoryName = "existing",
                description = "",
                requiredFiles = listOf("model.onnx", "voices.bin"),
                format = OfflineVoiceModelFormat.KITTEN
            ), directory = existingDir, missingFiles = emptyList()
        )

        val sameDir = File(tempFolder.root, "staged_same").apply { mkdirs() }
        File(sameDir, "model.onnx").writeBytes(byteArrayOf(1, 2, 3, 4, 5, 6))
        File(sameDir, "voices.bin").writeBytes(byteArrayOf(9, 8, 7))

        val diffDir = File(tempFolder.root, "staged_diff").apply { mkdirs() }
        File(diffDir, "model.onnx").writeBytes(byteArrayOf(1, 2, 3, 4, 5, 99))
        File(diffDir, "voices.bin").writeBytes(byteArrayOf(9, 8, 7))

        val matched = OfflineVoiceModelManager.findDuplicateByDirectorySignature(
            sameDir, listOf(installedStatus)
        )
        assertNotNull(matched)
        assertEquals("kitten_existing", matched?.pack?.id)

        val unmatched = OfflineVoiceModelManager.findDuplicateByDirectorySignature(
            diffDir, listOf(installedStatus)
        )
        assertNull(unmatched)
    }
}
