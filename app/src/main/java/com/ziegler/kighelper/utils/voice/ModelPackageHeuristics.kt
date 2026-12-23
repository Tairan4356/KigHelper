package com.ziegler.kighelper.utils.voice

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.File

/**
 * 模型包元数据启发式推断、语言标签识别与垃圾文件过滤工具。
 */
internal object ModelPackageHeuristics {

    fun splitMatchaOnnxFiles(
        onnxFiles: List<File>, metadataByOnnx: Map<File, Map<String, String>>
    ): Pair<File?, File?> {
        if (onnxFiles.size < 2) {
            val single = onnxFiles.firstOrNull()
            return if (single != null && isVocoderOnnx(single, metadataByOnnx[single].orEmpty())) {
                null to single
            } else {
                single to null
            }
        }
        val vocoder = onnxFiles.firstOrNull { isVocoderOnnx(it, metadataByOnnx[it].orEmpty()) }
        val remaining = onnxFiles.filterNot { it == vocoder }
        val acoustic = remaining.firstOrNull {
            val metaType = metadataByOnnx[it]?.get("model_type").orEmpty().lowercase()
            val name = it.name.lowercase()
            "matcha" in metaType || "matcha" in name || "model-steps" in name || "acoustic" in name
        } ?: selectPrimaryOnnx(remaining)
        return acoustic to vocoder
    }

    fun selectPrimaryOnnx(onnxFiles: List<File>): File? {
        if (onnxFiles.isEmpty()) return null
        val nonVoice = onnxFiles.filterNot { it.name.contains("voice", ignoreCase = true) }
            .ifEmpty { onnxFiles }
        return nonVoice.firstOrNull { it.name.equals("model.onnx", ignoreCase = true) }
            ?: nonVoice.firstOrNull { it.name.contains(".int8.onnx", ignoreCase = true) }
            ?: nonVoice.firstOrNull { it.name.contains(".fp16.onnx", ignoreCase = true) }
            ?: nonVoice.maxByOrNull { it.length() }
    }

    fun findVoicesFile(files: List<File>): File? {
        return files.firstOrNull { it.name.equals("voices.bin", ignoreCase = true) }
            ?: files.firstOrNull {
                val name = it.name.lowercase()
                name == "voices.onnx" || name.startsWith("voices.") || (name.contains("voice") && (name.endsWith(
                    ".bin"
                ) || name.endsWith(".npy")))
            }
    }

    fun findPiperConfigFile(files: List<File>): File? {
        return files.firstOrNull { it.name.endsWith(".onnx.json", ignoreCase = true) }
            ?: files.firstOrNull {
                it.name.equals("config.json", ignoreCase = true) && it.readTextPrefix()
                    .contains("phoneme_id_map")
            }
    }

    fun findPhonemizerDictFile(files: List<File>): File? {
        return files.firstOrNull { it.name.equals("phonemizer.dict", ignoreCase = true) }
            ?: files.firstOrNull {
                it.name.endsWith(".dict", ignoreCase = true) && !it.name.contains(
                    "user", ignoreCase = true
                )
            }
    }

    fun readManifestFormatHint(files: List<File>): OfflineVoiceModelFormat? {
        files.filter { it.name.equals("manifest.json", ignoreCase = true) }
            .forEach { manifestFile ->
                val json = runCatching {
                    JsonParser.parseString(manifestFile.readText(Charsets.UTF_8)).asJsonObject
                }.getOrNull() ?: return@forEach
                val signals = buildList {
                    listOf("engine", "format", "type", "model_type", "backend").forEach { key ->
                        json.optionalString(key)?.let { add(it) }
                    }
                    json.optionalObject("files")?.entrySet()?.forEach { entry ->
                        add(entry.key)
                        entry.value.takeIf { it.isJsonPrimitive }?.asString?.let { add(it) }
                    }
                }.joinToString(" ").lowercase()

                when {
                    "matcha" in signals -> return OfflineVoiceModelFormat.MATCHA
                    "kitten" in signals -> return OfflineVoiceModelFormat.KITTEN
                    "kokoro" in signals -> return OfflineVoiceModelFormat.KOKORO
                    "piper-onnx" in signals || "kigvpk" in signals || "piper" in signals -> {
                        return OfflineVoiceModelFormat.PIPER
                    }

                    "vits" in signals -> return OfflineVoiceModelFormat.VITS
                }
            }
        return null
    }

    fun resolveDisplayName(displayNameHint: String, files: List<File>): String {
        listOf("voicepack.json", "manifest.json").forEach { fileName ->
            val file =
                files.firstOrNull { it.name.equals(fileName, ignoreCase = true) } ?: return@forEach
            val name = runCatching {
                JsonParser.parseString(file.readText(Charsets.UTF_8)).asJsonObject.optionalString("name")
            }.getOrNull()
            if (!name.isNullOrBlank()) return name.trim()
        }
        val cleaned =
            displayNameHint.removeSuffix(".tar.bz2").removeSuffix(".tar.gz").removeSuffix(".tbz2")
                .removeSuffix(".tgz").removeSuffix(".kigvpk").removeSuffix(".zip")
                .removeSuffix(".tar").removeSuffix(".onnx.json").removeSuffix(".onnx").trim()
        return cleaned.ifEmpty {
            files.firstOrNull {
                it.extension.equals("onnx", ignoreCase = true)
            }?.nameWithoutExtension?.trim().orEmpty()
        }
    }

    fun estimateSpeakerCountFromPackageText(
        format: OfflineVoiceModelFormat, packageText: String
    ): Int {
        return when (format) {
            OfflineVoiceModelFormat.KOKORO -> when {
                "zh-en-v1_1" in packageText || "zh-en-v1.1" in packageText -> 103
                "multi-lang-v1_1" in packageText || "multi-lang-v1.1" in packageText -> 103
                "v1_0" in packageText || "v1.0" in packageText -> 54
                "v0_19" in packageText || "v0.19" in packageText -> 10
                else -> 1
            }

            OfflineVoiceModelFormat.KITTEN -> 8
            else -> 1
        }
    }

    fun inferSupportedLanguages(
        onnxMetadata: Map<String, String>,
        files: List<File>,
        lexiconFiles: List<File>,
        packageHintText: String
    ): List<String> {
        val result = linkedSetOf<String>()

        // 1. 多语言包显式信号（如 kokoro-multi-lang-v1_0 / v1_1、melo-tts-zh_en）
        if ("multi-lang-v1_0" in packageHintText || "multi-lang-v1.0" in packageHintText) {
            result.addAll(listOf("en", "zh-CN", "ja"))
        } else if ("multi-lang-v1_1" in packageHintText || "multi-lang-v1.1" in packageHintText || "zh-en" in packageHintText || "zh_en" in packageHintText) {
            result.addAll(listOf("zh-CN", "en"))
        }

        // 2. 多个语言词典文件（如 lexicon-zh.txt + lexicon-us-en.txt）
        val lexNames = lexiconFiles.map { it.name.lowercase() }
        if (lexNames.any { "zh" in it }) result.add("zh-CN")
        if (lexNames.any { "en" in it }) result.add("en")
        if (lexNames.any { "ja" in it || "jp" in it }) result.add("ja")

        // 3. ONNX metadata / JSON 中的 supportedLanguages 或单语言标记
        files.filter { it.name.lowercase() in LANGUAGE_METADATA_FILES }.forEach { file ->
            val json = runCatching {
                JsonParser.parseString(file.readText(Charsets.UTF_8)).asJsonObject
            }.getOrNull() ?: return@forEach
            json.get("supportedLanguages")
                ?.takeIf { it.isJsonArray }?.asJsonArray?.forEach { elem ->
                    if (elem.isJsonPrimitive) {
                        PiperPackagePreparer.normalizeLanguageTag(elem.asString)
                            ?.let { result.add(it) }
                    }
                }
        }

        if (result.isEmpty()) {
            inferLanguageTag(onnxMetadata, files, packageHintText)?.let { result.add(it) }
        }
        return result.toList()
    }

    fun hasCodeSwitchingSignal(
        supportedLanguages: List<String>, packageHintText: String
    ): Boolean {
        val buckets = supportedLanguages.mapNotNull { canonicalLanguageBucket(it) }.toSet()
        return ("zh" in buckets && "en" in buckets) || "zh_en" in packageHintText || "zh-en" in packageHintText || "multi-lang" in packageHintText
    }

    fun inferLanguageTag(
        onnxMetadata: Map<String, String>, files: List<File>, packageHintText: String
    ): String? {
        PiperPackagePreparer.normalizeLanguageTag(onnxMetadata["voice"])?.let { return it }
        PiperPackagePreparer.normalizeLanguageTag(onnxMetadata["language"])?.let { return it }

        files.filter { it.name.lowercase() in LANGUAGE_METADATA_FILES }.forEach { file ->
            val json = runCatching {
                JsonParser.parseString(file.readText(Charsets.UTF_8)).asJsonObject
            }.getOrNull() ?: return@forEach
            json.findLanguageTag()?.let { return it }
        }

        return when {
            LANGUAGE_TAG_TRADITIONAL.containsMatchIn(packageHintText) -> "zh-TW"
            LANGUAGE_TAG_CHINESE.containsMatchIn(packageHintText) -> "zh-CN"
            LANGUAGE_TAG_JAPANESE.containsMatchIn(packageHintText) -> "ja"
            LANGUAGE_TAG_ENGLISH.containsMatchIn(packageHintText) -> "en"
            else -> null
        }
    }

    fun isUnsupportedCheckpointFile(fileName: String): Boolean {
        val lower = fileName.lowercase()
        return lower.endsWith(".pth") || lower.endsWith(".ckpt") || lower.endsWith(".safetensors") || (lower.endsWith(
            ".pt"
        ) && !lower.contains("voice"))
    }

    fun isJunkFile(file: File, rootDir: File): Boolean {
        val relPath =
            runCatching { file.relativeTo(rootDir).invariantSeparatorsPath }.getOrDefault(file.name)
        return relPath.split('/').any { segment ->
            segment == "__MACOSX" || segment.startsWith("._") || segment == ".DS_Store"
        }
    }

    private fun isVocoderOnnx(file: File, meta: Map<String, String>): Boolean {
        val name = file.name.lowercase()
        val modelType = meta["model_type"].orEmpty().lowercase()
        return "vocos" in name || "hifigan" in name || "vocoder" in name || "vocos" in modelType || "hifigan" in modelType || "vocoder" in modelType
    }

    private fun JsonObject.findLanguageTag(): String? {
        LANGUAGE_FIELDS.forEach { field ->
            val element = get(field) ?: return@forEach
            if (element.isJsonPrimitive) {
                PiperPackagePreparer.normalizeLanguageTag(element.asString)?.let { return it }
            }
            if (element.isJsonObject) {
                val nested = element.asJsonObject
                LANGUAGE_NESTED_FIELDS.forEach { nestedField ->
                    nested.optionalString(nestedField)?.let {
                        PiperPackagePreparer.normalizeLanguageTag(it)
                    }?.let { return it }
                }
            }
        }
        return null
    }

    private fun JsonObject.optionalObject(name: String): JsonObject? =
        get(name)?.takeIf { it.isJsonObject }?.asJsonObject

    private fun JsonObject.optionalString(name: String): String? =
        runCatching { get(name)?.takeIf { it.isJsonPrimitive }?.asString }.getOrNull()

    private fun File.readTextPrefix(maxBytes: Int = 64 * 1024): String {
        return runCatching {
            inputStream().use { input ->
                val buffer = ByteArray(maxBytes)
                val read = input.read(buffer)
                if (read <= 0) "" else String(buffer, 0, read, Charsets.UTF_8)
            }
        }.getOrDefault("")
    }

    private val LANGUAGE_METADATA_FILES = setOf(
        "config.json", "model.onnx.json", "manifest.json", "voicepack.json", "metadata.json"
    )
    private val LANGUAGE_FIELDS = listOf("languageTag", "language_code", "lang", "language")
    private val LANGUAGE_NESTED_FIELDS = listOf("code", "tag", "language")
    private val LANGUAGE_TAG_TRADITIONAL =
        Regex("(^|[-_/\\s])(hant|zh[-_]?(tw|hk|hant))([-_/\\s.]|$)")
    private val LANGUAGE_TAG_CHINESE = Regex("(^|[-_/\\s])(zh|chinese|mandarin|cmn)([-_/\\s.]|$)")
    private val LANGUAGE_TAG_JAPANESE = Regex("(^|[-_/\\s])(ja|jpn|japanese)([-_/\\s.]|$)")
    private val LANGUAGE_TAG_ENGLISH = Regex("(^|[-_/\\s])(en|eng|english)([-_/\\s.]|$)")
}
