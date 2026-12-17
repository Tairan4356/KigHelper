package com.ziegler.kighelper.media

import com.google.gson.GsonBuilder
import com.google.gson.JsonObject

/**
 * 系统通用歌词接口的纯数据构建器。
 *
 * 同一份文本会生成两路展示信息：
 * - [LyricsPayload.title] / [LyricsPayload.artist]：写入标准 MediaMetadata 字段，
 *   供蓝牙 AVRCP、车机和系统媒体控制读取；
 * - [LyricsPayload.lyricInfoJson]：写入 MediaMetadata 的 `lyricInfo` 字符串，
 *   供 ColorOS/OPlus 锁屏歌词等系统歌词组件读取。
 *
 * 该文件不依赖 Android API，便于单元测试。
 */
data class LyricsPayload(
    val title: String,
    val artist: String,
    val mediaId: String,
    val songId: String,
    val lyric: String,
    val lyricInfoJson: String
)

object LyricsPayloadBuilder {
    const val LYRIC_INFO_KEY = "lyricInfo"

    /** 标准 metadata 标题字段的安全上限，防止超长输入超出 Binder 传输限制。 */
    const val MAX_TITLE_CHARS = 1024

    /** LRC 歌词字段（含时间标签）的安全上限。 */
    const val MAX_LYRIC_CHARS = 64 * 1024

    private const val LRC_TIMESTAMP = "[00:00.000]"
    private const val SONG_ID_PREFIX = "kighelper-lyrics"

    private val gson = GsonBuilder().disableHtmlEscaping().create()

    /**
     * 将朗读文本转换为 MediaMetadata 所需的双通道数据。
     *
     * @return 文本仅包含空白时返回 null。
     */
    fun build(
        text: String, appName: String, packageName: String, sessionToken: String, generation: Long
    ): LyricsPayload? {
        val lines = text.replace("\r\n", "\n").replace('\r', '\n').lineSequence().map { it.trim() }
            .filter { it.isNotEmpty() }.toList()
        if (lines.isEmpty()) return null

        val title = lines.joinToString(" ").let { singleLine ->
            if (singleLine.length > MAX_TITLE_CHARS) {
                singleLine.take(MAX_TITLE_CHARS)
            } else {
                singleLine
            }
        }
        val lyric = buildLyric(lines)
        val songId = "$SONG_ID_PREFIX-$sessionToken-$generation"
        val json = buildLyricInfoJson(
            songName = title,
            artist = appName,
            songId = songId,
            lyric = lyric,
            packageName = packageName,
            generation = generation
        )

        return LyricsPayload(
            title = title,
            artist = appName,
            mediaId = songId,
            songId = songId,
            lyric = lyric,
            lyricInfoJson = json
        )
    }

    private fun buildLyric(lines: List<String>): String {
        val builder = StringBuilder()
        for (line in lines) {
            val prefix = if (builder.isEmpty()) LRC_TIMESTAMP else "\n$LRC_TIMESTAMP"
            val remaining = MAX_LYRIC_CHARS - builder.length - prefix.length
            if (remaining <= 0) break
            builder.append(prefix)
            if (line.length > remaining) {
                builder.append(line.take(remaining))
                break
            }
            builder.append(line)
        }
        return builder.toString()
    }

    private fun buildLyricInfoJson(
        songName: String,
        artist: String,
        songId: String,
        lyric: String,
        packageName: String,
        generation: Long
    ): String {
        val payload = JsonObject().apply {
            addProperty("songName", songName)
            addProperty("artist", artist)
            addProperty("songId", songId)
            addProperty("lyricType", 0)
            addProperty("lyric", lyric)
            addProperty("noLyric", false)
            addProperty("provider", packageName)
            addProperty("sessionGeneration", generation)
        }
        return gson.toJson(payload)
    }
}
