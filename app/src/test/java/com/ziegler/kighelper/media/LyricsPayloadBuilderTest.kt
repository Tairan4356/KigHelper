package com.ziegler.kighelper.media

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsPayloadBuilderTest {

    @Test
    fun blankTextReturnsNull() {
        assertNull(
            LyricsPayloadBuilder.build(
                text = " \n\t\r\n ",
                appName = "KigHelper",
                packageName = "com.ziegler.kighelper",
                sessionToken = "session",
                generation = 1L
            )
        )
    }

    @Test
    fun buildsStandardAndLyricInfoPayload() {
        val payload = LyricsPayloadBuilder.build(
            text = "Hello\nWorld",
            appName = "KigHelper",
            packageName = "com.ziegler.kighelper",
            sessionToken = "session",
            generation = 7L
        )!!

        assertEquals("Hello World", payload.title)
        assertEquals("KigHelper", payload.artist)
        assertEquals("kighelper-lyrics-session-7", payload.mediaId)
        assertEquals("kighelper-lyrics-session-7", payload.songId)
        assertEquals("[00:00.000]Hello\n[00:00.000]World", payload.lyric)

        val json = JsonParser.parseString(payload.lyricInfoJson).asJsonObject
        assertEquals("Hello World", json["songName"].asString)
        assertEquals("KigHelper", json["artist"].asString)
        assertEquals("kighelper-lyrics-session-7", json["songId"].asString)
        assertEquals(0, json["lyricType"].asInt)
        assertEquals("[00:00.000]Hello\n[00:00.000]World", json["lyric"].asString)
        assertFalse(json["noLyric"].asBoolean)
        assertEquals("com.ziegler.kighelper", json["provider"].asString)
        assertEquals(7L, json["sessionGeneration"].asLong)
    }

    @Test
    fun normalizesLineEndingsAndTrimsLines() {
        val payload = LyricsPayloadBuilder.build(
            text = "  first  \r\n\r\n second\rthird ",
            appName = "KigHelper",
            packageName = "pkg",
            sessionToken = "s",
            generation = 1L
        )!!

        assertEquals("first second third", payload.title)
        assertEquals(
            "[00:00.000]first\n[00:00.000]second\n[00:00.000]third", payload.lyric
        )
    }

    @Test
    fun escapesJsonCharactersWithoutHtmlEscaping() {
        val text = "He said \"hi\"\n<tag> & 'quoted' \\ end"
        val payload = LyricsPayloadBuilder.build(
            text = text,
            appName = "KigHelper",
            packageName = "pkg",
            sessionToken = "s",
            generation = 2L
        )!!

        assertTrue(payload.lyricInfoJson.contains("<tag> & 'quoted'"))
        val json = JsonParser.parseString(payload.lyricInfoJson).asJsonObject
        assertEquals(
            "[00:00.000]He said \"hi\"\n[00:00.000]<tag> & 'quoted' \\ end", json["lyric"].asString
        )
    }

    @Test
    fun generationAndSessionTokenChangeIds() {
        val first = LyricsPayloadBuilder.build(
            "same", "KigHelper", "pkg", "session-a", 1L
        )!!
        val second = LyricsPayloadBuilder.build(
            "same", "KigHelper", "pkg", "session-a", 2L
        )!!
        val otherSession = LyricsPayloadBuilder.build(
            "same", "KigHelper", "pkg", "session-b", 1L
        )!!

        assertNotEquals(first.mediaId, second.mediaId)
        assertNotEquals(first.songId, second.songId)
        assertNotEquals(first.songId, otherSession.songId)
    }

    @Test
    fun limitsOversizedInput() {
        val payload = LyricsPayloadBuilder.build(
            text = "a".repeat(200_000),
            appName = "KigHelper",
            packageName = "pkg",
            sessionToken = "s",
            generation = 1L
        )!!

        assertTrue(payload.title.length <= LyricsPayloadBuilder.MAX_TITLE_CHARS)
        assertTrue(payload.lyric.length <= LyricsPayloadBuilder.MAX_LYRIC_CHARS)
        assertTrue(
            payload.lyricInfoJson.length < LyricsPayloadBuilder.MAX_LYRIC_CHARS * 4
        )
    }
}
