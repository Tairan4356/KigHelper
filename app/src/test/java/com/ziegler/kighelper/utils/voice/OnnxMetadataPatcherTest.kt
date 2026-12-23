package com.ziegler.kighelper.utils.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File

class OnnxMetadataPatcherTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun appendAndReadMetadataAreIdempotentAndSkipLargeGraphField() {
        val onnxFile = createFakeOnnxFile("sample.onnx", graphPayloadBytes = 4096)
        assertTrue(OnnxMetadataPatcher.isLikelyValidOnnx(onnxFile))
        assertTrue(OnnxMetadataPatcher.readMetadata(onnxFile).isEmpty())

        val firstPatchCount = OnnxMetadataPatcher.appendMetadata(
            onnxFile, linkedMapOf(
                "model_type" to "vits",
                "comment" to "piper",
                "sample_rate" to "22050",
                "has_espeak" to "1",
                "voice" to "en-us"
            )
        )
        assertEquals(5, firstPatchCount)

        val readBack = OnnxMetadataPatcher.readMetadata(onnxFile)
        assertEquals("vits", readBack["model_type"])
        assertEquals("piper", readBack["comment"])
        assertEquals("22050", readBack["sample_rate"])
        assertEquals("1", readBack["has_espeak"])
        assertEquals("en-us", readBack["voice"])

        // 再次调用应跳过已有键，仅追加缺失键
        val sizeBefore = onnxFile.length()
        val secondPatchCount = OnnxMetadataPatcher.appendMetadata(
            onnxFile, linkedMapOf(
                "model_type" to "vits", "n_speakers" to "4"
            )
        )
        assertEquals(1, secondPatchCount)
        assertTrue(onnxFile.length() > sizeBefore)
        assertEquals("4", OnnxMetadataPatcher.readMetadata(onnxFile)["n_speakers"])

        // 全部存在时应为 0（幂等）
        assertEquals(0, OnnxMetadataPatcher.appendMetadata(onnxFile, mapOf("n_speakers" to "4")))
    }

    @Test
    fun isLikelyValidOnnxRejectsZipAndPickleHeaders() {
        val zipFake = File(tempFolder.root, "fake.onnx").apply {
            writeBytes(byteArrayOf(0x50, 0x4B, 0x03, 0x04) + ByteArray(32))
        }
        assertFalse(OnnxMetadataPatcher.isLikelyValidOnnx(zipFake))

        val pickleFake = File(tempFolder.root, "pickle.onnx").apply {
            writeBytes(byteArrayOf(0x80.toByte(), 0x04, 0x95.toByte(), 0x00) + ByteArray(32))
        }
        assertFalse(OnnxMetadataPatcher.isLikelyValidOnnx(pickleFake))
    }

    @Test
    fun preparePiperPackagePatchesMetadataAndGeneratesTokensForEspeakModel() {
        val dir = tempFolder.newFolder("piper_en")
        val onnxFile = createFakeOnnxFileIn(dir, "model.onnx")
        val configFile = File(dir, "model.onnx.json").apply {
            writeText(
                """
                {
                  "audio": { "sample_rate": 22050 },
                  "espeak": { "voice": "en-us" },
                  "language": { "code": "en_US", "name_english": "English" },
                  "num_speakers": 2,
                  "phoneme_type": "espeak",
                  "inference": { "noise_scale": 0.667, "length_scale": 1.0, "noise_w": 0.8 },
                  "phoneme_id_map": {
                    "_": [0],
                    "^": [1],
                    "$": [2],
                    " ": [3],
                    "a": [14],
                    "b": [15]
                  }
                }
                """.trimIndent(), Charsets.UTF_8
            )
        }

        val result = PiperPackagePreparer.preparePiperPackage(onnxFile, configFile, dir)
        assertNotNull(result)
        assertTrue(result!!.usesEspeak)
        assertEquals(22050, result.sampleRate)
        assertEquals(2, result.numSpeakers)
        assertEquals("en", result.languageTag)
        assertEquals(6, result.generatedTokenCount)
        assertEquals(0, result.generatedLexiconCount)

        val meta = OnnxMetadataPatcher.readMetadata(onnxFile)
        assertEquals("piper", meta["comment"])
        assertEquals("1", meta["has_espeak"])
        assertEquals("en-us", meta["voice"])
        assertEquals("2", meta["n_speakers"])

        val tokensLines = File(dir, "tokens.txt").readLines(Charsets.UTF_8)
        assertEquals(listOf("_ 0", "^ 1", "$ 2", "  3", "a 14", "b 15"), tokensLines)
    }

    @Test
    fun preparePiperPackageGeneratesLexiconForDictBasedKigvpk() {
        val dir = tempFolder.newFolder("kigvpk_zh")
        val onnxFile = createFakeOnnxFileIn(dir, "model.onnx")
        val configFile = File(dir, "model.onnx.json").apply {
            writeText(
                """
                {
                  "audio": { "sample_rate": 22050 },
                  "language": { "code": "zh_CN", "name_english": "Chinese" },
                  "phoneme_type": "text",
                  "phoneme_map": { "p1": ["a", "b"] },
                  "phoneme_id_map": {
                    "_": [0],
                    "^": [1],
                    "$": [2],
                    "a": [3],
                    "b": [4]
                  }
                }
                """.trimIndent(), Charsets.UTF_8
            )
        }
        val dictFile = File(dir, "phonemizer.dict").apply {
            writeText("你 p1\n好 a b\n", Charsets.UTF_8)
        }

        val result = PiperPackagePreparer.preparePiperPackage(onnxFile, configFile, dir, dictFile)
        assertNotNull(result)
        assertFalse(result!!.usesEspeak)
        assertEquals("zh-CN", result.languageTag)
        assertEquals(2, result.generatedLexiconCount)

        val meta = OnnxMetadataPatcher.readMetadata(onnxFile)
        assertEquals("0", meta["has_espeak"])
        assertEquals("1", meta["add_blank"])
        assertEquals("1", meta["use_eos_bos"])
        assertEquals("0", meta["pad_id"])
        assertEquals("1", meta["bos_id"])
        assertEquals("2", meta["eos_id"])

        val lexiconLines = File(dir, "lexicon.txt").readLines(Charsets.UTF_8)
        assertEquals(listOf("你 a b", "好 a b"), lexiconLines)
    }

    private fun createFakeOnnxFile(name: String, graphPayloadBytes: Int = 128): File =
        createFakeOnnxFileIn(tempFolder.root, name, graphPayloadBytes)

    private fun createFakeOnnxFileIn(dir: File, name: String, graphPayloadBytes: Int = 128): File {
        val out = ByteArrayOutputStream()
        // field 1 (ir_version, varint) = 8 -> tag 0x08, val 0x08
        out.write(0x08)
        out.write(0x08)
        // field 7 (graph, length-delimited) -> tag (7 << 3) | 2 = 0x3A
        out.write(0x3A)
        writeVarint(out, graphPayloadBytes.toLong())
        out.write(ByteArray(graphPayloadBytes) { 0x42 })
        return File(dir, name).apply { writeBytes(out.toByteArray()) }
    }

    private fun writeVarint(out: ByteArrayOutputStream, value: Long) {
        var v = value
        while (true) {
            if ((v and 0x7FL.inv()) == 0L) {
                out.write(v.toInt())
                return
            }
            out.write((v.toInt() and 0x7F) or 0x80)
            v = v ushr 7
        }
    }
}
