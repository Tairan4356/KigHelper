package com.ziegler.kighelper.utils

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile

/**
 * 纯 Kotlin 实现的 ONNX ModelProto 元数据读写与 Piper / KIGVPK 模型端侧就地转换器。
 *
 * 原理：
 * `onnx.ModelProto` 的第 14 号字段为 `repeated StringStringEntryProto metadata_props = 14`
 * (wire type = 2, tag = 0x72)。根据 Protobuf 线格式规范，repeated 字段可直接追加在文件末尾，
 * 无需解析或重写上百 MB 的模型权重图 (`field 7: graph`)，耗时在毫秒级且几乎零内存占用。
 */
object OnnxMetadataPatcher {
    private const val FIELD_GRAPH = 7
    private const val FIELD_METADATA_PROPS = 14
    private const val WIRE_VARINT = 0
    private const val WIRE_FIXED64 = 1
    private const val WIRE_LENGTH_DELIMITED = 2
    private const val WIRE_FIXED32 = 5
    private const val MAX_METADATA_ENTRY_BYTES = 64 * 1024

    private val KNOWN_MODEL_PROTO_FIELDS = setOf(1, 2, 3, 4, 5, 6, 7, 8, 14, 20, 25)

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
     * 快速检查文件头部是否符合 ONNX Protobuf 线格式，过滤压缩包、PyTorch 权重等非 ONNX 文件。
     */
    fun isLikelyValidOnnx(onnxFile: File): Boolean {
        if (!onnxFile.isFile || onnxFile.length() < 16L) return false
        return runCatching {
            val header = ByteArray(4)
            onnxFile.inputStream().use { input ->
                if (input.read(header) < 4) return false
            }
            // 排除 ZIP (PK..)、GZIP (1F 8B)、BZIP2 (BZh)、PyTorch pickle (80 02..05)
            val b0 = header[0].toInt() and 0xFF
            val b1 = header[1].toInt() and 0xFF
            val b2 = header[2].toInt() and 0xFF
            if (b0 == 0x50 && b1 == 0x4B) return false
            if (b0 == 0x1F && b1 == 0x8B) return false
            if (b0 == 0x42 && b1 == 0x5A && b2 == 0x68) return false
            if (b0 == 0x80 && b1 in 0x02..0x05) return false

            RandomAccessFile(onnxFile, "r").use { raf ->
                val tag = readVarint(raf) ?: return false
                val fieldNumber = (tag ushr 3).toInt()
                val wireType = (tag and 0x7L).toInt()
                fieldNumber in KNOWN_MODEL_PROTO_FIELDS && (wireType == WIRE_VARINT || wireType == WIRE_LENGTH_DELIMITED)
            }
        }.getOrDefault(false)
    }

    /**
     * O(1) 跳过 graph 权重字段，流式读取 ONNX 文件中已有的 `metadata_props`。
     */
    fun readMetadata(onnxFile: File): Map<String, String> {
        if (!onnxFile.isFile || onnxFile.length() == 0L) return emptyMap()
        val result = LinkedHashMap<String, String>()
        runCatching {
            RandomAccessFile(onnxFile, "r").use { raf ->
                val fileLength = raf.length()
                while (raf.filePointer < fileLength) {
                    val tag = readVarint(raf) ?: break
                    val fieldNumber = (tag ushr 3).toInt()
                    val wireType = (tag and 0x7L).toInt()
                    if (fieldNumber <= 0) break

                    when (wireType) {
                        WIRE_VARINT -> {
                            readVarint(raf) ?: break
                        }

                        WIRE_FIXED64 -> {
                            val nextPos = raf.filePointer + 8L
                            if (nextPos > fileLength) break
                            raf.seek(nextPos)
                        }

                        WIRE_LENGTH_DELIMITED -> {
                            val length = readVarint(raf) ?: break
                            if (length < 0L || raf.filePointer + length > fileLength) break
                            if (fieldNumber == FIELD_METADATA_PROPS && length <= MAX_METADATA_ENTRY_BYTES) {
                                val entryBytes = ByteArray(length.toInt())
                                raf.readFully(entryBytes)
                                parseStringEntry(entryBytes)?.let { (k, v) ->
                                    if (k.isNotEmpty()) result[k] = v
                                }
                            } else {
                                // 直接 seek 跳过大块字段（例如 field 7 graph 权重）
                                raf.seek(raf.filePointer + length)
                            }
                        }

                        WIRE_FIXED32 -> {
                            val nextPos = raf.filePointer + 4L
                            if (nextPos > fileLength) break
                            raf.seek(nextPos)
                        }

                        else -> break
                    }
                }
            }
        }
        return result
    }

    /**
     * 向 ONNX 文件末尾追加缺失的 `metadata_props` 条目。
     * 已存在的非空键不会被重复追加（幂等）。
     */
    fun appendMetadata(onnxFile: File, metadata: Map<String, String>): Int {
        if (metadata.isEmpty() || !isLikelyValidOnnx(onnxFile)) return 0
        val existing = readMetadata(onnxFile)
        val missing = metadata.filter { (key, value) ->
            key.isNotEmpty() && value.isNotEmpty() && existing[key].isNullOrEmpty()
        }
        if (missing.isEmpty()) return 0

        val payload = ByteArrayOutputStream()
        missing.forEach { (key, value) ->
            val entryBytes = encodeStringEntry(key, value)
            writeVarint(payload, ((FIELD_METADATA_PROPS shl 3) or WIRE_LENGTH_DELIMITED).toLong())
            writeVarint(payload, entryBytes.size.toLong())
            payload.write(entryBytes)
        }

        FileOutputStream(onnxFile, true).use { out ->
            out.write(payload.toByteArray())
            out.flush()
        }
        return missing.size
    }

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
        val patchedKeys = appendMetadata(onnxFile, metadata)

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

    private fun encodeStringEntry(key: String, value: String): ByteArray {
        val keyBytes = key.toByteArray(Charsets.UTF_8)
        val valueBytes = value.toByteArray(Charsets.UTF_8)
        val out = ByteArrayOutputStream(keyBytes.size + valueBytes.size + 12)
        // field 1: key (tag = (1 << 3) | 2 = 0x0A)
        writeVarint(out, ((1 shl 3) or WIRE_LENGTH_DELIMITED).toLong())
        writeVarint(out, keyBytes.size.toLong())
        out.write(keyBytes)
        // field 2: value (tag = (2 << 3) | 2 = 0x12)
        writeVarint(out, ((2 shl 3) or WIRE_LENGTH_DELIMITED).toLong())
        writeVarint(out, valueBytes.size.toLong())
        out.write(valueBytes)
        return out.toByteArray()
    }

    private fun parseStringEntry(bytes: ByteArray): Pair<String, String>? {
        var offset = 0
        var key = ""
        var value = ""
        while (offset < bytes.size) {
            val tagPair = readVarintFromBytes(bytes, offset) ?: return null
            val tag = tagPair.first
            offset = tagPair.second
            val fieldNumber = (tag ushr 3).toInt()
            val wireType = (tag and 0x7L).toInt()
            when (wireType) {
                WIRE_VARINT -> {
                    val skipped = readVarintFromBytes(bytes, offset) ?: return null
                    offset = skipped.second
                }

                WIRE_FIXED64 -> offset += 8
                WIRE_FIXED32 -> offset += 4
                WIRE_LENGTH_DELIMITED -> {
                    val lenPair = readVarintFromBytes(bytes, offset) ?: return null
                    val len = lenPair.first.toInt()
                    offset = lenPair.second
                    if (len < 0 || offset + len > bytes.size) return null
                    val str = String(bytes, offset, len, Charsets.UTF_8)
                    offset += len
                    if (fieldNumber == 1) key = str
                    else if (fieldNumber == 2) value = str
                }

                else -> return null
            }
        }
        return key to value
    }

    private fun writeVarint(out: ByteArrayOutputStream, value: Long) {
        var v = value
        while (true) {
            if ((v and 0x7FL.inv()) == 0L) {
                out.write(v.toInt())
                return
            }
            out.write(((v.toInt() and 0x7F) or 0x80))
            v = v ushr 7
        }
    }

    private fun readVarint(raf: RandomAccessFile): Long? {
        var result = 0L
        var shift = 0
        while (shift < 64) {
            val b = raf.read()
            if (b == -1) return null
            result = result or ((b.toLong() and 0x7FL) shl shift)
            if ((b and 0x80) == 0) return result
            shift += 7
        }
        return null
    }

    private fun readVarintFromBytes(bytes: ByteArray, startOffset: Int): Pair<Long, Int>? {
        var result = 0L
        var shift = 0
        var offset = startOffset
        while (shift < 64 && offset < bytes.size) {
            val b = bytes[offset++].toInt() and 0xFF
            result = result or ((b.toLong() and 0x7FL) shl shift)
            if ((b and 0x80) == 0) return result to offset
            shift += 7
        }
        return null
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
