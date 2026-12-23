package com.ziegler.kighelper.utils.voice

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile

/**
 * 纯 Kotlin 实现的 ONNX ModelProto 元数据读写器。
 *
 * 原理：`onnx.ModelProto` 的第 14 号字段为 `repeated StringStringEntryProto metadata_props = 14`
 * (wire type = 2, tag = 0x72)。根据 Protobuf 线格式规范，repeated 字段可直接追加在文件末尾，
 * 无需解析或重写上百 MB 的模型权重图 (`field 7: graph`)，耗时在毫秒级且几乎零内存占用。
 */
object OnnxMetadataPatcher {
    private const val FIELD_METADATA_PROPS = 14
    private const val WIRE_VARINT = 0
    private const val WIRE_FIXED64 = 1
    private const val WIRE_LENGTH_DELIMITED = 2
    private const val WIRE_FIXED32 = 5
    private const val MAX_METADATA_ENTRY_BYTES = 64 * 1024

    private val KNOWN_MODEL_PROTO_FIELDS = setOf(1, 2, 3, 4, 5, 6, 7, 8, 14, 20, 25)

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
}
