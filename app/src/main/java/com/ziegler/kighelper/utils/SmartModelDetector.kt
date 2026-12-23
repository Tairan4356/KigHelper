package com.ziegler.kighelper.utils

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.File

/**
 * 基于文件魔数与目录结构指纹的零配置 TTS 模型识别器。
 *
 * 支持自动识别：
 * - Sherpa-ONNX VITS / MeloTTS / Aishell3
 * - Sherpa-ONNX Piper、原始 HuggingFace Piper (`.onnx` + `.onnx.json`)、以及 `.kigvpk`
 * - Sherpa-ONNX Kokoro
 * - Sherpa-ONNX Matcha (acoustic + vocoder)
 * - Sherpa-ONNX Kitten
 *
 * 对于 `.pth` / `.ckpt` / `.safetensors` 等 PyTorch 训练权重或无法识别的包，统一判定为不支持。
 */
object SmartModelDetector {

    enum class ArchiveKind {
        ZIP, TAR, TAR_GZ, TAR_BZ2, NONE
    }

    enum class DetectionFailure {
        UNSUPPORTED_CHECKPOINT, MISSING_ONNX, MISSING_VOCODER, UNRECOGNIZED_FORMAT
    }

    data class DetectedModelPackage(
        val format: OfflineVoiceModelFormat,
        val displayName: String,
        val modelFile: File? = null,
        val vocoderFile: File? = null,
        val voicesFile: File? = null,
        val tokensFile: File? = null,
        val lexiconFiles: List<File> = emptyList(),
        val piperConfigFile: File? = null,
        val dictFile: File? = null,
        val dictDir: File? = null,
        val espeakDir: File? = null,
        val needsEspeak: Boolean = false,
        val needsPiperPatch: Boolean = false,
        val speakerCount: Int = 1,
        val languageTag: String? = null,
        val supportedLanguages: List<String> = listOfNotNull(languageTag),
        val supportsCodeSwitching: Boolean = false,
        val failure: DetectionFailure? = null
    ) {
        val isSupported: Boolean
            get() = failure == null && format != OfflineVoiceModelFormat.UNSUPPORTED
    }

    /**
     * 优先按文件头魔数检测压缩格式，再回退到扩展名判断。
     * `.kigvpk` 本质上是 ZIP 归档，通过魔数可自动无感识别。
     */
    fun detectArchiveKind(fileName: String, headerBytes: ByteArray): ArchiveKind {
        if (headerBytes.size >= 4) {
            val b0 = headerBytes[0].toInt() and 0xFF
            val b1 = headerBytes[1].toInt() and 0xFF
            val b2 = headerBytes[2].toInt() and 0xFF
            val b3 = headerBytes[3].toInt() and 0xFF
            if (b0 == 0x50 && b1 == 0x4B && (b2 == 0x03 || b2 == 0x05 || b2 == 0x07) && (b3 == 0x04 || b3 == 0x06 || b3 == 0x08)) {
                return ArchiveKind.ZIP
            }
        }
        if (headerBytes.size >= 2) {
            val b0 = headerBytes[0].toInt() and 0xFF
            val b1 = headerBytes[1].toInt() and 0xFF
            if (b0 == 0x1F && b1 == 0x8B) return ArchiveKind.TAR_GZ
        }
        if (headerBytes.size >= 3) {
            val b0 = headerBytes[0].toInt() and 0xFF
            val b1 = headerBytes[1].toInt() and 0xFF
            val b2 = headerBytes[2].toInt() and 0xFF
            if (b0 == 0x42 && b1 == 0x5A && b2 == 0x68) return ArchiveKind.TAR_BZ2
        }
        if (headerBytes.size >= 263) {
            val magic = String(headerBytes, 257, 5, Charsets.US_ASCII)
            if (magic == "ustar") return ArchiveKind.TAR
        }

        val normalized = fileName.substringBefore('?').lowercase()
        return when {
            normalized.endsWith(".zip") || normalized.endsWith(".kigvpk") -> ArchiveKind.ZIP
            normalized.endsWith(".tar") -> ArchiveKind.TAR
            normalized.endsWith(".tar.gz") || normalized.endsWith(".tgz") -> ArchiveKind.TAR_GZ
            normalized.endsWith(".tar.bz2") || normalized.endsWith(".tbz2") -> ArchiveKind.TAR_BZ2
            else -> ArchiveKind.NONE
        }
    }

    /**
     * 扫描解压目录或本地目录，自动识别模型格式与所有组件文件路径。
     * 若 `forcedFormat` 非空（用户在高级选项中手动指定），按指定格式解析文件布局。
     */
    fun detectPackage(
        rootDir: File, displayNameHint: String = "", forcedFormat: OfflineVoiceModelFormat? = null
    ): DetectedModelPackage {
        val allFiles =
            rootDir.walkTopDown().filter { it.isFile && !isJunkFile(it, rootDir) }.toList()
        val allDirs =
            rootDir.walkTopDown().filter { it.isDirectory && !isJunkFile(it, rootDir) }.toList()

        val resolvedDisplayName = resolveDisplayName(displayNameHint, allFiles)
        val onnxFiles = allFiles.filter { it.extension.equals("onnx", ignoreCase = true) }

        if (onnxFiles.isEmpty()) {
            val hasCheckpoint = allFiles.any { isUnsupportedCheckpointFile(it.name) }
            return DetectedModelPackage(
                format = OfflineVoiceModelFormat.UNSUPPORTED,
                displayName = resolvedDisplayName,
                failure = if (hasCheckpoint) {
                    DetectionFailure.UNSUPPORTED_CHECKPOINT
                } else {
                    DetectionFailure.MISSING_ONNX
                }
            )
        }

        // 读取每个 .onnx 的 metadata_props（跳过 graph 权重，每个文件 <1ms）
        val metadataByOnnx: Map<File, Map<String, String>> = onnxFiles.associateWith {
            OnnxMetadataPatcher.readMetadata(it)
        }

        val voicesFile = findVoicesFile(allFiles)
        val tokensFile = allFiles.firstOrNull { it.name.equals("tokens.txt", ignoreCase = true) }
        val lexiconFiles = allFiles.filter {
            it.name.startsWith("lexicon", ignoreCase = true) && it.extension.equals(
                "txt", ignoreCase = true
            )
        }.sortedBy { it.name.lowercase() }
        val piperConfigFile = findPiperConfigFile(allFiles)
        val dictFile = findPhonemizerDictFile(allFiles)
        val dictDir = allDirs.firstOrNull { it.name.equals("dict", ignoreCase = true) }
        val espeakDir = allDirs.firstOrNull {
            it.name.equals("espeak-ng-data", ignoreCase = true) && isValidEspeakDataDir(it)
        }

        val packageHintText = buildString {
            append(displayNameHint.lowercase()).append(' ')
            allFiles.forEach { append(it.name.lowercase()).append(' ') }
            allDirs.forEach { append(it.name.lowercase()).append(' ') }
        }

        val detectedFormat = forcedFormat?.takeIf {
            it != OfflineVoiceModelFormat.UNSUPPORTED && it != OfflineVoiceModelFormat.KIGVPK
        } ?: inferFormat(
            onnxFiles = onnxFiles,
            metadataByOnnx = metadataByOnnx,
            voicesFile = voicesFile,
            tokensFile = tokensFile,
            lexiconFiles = lexiconFiles,
            piperConfigFile = piperConfigFile,
            dictFile = dictFile,
            dictDir = dictDir,
            espeakDir = espeakDir,
            allFiles = allFiles,
            packageHintText = packageHintText
        )

        if (detectedFormat == OfflineVoiceModelFormat.UNSUPPORTED) {
            return DetectedModelPackage(
                format = OfflineVoiceModelFormat.UNSUPPORTED,
                displayName = resolvedDisplayName,
                failure = DetectionFailure.UNRECOGNIZED_FORMAT
            )
        }

        return when (detectedFormat) {
            OfflineVoiceModelFormat.MATCHA -> buildMatchaPackage(
                displayName = resolvedDisplayName,
                onnxFiles = onnxFiles,
                metadataByOnnx = metadataByOnnx,
                tokensFile = tokensFile,
                lexiconFiles = lexiconFiles,
                dictDir = dictDir,
                espeakDir = espeakDir,
                allFiles = allFiles,
                packageHintText = packageHintText
            )

            OfflineVoiceModelFormat.KITTEN -> buildVoiceEmbeddingPackage(
                format = OfflineVoiceModelFormat.KITTEN,
                displayName = resolvedDisplayName,
                onnxFiles = onnxFiles,
                metadataByOnnx = metadataByOnnx,
                voicesFile = voicesFile,
                tokensFile = tokensFile,
                lexiconFiles = emptyList(),
                dictDir = null,
                espeakDir = espeakDir,
                allFiles = allFiles,
                packageHintText = packageHintText
            )

            OfflineVoiceModelFormat.KOKORO -> buildVoiceEmbeddingPackage(
                format = OfflineVoiceModelFormat.KOKORO,
                displayName = resolvedDisplayName,
                onnxFiles = onnxFiles,
                metadataByOnnx = metadataByOnnx,
                voicesFile = voicesFile,
                tokensFile = tokensFile,
                lexiconFiles = lexiconFiles,
                dictDir = dictDir,
                espeakDir = espeakDir,
                allFiles = allFiles,
                packageHintText = packageHintText
            )

            OfflineVoiceModelFormat.PIPER, OfflineVoiceModelFormat.KIGVPK -> buildPiperPackage(
                displayName = resolvedDisplayName,
                onnxFiles = onnxFiles,
                metadataByOnnx = metadataByOnnx,
                tokensFile = tokensFile,
                lexiconFiles = lexiconFiles,
                piperConfigFile = piperConfigFile,
                dictFile = dictFile,
                dictDir = dictDir,
                espeakDir = espeakDir,
                allFiles = allFiles,
                packageHintText = packageHintText
            )

            OfflineVoiceModelFormat.VITS -> buildVitsPackage(
                displayName = resolvedDisplayName,
                onnxFiles = onnxFiles,
                metadataByOnnx = metadataByOnnx,
                tokensFile = tokensFile,
                lexiconFiles = lexiconFiles,
                dictDir = dictDir,
                espeakDir = espeakDir,
                allFiles = allFiles,
                packageHintText = packageHintText
            )

            OfflineVoiceModelFormat.UNSUPPORTED -> DetectedModelPackage(
                format = OfflineVoiceModelFormat.UNSUPPORTED,
                displayName = resolvedDisplayName,
                failure = DetectionFailure.UNRECOGNIZED_FORMAT
            )
        }
    }

    fun isValidEspeakDataDir(dir: File): Boolean {
        return dir.isDirectory && File(dir, "phontab").isFile && File(
            dir, "phondata"
        ).isFile && File(dir, "phonindex").isFile
    }

    private fun inferFormat(
        onnxFiles: List<File>,
        metadataByOnnx: Map<File, Map<String, String>>,
        voicesFile: File?,
        tokensFile: File?,
        lexiconFiles: List<File>,
        piperConfigFile: File?,
        dictFile: File?,
        dictDir: File?,
        espeakDir: File?,
        allFiles: List<File>,
        packageHintText: String
    ): OfflineVoiceModelFormat {
        // 1. Matcha：同时含声学模型 + 声码器 (vocos / hifigan)，或 ONNX metadata 明确标记 matcha
        val hasMatchaMetadata = metadataByOnnx.values.any { meta ->
            meta["model_type"]?.contains("matcha", ignoreCase = true) == true
        }
        val (acoustic, vocoder) = splitMatchaOnnxFiles(onnxFiles, metadataByOnnx)
        if (hasMatchaMetadata || (acoustic != null && vocoder != null)) {
            return OfflineVoiceModelFormat.MATCHA
        }

        // 2. Kitten：含 voices.bin 且名称/元数据指向 kitten
        val hasKittenMetadata = metadataByOnnx.values.any { meta ->
            meta["model_type"]?.contains("kitten", ignoreCase = true) == true
        }
        if (hasKittenMetadata || (voicesFile != null && "kitten" in packageHintText)) {
            return OfflineVoiceModelFormat.KITTEN
        }

        // 3. Kokoro：含 voices.bin / voices.* 或元数据/名称指向 kokoro
        val hasKokoroMetadata = metadataByOnnx.values.any { meta ->
            meta["model_type"]?.contains("kokoro", ignoreCase = true) == true
        }
        if (hasKokoroMetadata || voicesFile != null || "kokoro" in packageHintText) {
            return OfflineVoiceModelFormat.KOKORO
        }

        // 4. 原始 Piper / KIGVPK（含 .onnx.json / phoneme_id_map / manifest piper-onnx）
        val manifestHint = readManifestFormatHint(allFiles)
        if (piperConfigFile != null || manifestHint == OfflineVoiceModelFormat.PIPER || manifestHint == OfflineVoiceModelFormat.KIGVPK) {
            return OfflineVoiceModelFormat.PIPER
        }

        // 5. 已转换的 sherpa-onnx Piper 模型（ONNX metadata comment 含 piper）
        val hasPiperMetadata = metadataByOnnx.values.any { meta ->
            meta["comment"]?.contains("piper", ignoreCase = true) == true
        }
        if (hasPiperMetadata) {
            return OfflineVoiceModelFormat.PIPER
        }

        // 6. 普通 VITS / MeloTTS / Aishell3（含 tokens.txt + lexicon / dict / vits metadata）
        val hasVitsMetadata = metadataByOnnx.values.any { meta ->
            meta["model_type"]?.contains("vits", ignoreCase = true) == true
        }
        if (tokensFile != null && (lexiconFiles.isNotEmpty() || dictDir != null || hasVitsMetadata)) {
            if (lexiconFiles.isEmpty() && dictDir == null && (espeakDir != null || "piper" in packageHintText)) {
                return OfflineVoiceModelFormat.PIPER
            }
            return OfflineVoiceModelFormat.VITS
        }

        // 7. 含 tokens.txt + espeak-ng-data 或名称含 piper
        if (tokensFile != null && (espeakDir != null || "piper" in packageHintText)) {
            return OfflineVoiceModelFormat.PIPER
        }

        // 8. 回退 manifest 声明
        if (manifestHint != null && manifestHint != OfflineVoiceModelFormat.UNSUPPORTED) {
            return manifestHint
        }

        // 9. 无任何已知 TTS 前端信号，统一拒绝为不支持
        return OfflineVoiceModelFormat.UNSUPPORTED
    }

    private fun buildMatchaPackage(
        displayName: String,
        onnxFiles: List<File>,
        metadataByOnnx: Map<File, Map<String, String>>,
        tokensFile: File?,
        lexiconFiles: List<File>,
        dictDir: File?,
        espeakDir: File?,
        allFiles: List<File>,
        packageHintText: String
    ): DetectedModelPackage {
        val (acoustic, vocoder) = splitMatchaOnnxFiles(onnxFiles, metadataByOnnx)
        if (acoustic == null || vocoder == null) {
            return DetectedModelPackage(
                format = OfflineVoiceModelFormat.MATCHA,
                displayName = displayName,
                modelFile = acoustic ?: selectPrimaryOnnx(onnxFiles),
                vocoderFile = vocoder,
                tokensFile = tokensFile,
                lexiconFiles = lexiconFiles,
                dictDir = dictDir,
                espeakDir = espeakDir,
                failure = DetectionFailure.MISSING_VOCODER
            )
        }
        val meta = metadataByOnnx[acoustic].orEmpty()
        val hasEspeakFlag = meta["has_espeak"]
        val needsEspeak = when {
            hasEspeakFlag == "1" -> true
            hasEspeakFlag == "0" -> false
            espeakDir != null -> true
            lexiconFiles.isEmpty() -> true
            else -> false
        }
        val speakerCount = meta["n_speakers"]?.toIntOrNull()?.coerceAtLeast(1) ?: 1
        val supportedLanguages =
            inferSupportedLanguages(meta, allFiles, lexiconFiles, packageHintText)
        val languageTag = supportedLanguages.firstOrNull()
        val supportsCodeSwitching = hasCodeSwitchingSignal(supportedLanguages, packageHintText)
        return DetectedModelPackage(
            format = OfflineVoiceModelFormat.MATCHA,
            displayName = displayName,
            modelFile = acoustic,
            vocoderFile = vocoder,
            tokensFile = tokensFile,
            lexiconFiles = lexiconFiles,
            dictDir = dictDir,
            espeakDir = espeakDir,
            needsEspeak = needsEspeak,
            speakerCount = speakerCount,
            languageTag = languageTag,
            supportedLanguages = supportedLanguages,
            supportsCodeSwitching = supportsCodeSwitching
        )
    }

    private fun buildVoiceEmbeddingPackage(
        format: OfflineVoiceModelFormat,
        displayName: String,
        onnxFiles: List<File>,
        metadataByOnnx: Map<File, Map<String, String>>,
        voicesFile: File?,
        tokensFile: File?,
        lexiconFiles: List<File>,
        dictDir: File?,
        espeakDir: File?,
        allFiles: List<File>,
        packageHintText: String
    ): DetectedModelPackage {
        val modelFile = selectPrimaryOnnx(onnxFiles)
        val meta = modelFile?.let { metadataByOnnx[it] }.orEmpty()
        val speakerCount = meta["n_speakers"]?.toIntOrNull()?.coerceAtLeast(1)
            ?: estimateSpeakerCountFromPackageText(format, packageHintText)
        val supportedLanguages =
            inferSupportedLanguages(meta, allFiles, lexiconFiles, packageHintText)
        val languageTag = supportedLanguages.firstOrNull()
        val supportsCodeSwitching = hasCodeSwitchingSignal(supportedLanguages, packageHintText)
        return DetectedModelPackage(
            format = format,
            displayName = displayName,
            modelFile = modelFile,
            voicesFile = voicesFile,
            tokensFile = tokensFile,
            lexiconFiles = lexiconFiles,
            dictDir = dictDir,
            espeakDir = espeakDir,
            needsEspeak = true,
            speakerCount = speakerCount,
            languageTag = languageTag,
            supportedLanguages = supportedLanguages,
            supportsCodeSwitching = supportsCodeSwitching
        )
    }

    private fun buildPiperPackage(
        displayName: String,
        onnxFiles: List<File>,
        metadataByOnnx: Map<File, Map<String, String>>,
        tokensFile: File?,
        lexiconFiles: List<File>,
        piperConfigFile: File?,
        dictFile: File?,
        dictDir: File?,
        espeakDir: File?,
        allFiles: List<File>,
        packageHintText: String
    ): DetectedModelPackage {
        val modelFile = selectPrimaryOnnx(onnxFiles)
        val meta = modelFile?.let { metadataByOnnx[it] }.orEmpty()
        val piperConfig = piperConfigFile?.let { OnnxMetadataPatcher.parsePiperConfig(it) }
        val hasDictFile = dictFile != null && dictFile.isFile && dictFile.length() > 0L

        val needsEspeak = when {
            piperConfig != null -> !piperConfig.phonemeType.equals(
                "text", ignoreCase = true
            ) || !hasDictFile

            meta["has_espeak"] == "0" -> false
            meta["has_espeak"] == "1" -> true
            lexiconFiles.isNotEmpty() && espeakDir == null -> false
            else -> true
        }
        val speakerCount =
            piperConfig?.numSpeakers ?: meta["n_speakers"]?.toIntOrNull()?.coerceAtLeast(1) ?: 1
        val languageTag = piperConfig?.let {
            OnnxMetadataPatcher.normalizeLanguageTag(it.languageCode.ifBlank { it.espeakVoice })
        } ?: inferLanguageTag(meta, allFiles, packageHintText)
        val supportedLanguages = listOfNotNull(languageTag).ifEmpty {
            inferSupportedLanguages(meta, allFiles, lexiconFiles, packageHintText)
        }
        val supportsCodeSwitching = hasCodeSwitchingSignal(supportedLanguages, packageHintText)

        return DetectedModelPackage(
            format = OfflineVoiceModelFormat.PIPER,
            displayName = displayName,
            modelFile = modelFile,
            tokensFile = tokensFile,
            lexiconFiles = lexiconFiles,
            piperConfigFile = piperConfigFile,
            dictFile = dictFile,
            dictDir = dictDir,
            espeakDir = espeakDir,
            needsEspeak = needsEspeak,
            needsPiperPatch = piperConfig != null,
            speakerCount = speakerCount.coerceAtLeast(1),
            languageTag = languageTag ?: supportedLanguages.firstOrNull(),
            supportedLanguages = supportedLanguages,
            supportsCodeSwitching = supportsCodeSwitching
        )
    }

    private fun buildVitsPackage(
        displayName: String,
        onnxFiles: List<File>,
        metadataByOnnx: Map<File, Map<String, String>>,
        tokensFile: File?,
        lexiconFiles: List<File>,
        dictDir: File?,
        espeakDir: File?,
        allFiles: List<File>,
        packageHintText: String
    ): DetectedModelPackage {
        val modelFile = selectPrimaryOnnx(onnxFiles)
        val meta = modelFile?.let { metadataByOnnx[it] }.orEmpty()
        val speakerCount = meta["n_speakers"]?.toIntOrNull()?.coerceAtLeast(1) ?: 1
        val supportedLanguages =
            inferSupportedLanguages(meta, allFiles, lexiconFiles, packageHintText)
        val languageTag = supportedLanguages.firstOrNull()
        val supportsCodeSwitching = hasCodeSwitchingSignal(supportedLanguages, packageHintText)
        val needsEspeak = meta["has_espeak"] == "1" || (lexiconFiles.isEmpty() && espeakDir != null)
        return DetectedModelPackage(
            format = OfflineVoiceModelFormat.VITS,
            displayName = displayName,
            modelFile = modelFile,
            tokensFile = tokensFile,
            lexiconFiles = lexiconFiles,
            dictDir = dictDir,
            espeakDir = espeakDir,
            needsEspeak = needsEspeak,
            speakerCount = speakerCount,
            languageTag = languageTag,
            supportedLanguages = supportedLanguages,
            supportsCodeSwitching = supportsCodeSwitching
        )
    }

    private fun splitMatchaOnnxFiles(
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

    private fun isVocoderOnnx(file: File, meta: Map<String, String>): Boolean {
        val name = file.name.lowercase()
        val modelType = meta["model_type"].orEmpty().lowercase()
        return "vocos" in name || "hifigan" in name || "vocoder" in name || "vocos" in modelType || "hifigan" in modelType || "vocoder" in modelType
    }

    private fun selectPrimaryOnnx(onnxFiles: List<File>): File? {
        if (onnxFiles.isEmpty()) return null
        val nonVoice = onnxFiles.filterNot { it.name.contains("voice", ignoreCase = true) }
            .ifEmpty { onnxFiles }
        return nonVoice.firstOrNull { it.name.equals("model.onnx", ignoreCase = true) }
            ?: nonVoice.firstOrNull { it.name.contains(".int8.onnx", ignoreCase = true) }
            ?: nonVoice.firstOrNull { it.name.contains(".fp16.onnx", ignoreCase = true) }
            ?: nonVoice.maxByOrNull { it.length() }
    }

    private fun findVoicesFile(files: List<File>): File? {
        return files.firstOrNull { it.name.equals("voices.bin", ignoreCase = true) }
            ?: files.firstOrNull {
                val name = it.name.lowercase()
                name == "voices.onnx" || name.startsWith("voices.") || (name.contains("voice") && (name.endsWith(
                    ".bin"
                ) || name.endsWith(".npy")))
            }
    }

    private fun findPiperConfigFile(files: List<File>): File? {
        return files.firstOrNull { it.name.endsWith(".onnx.json", ignoreCase = true) }
            ?: files.firstOrNull {
                it.name.equals("config.json", ignoreCase = true) && it.readTextPrefix()
                    .contains("phoneme_id_map")
            }
    }

    private fun findPhonemizerDictFile(files: List<File>): File? {
        return files.firstOrNull { it.name.equals("phonemizer.dict", ignoreCase = true) }
            ?: files.firstOrNull {
                it.name.endsWith(".dict", ignoreCase = true) && !it.name.contains(
                    "user", ignoreCase = true
                )
            }
    }

    private fun readManifestFormatHint(files: List<File>): OfflineVoiceModelFormat? {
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

    private fun resolveDisplayName(displayNameHint: String, files: List<File>): String {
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
                it.extension.equals(
                    "onnx", ignoreCase = true
                )
            }?.nameWithoutExtension?.trim().orEmpty()
        }
    }

    private fun estimateSpeakerCountFromPackageText(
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

    private fun inferSupportedLanguages(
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
                        OnnxMetadataPatcher.normalizeLanguageTag(elem.asString)
                            ?.let { result.add(it) }
                    }
                }
        }

        if (result.isEmpty()) {
            inferLanguageTag(onnxMetadata, files, packageHintText)?.let { result.add(it) }
        }
        return result.toList()
    }

    private fun hasCodeSwitchingSignal(
        supportedLanguages: List<String>, packageHintText: String
    ): Boolean {
        val buckets = supportedLanguages.mapNotNull { canonicalLanguageBucket(it) }.toSet()
        return ("zh" in buckets && "en" in buckets) || "zh_en" in packageHintText || "zh-en" in packageHintText || "multi-lang" in packageHintText
    }

    private fun inferLanguageTag(
        onnxMetadata: Map<String, String>, files: List<File>, packageHintText: String
    ): String? {
        OnnxMetadataPatcher.normalizeLanguageTag(onnxMetadata["voice"])?.let { return it }
        OnnxMetadataPatcher.normalizeLanguageTag(onnxMetadata["language"])?.let { return it }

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

    private fun isUnsupportedCheckpointFile(fileName: String): Boolean {
        val lower = fileName.lowercase()
        return lower.endsWith(".pth") || lower.endsWith(".ckpt") || lower.endsWith(".safetensors") || (lower.endsWith(
            ".pt"
        ) && !lower.contains("voice"))
    }

    private fun isJunkFile(file: File, rootDir: File): Boolean {
        val relPath =
            runCatching { file.relativeTo(rootDir).invariantSeparatorsPath }.getOrDefault(file.name)
        return relPath.split('/').any { segment ->
            segment == "__MACOSX" || segment.startsWith("._") || segment == ".DS_Store"
        }
    }

    private fun JsonObject.findLanguageTag(): String? {
        LANGUAGE_FIELDS.forEach { field ->
            val element = get(field) ?: return@forEach
            if (element.isJsonPrimitive) {
                OnnxMetadataPatcher.normalizeLanguageTag(element.asString)?.let { return it }
            }
            if (element.isJsonObject) {
                val nested = element.asJsonObject
                LANGUAGE_NESTED_FIELDS.forEach { nestedField ->
                    nested.optionalString(nestedField)?.let {
                        OnnxMetadataPatcher.normalizeLanguageTag(it)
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
