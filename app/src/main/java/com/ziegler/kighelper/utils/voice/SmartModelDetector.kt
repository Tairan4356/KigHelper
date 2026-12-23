package com.ziegler.kighelper.utils.voice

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
        val allFiles = rootDir.walkTopDown()
            .filter { it.isFile && !ModelPackageHeuristics.isJunkFile(it, rootDir) }.toList()
        val allDirs = rootDir.walkTopDown()
            .filter { it.isDirectory && !ModelPackageHeuristics.isJunkFile(it, rootDir) }.toList()

        val resolvedDisplayName =
            ModelPackageHeuristics.resolveDisplayName(displayNameHint, allFiles)
        val onnxFiles = allFiles.filter { it.extension.equals("onnx", ignoreCase = true) }

        if (onnxFiles.isEmpty()) {
            val hasCheckpoint =
                allFiles.any { ModelPackageHeuristics.isUnsupportedCheckpointFile(it.name) }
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

        val voicesFile = ModelPackageHeuristics.findVoicesFile(allFiles)
        val tokensFile = allFiles.firstOrNull { it.name.equals("tokens.txt", ignoreCase = true) }
        val lexiconFiles = allFiles.filter {
            it.name.startsWith("lexicon", ignoreCase = true) && it.extension.equals(
                "txt", ignoreCase = true
            )
        }.sortedBy { it.name.lowercase() }
        val piperConfigFile = ModelPackageHeuristics.findPiperConfigFile(allFiles)
        val dictFile = ModelPackageHeuristics.findPhonemizerDictFile(allFiles)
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
        dictDir: File?,
        espeakDir: File?,
        allFiles: List<File>,
        packageHintText: String
    ): OfflineVoiceModelFormat {
        // 1. Matcha：同时含声学模型 + 声码器 (vocos / hifigan)，或 ONNX metadata 明确标记 matcha
        val hasMatchaMetadata = metadataByOnnx.values.any { meta ->
            meta["model_type"]?.contains("matcha", ignoreCase = true) == true
        }
        val (acoustic, vocoder) = ModelPackageHeuristics.splitMatchaOnnxFiles(
            onnxFiles, metadataByOnnx
        )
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
        val manifestHint = ModelPackageHeuristics.readManifestFormatHint(allFiles)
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
        val (acoustic, vocoder) = ModelPackageHeuristics.splitMatchaOnnxFiles(
            onnxFiles, metadataByOnnx
        )
        if (acoustic == null || vocoder == null) {
            return DetectedModelPackage(
                format = OfflineVoiceModelFormat.MATCHA,
                displayName = displayName,
                modelFile = acoustic ?: ModelPackageHeuristics.selectPrimaryOnnx(onnxFiles),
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
        val supportedLanguages = ModelPackageHeuristics.inferSupportedLanguages(
            meta, allFiles, lexiconFiles, packageHintText
        )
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
            languageTag = supportedLanguages.firstOrNull(),
            supportedLanguages = supportedLanguages,
            supportsCodeSwitching = ModelPackageHeuristics.hasCodeSwitchingSignal(
                supportedLanguages, packageHintText
            )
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
        val modelFile = ModelPackageHeuristics.selectPrimaryOnnx(onnxFiles)
        val meta = modelFile?.let { metadataByOnnx[it] }.orEmpty()
        val speakerCount = meta["n_speakers"]?.toIntOrNull()?.coerceAtLeast(1)
            ?: ModelPackageHeuristics.estimateSpeakerCountFromPackageText(format, packageHintText)
        val supportedLanguages = ModelPackageHeuristics.inferSupportedLanguages(
            meta, allFiles, lexiconFiles, packageHintText
        )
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
            languageTag = supportedLanguages.firstOrNull(),
            supportedLanguages = supportedLanguages,
            supportsCodeSwitching = ModelPackageHeuristics.hasCodeSwitchingSignal(
                supportedLanguages, packageHintText
            )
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
        val modelFile = ModelPackageHeuristics.selectPrimaryOnnx(onnxFiles)
        val meta = modelFile?.let { metadataByOnnx[it] }.orEmpty()
        val piperConfig = piperConfigFile?.let { PiperPackagePreparer.parsePiperConfig(it) }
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
            PiperPackagePreparer.normalizeLanguageTag(it.languageCode.ifBlank { it.espeakVoice })
        } ?: ModelPackageHeuristics.inferLanguageTag(meta, allFiles, packageHintText)
        val supportedLanguages = listOfNotNull(languageTag).ifEmpty {
            ModelPackageHeuristics.inferSupportedLanguages(
                meta, allFiles, lexiconFiles, packageHintText
            )
        }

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
            supportsCodeSwitching = ModelPackageHeuristics.hasCodeSwitchingSignal(
                supportedLanguages, packageHintText
            )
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
        val modelFile = ModelPackageHeuristics.selectPrimaryOnnx(onnxFiles)
        val meta = modelFile?.let { metadataByOnnx[it] }.orEmpty()
        val speakerCount = meta["n_speakers"]?.toIntOrNull()?.coerceAtLeast(1) ?: 1
        val supportedLanguages = ModelPackageHeuristics.inferSupportedLanguages(
            meta, allFiles, lexiconFiles, packageHintText
        )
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
            languageTag = supportedLanguages.firstOrNull(),
            supportedLanguages = supportedLanguages,
            supportsCodeSwitching = ModelPackageHeuristics.hasCodeSwitchingSignal(
                supportedLanguages, packageHintText
            )
        )
    }
}
