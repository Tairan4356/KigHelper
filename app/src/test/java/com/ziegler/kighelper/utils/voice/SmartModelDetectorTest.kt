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

class SmartModelDetectorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun detectArchiveKindUsesMagicBytesFirst() {
        val zipMagic = byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x14, 0x00)
        assertEquals(
            SmartModelDetector.ArchiveKind.ZIP,
            SmartModelDetector.detectArchiveKind("voice.kigvpk", zipMagic)
        )
        assertEquals(
            SmartModelDetector.ArchiveKind.ZIP,
            SmartModelDetector.detectArchiveKind("unknown_no_ext", zipMagic)
        )

        val bz2Magic = byteArrayOf(0x42, 0x5A, 0x68, 0x39)
        assertEquals(
            SmartModelDetector.ArchiveKind.TAR_BZ2,
            SmartModelDetector.detectArchiveKind("download", bz2Magic)
        )

        val gzMagic = byteArrayOf(0x1F, 0x8B.toByte(), 0x08, 0x00)
        assertEquals(
            SmartModelDetector.ArchiveKind.TAR_GZ,
            SmartModelDetector.detectArchiveKind("download", gzMagic)
        )
    }

    @Test
    fun detectPackageIdentifiesRawHuggingFacePiper() {
        val dir = tempFolder.newFolder("hf_piper")
        writeFakeOnnx(File(dir, "en_US-amy-medium.onnx"))
        File(dir, "en_US-amy-medium.onnx.json").writeText(
            """
            {
              "audio": { "sample_rate": 22050 },
              "espeak": { "voice": "en-us" },
              "num_speakers": 1,
              "phoneme_type": "espeak",
              "phoneme_id_map": { "_": [0], "^": [1], "$": [2], "a": [14] }
            }
            """.trimIndent(), Charsets.UTF_8
        )

        val detected = SmartModelDetector.detectPackage(dir, "en_US-amy-medium.onnx")
        assertTrue(detected.isSupported)
        assertEquals(OfflineVoiceModelFormat.PIPER, detected.format)
        assertTrue(detected.needsPiperPatch)
        assertTrue(detected.needsEspeak)
        assertEquals("en", detected.languageTag)
        assertEquals("en_US-amy-medium.onnx", detected.modelFile?.name)
    }

    @Test
    fun detectPackageIdentifiesMatchaWithVocoder() {
        val dir = tempFolder.newFolder("matcha_zh")
        writeFakeOnnx(File(dir, "model-steps-3.onnx"))
        writeFakeOnnx(File(dir, "vocos-22khz-univ.onnx"))
        File(dir, "tokens.txt").writeText("a 0\n", Charsets.UTF_8)
        File(dir, "lexicon.txt").writeText("你好 ni3 hao3\n", Charsets.UTF_8)

        val detected = SmartModelDetector.detectPackage(dir, "matcha-icefall-zh-baker.tar.bz2")
        assertTrue(detected.isSupported)
        assertEquals(OfflineVoiceModelFormat.MATCHA, detected.format)
        assertEquals("model-steps-3.onnx", detected.modelFile?.name)
        assertEquals("vocos-22khz-univ.onnx", detected.vocoderFile?.name)
        assertFalse(detected.needsEspeak)
        assertEquals("zh-CN", detected.languageTag)
    }

    @Test
    fun detectPackageDistinguishesKittenFromKokoro() {
        val kittenDir = tempFolder.newFolder("kitten_nano")
        writeFakeOnnx(File(kittenDir, "model.fp16.onnx"))
        File(kittenDir, "voices.bin").writeBytes(ByteArray(32))
        File(kittenDir, "tokens.txt").writeText("a 0\n", Charsets.UTF_8)

        val kitten = SmartModelDetector.detectPackage(kittenDir, "kitten-nano-en-v0_1-fp16.tar.bz2")
        assertTrue(kitten.isSupported)
        assertEquals(OfflineVoiceModelFormat.KITTEN, kitten.format)
        assertTrue(kitten.needsEspeak)
        assertNotNull(kitten.voicesFile)

        val kokoroDir = tempFolder.newFolder("kokoro_multi")
        writeFakeOnnx(File(kokoroDir, "model.int8.onnx"))
        File(kokoroDir, "voices.bin").writeBytes(ByteArray(32))
        File(kokoroDir, "tokens.txt").writeText("a 0\n", Charsets.UTF_8)

        val kokoro =
            SmartModelDetector.detectPackage(kokoroDir, "kokoro-int8-multi-lang-v1_1.tar.bz2")
        assertTrue(kokoro.isSupported)
        assertEquals(OfflineVoiceModelFormat.KOKORO, kokoro.format)
        assertEquals(103, kokoro.speakerCount)
    }

    @Test
    fun detectPackageRejectsPyTorchCheckpoints() {
        val dir = tempFolder.newFolder("gpt_sovits_fischl")
        File(dir, "fischl_e15.pth").writeBytes(ByteArray(64))
        File(dir, "fischl_s1.ckpt").writeBytes(ByteArray(64))

        val detected = SmartModelDetector.detectPackage(dir, "菲谢尔_ZH.zip")
        assertFalse(detected.isSupported)
        assertEquals(OfflineVoiceModelFormat.UNSUPPORTED, detected.format)
        assertEquals(SmartModelDetector.DetectionFailure.UNSUPPORTED_CHECKPOINT, detected.failure)
    }

    @Test
    fun detectPackageIgnoresMacOsJunkFiles() {
        val dir = tempFolder.newFolder("vits_macos")
        val macosDir = File(dir, "__MACOSX").apply { mkdirs() }
        File(macosDir, "._model.onnx").writeBytes(ByteArray(16))
        writeFakeOnnx(File(dir, "model.onnx"))
        File(dir, "tokens.txt").writeText("a 0\n", Charsets.UTF_8)
        File(dir, "lexicon.txt").writeText("你 n i\n", Charsets.UTF_8)

        val detected = SmartModelDetector.detectPackage(dir, "vits-zh.zip")
        assertTrue(detected.isSupported)
        assertEquals(OfflineVoiceModelFormat.VITS, detected.format)
        assertEquals(File(dir, "model.onnx"), detected.modelFile)
    }

    private fun writeFakeOnnx(file: File) {
        val out = ByteArrayOutputStream()
        out.write(0x08)
        out.write(0x08)
        out.write(0x3A)
        out.write(0x10)
        out.write(ByteArray(16) { 0x11 })
        file.writeBytes(out.toByteArray())
    }
}
