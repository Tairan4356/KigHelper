package com.ziegler.kighelper.utils.voice

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.File

/**
 * 原始 HuggingFace Piper / KIGVPK 模型包的端侧就地转换器：
 * 解析 `.onnx.json` 配置、生成 `tokens.txt` / `lexicon.txt`，并委托 [OnnxMetadataPatcher] 补齐 ONNX 元数据。
 */
object PiperPackagePreparer {

    data class PiperModelConfig(
        val sampleRate: Int,
        val numSpeakers: Int,
        val phonemeType: String,
        val espeakVoice: String,
        val languageCode: String,
        val languageName: String,
        val noiseScale: Float,
        val noiseW: Float,
        val lengthScale: Float,
        val phonemeIdMap: Map<String, List<Int>>,
        val phonemeMap: Map<String, List<String>>
    )

    data class PiperPreparationResult(
        val usesEspeak: Boolean,
        val sampleRate: Int,
        val numSpeakers: Int,
        val languageTag: String?,
        val patchedMetadataKeys: Int,
        val generatedTokenCount: Int,
        val generatedLexiconCount: Int
    )

    /**
     * 解析 Piper `.onnx.json` 或包含 `phoneme_id_map` 的配置文件。
     */
    fun parsePiperConfig(configJsonFile: File): PiperModelConfig? {
        if (!configJsonFile.isFile) return null
        return runCatching {
            val root = JsonParser.parseString(configJsonFile.readText(Charsets.UTF_8)).asJsonObject
            val idMapObj = root.optionalObject("phoneme_id_map") ?: return null
            val phonemeIdMap = LinkedHashMap<String, List<Int>>()
            for ((key, value) in idMapObj.entrySet()) {
                val ids = parseIntList(value)
                if (ids.isNotEmpty()) {
                    phonemeIdMap[key] = ids
                }
            }
            if (phonemeIdMap.isEmpty()) return null

            val phonemeMap = LinkedHashMap<String, List<String>>()
            root.optionalObject("phoneme_map")?.entrySet()?.forEach { (key, value) ->
                val phones = parseStringList(value)
                if (phones.isNotEmpty()) {
                    phonemeMap[key] = phones
                }
            }

            val audioObj = root.optionalObject("audio")
            val espeakObj = root.optionalObject("espeak")
            val languageObj = root.optionalObject("language")
            val inferenceObj = root.optionalObject("inference")
            val speakerIdMap = root.optionalObject("speaker_id_map")

            val sampleRate =
                audioObj?.optionalInt("sample_rate") ?: root.optionalInt("sample_rate") ?: 22050
            val numSpeakers =
                speakerIdMap?.size()?.takeIf { it > 0 } ?: root.optionalInt("num_speakers")
                ?: audioObj?.optionalInt("num_speakers") ?: 1
            val phonemeType = root.optionalString("phoneme_type")?.trim()?.lowercase().orEmpty()
                .ifEmpty { "espeak" }
            val espeakVoice = espeakObj?.optionalString("voice")?.trim().orEmpty()
            val languageCode =
                languageObj?.optionalString("code")?.trim().orEmpty().ifEmpty { espeakVoice }
            val languageName = languageObj?.optionalString("name_english")?.trim().orEmpty()
                .ifEmpty { languageCode }
            val noiseScale = inferenceObj?.optionalFloat("noise_scale") ?: 0.667f
            val noiseW = inferenceObj?.optionalFloat("noise_w") ?: 0.8f
            val lengthScale = inferenceObj?.optionalFloat("length_scale") ?: 1.0f

            PiperModelConfig(
                sampleRate = sampleRate.coerceAtLeast(8000),
                numSpeakers = numSpeakers.coerceAtLeast(1),
                phonemeType = phonemeType,
                espeakVoice = espeakVoice,
                languageCode = languageCode,
                languageName = languageName,
                noiseScale = noiseScale,
                noiseW = noiseW,
                lengthScale = lengthScale,
                phonemeIdMap = phonemeIdMap,
                phonemeMap = phonemeMap
            )
        }.getOrNull()
    }

    /**
     * 将 Piper `phoneme_id_map` 转换为 sherpa-onnx `tokens.txt` (`<symbol> <id>`)。
     */
    fun generateTokensFile(phonemeIdMap: Map<String, List<Int>>, outputFile: File): Int {
        val entries = phonemeIdMap.entries.mapNotNull { (symbol, ids) ->
            if (symbol.isEmpty() || '\n' in symbol || '\r' in symbol) return@mapNotNull null
            if (ids.size != 1) return@mapNotNull null
            symbol to ids[0]
        }.sortedBy { it.second }

        outputFile.parentFile?.mkdirs()
        outputFile.bufferedWriter(Charsets.UTF_8).use { writer ->
            entries.forEach { (symbol, id) ->
                writer.write(symbol)
                writer.write(' '.code)
                writer.write(id.toString())
                writer.newLine()
            }
        }
        return entries.size
    }

    /**
     * 将 KIGVPK `phonemizer.dict` 转换为 sherpa-onnx `lexicon.txt`。
     */
    fun generateLexiconFromDict(
        dictFile: File, phonemeMap: Map<String, List<String>>, outputFile: File
    ): Int {
        if (!dictFile.isFile) return 0
        var count = 0
        outputFile.parentFile?.mkdirs()
        outputFile.bufferedWriter(Charsets.UTF_8).use { writer ->
            dictFile.useLines(Charsets.UTF_8) { lines ->
                lines.forEach { rawLine ->
                    val parts = rawLine.trim().split(WHITESPACE_REGEX)
                    if (parts.size >= 2) {
                        val token = parts[0]
                        val expandedPhones = if (phonemeMap.isEmpty()) {
                            parts.drop(1)
                        } else {
                            parts.drop(1).flatMap { ph ->
                                phonemeMap[ph]?.takeIf { it.isNotEmpty() } ?: listOf(ph)
                            }
                        }
                        if (expandedPhones.isNotEmpty()) {
                            writer.write(token)
                            writer.write(' '.code)
                            writer.write(expandedPhones.joinToString(" "))
                            writer.newLine()
                            count++
                        }
                    }
                }
            }
        }
        return count
    }

    /**
     * 就地准备原始 HuggingFace Piper 或 KIGVPK 模型目录，使其可直接被 sherpa-onnx 加载：
     * 1. 向 `.onnx` 补齐缺失的 `metadata_props`；
     * 2. 生成缺失的 `tokens.txt`；
     * 3. 若为字典型 (`phoneme_type = text`) 且存在 `phonemizer.dict`，生成 `lexicon.txt`。
     */
    fun preparePiperPackage(
        onnxFile: File, configJsonFile: File, targetDir: File, dictFile: File? = null
    ): PiperPreparationResult? {
        val config = parsePiperConfig(configJsonFile) ?: return null
        val hasDictFile = dictFile != null && dictFile.isFile && dictFile.length() > 0L
        val usesEspeak = !config.phonemeType.equals("text", ignoreCase = true) || !hasDictFile

        val voice = config.espeakVoice.ifBlank { config.languageCode }.ifBlank { "en-us" }
        val language = config.languageName.ifBlank { voice }

        val metadata = LinkedHashMap<String, String>().apply {
            put("model_type", "vits")
            put("comment", "piper")
            put("language", language)
            put("voice", voice)
            put("has_espeak", if (usesEspeak) "1" else "0")
            put("n_speakers", config.numSpeakers.toString())
            put("sample_rate", config.sampleRate.toString())
            put("noise_scale", config.noiseScale.toString())
            put("length_scale", config.lengthScale.toString())
            if (!usesEspeak) {
                val padId = config.phonemeIdMap["_"]?.firstOrNull()
                val bosId = config.phonemeIdMap["^"]?.firstOrNull()
                val eosId = config.phonemeIdMap["$"]?.firstOrNull()
                put("add_blank", if (padId != null) "1" else "0")
                put("use_eos_bos", if (bosId != null && eosId != null) "1" else "0")
                if (padId != null) put("pad_id", padId.toString())
                if (bosId != null) put("bos_id", bosId.toString())
                if (eosId != null) put("eos_id", eosId.toString())
            }
        }
        val patchedKeys = OnnxMetadataPatcher.appendMetadata(onnxFile, metadata)

        val tokensFile = File(targetDir, "tokens.txt")
        val generatedTokens = if (!tokensFile.isFile || tokensFile.length() == 0L) {
            generateTokensFile(config.phonemeIdMap, tokensFile)
        } else {
            0
        }

        val lexiconFile = File(targetDir, "lexicon.txt")
        val generatedLexicon =
            if (!usesEspeak && hasDictFile && (!lexiconFile.isFile || lexiconFile.length() == 0L)) {
                generateLexiconFromDict(dictFile, config.phonemeMap, lexiconFile)
            } else {
                0
            }

        return PiperPreparationResult(
            usesEspeak = usesEspeak,
            sampleRate = config.sampleRate,
            numSpeakers = config.numSpeakers,
            languageTag = normalizeLanguageTag(config.languageCode.ifBlank { config.espeakVoice }),
            patchedMetadataKeys = patchedKeys,
            generatedTokenCount = generatedTokens,
            generatedLexiconCount = generatedLexicon
        )
    }

    internal fun normalizeLanguageTag(raw: String?): String? {
        val value = raw?.trim()?.lowercase().orEmpty()
        if (value.isEmpty()) return null
        return when {
            value.startsWith("zh") || value == "cmn" || "chinese" in value || "mandarin" in value -> {
                if ("tw" in value || "hk" in value || "hant" in value) "zh-TW" else "zh-CN"
            }

            value.startsWith("ja") || value == "jpn" || "japanese" in value -> "ja"
            value.startsWith("en") || value == "eng" || "english" in value -> "en"
            else -> null
        }
    }

    private fun parseIntList(element: JsonElement): List<Int> {
        return when {
            element.isJsonArray -> element.asJsonArray.mapNotNull {
                runCatching { it.asInt }.getOrNull()
            }

            element.isJsonPrimitive -> runCatching { listOf(element.asInt) }.getOrDefault(emptyList())
            else -> emptyList()
        }
    }

    private fun parseStringList(element: JsonElement): List<String> {
        return when {
            element.isJsonArray -> element.asJsonArray.mapNotNull {
                runCatching { it.asString }.getOrNull()
            }

            element.isJsonPrimitive -> runCatching { listOf(element.asString) }.getOrDefault(
                emptyList()
            )

            else -> emptyList()
        }
    }

    private fun JsonObject.optionalObject(name: String): JsonObject? =
        get(name)?.takeIf { it.isJsonObject }?.asJsonObject

    private fun JsonObject.optionalString(name: String): String? =
        runCatching { get(name)?.takeIf { it.isJsonPrimitive }?.asString }.getOrNull()

    private fun JsonObject.optionalInt(name: String): Int? =
        runCatching { get(name)?.takeIf { it.isJsonPrimitive }?.asInt }.getOrNull()

    private fun JsonObject.optionalFloat(name: String): Float? =
        runCatching { get(name)?.takeIf { it.isJsonPrimitive }?.asFloat }.getOrNull()

    private val WHITESPACE_REGEX = Regex("\\s+")
}
