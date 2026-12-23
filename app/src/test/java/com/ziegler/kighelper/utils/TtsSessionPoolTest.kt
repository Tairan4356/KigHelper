package com.ziegler.kighelper.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TtsSessionPoolTest {

    @Test
    fun evictsLeastRecentlyUsedWhenCapacityExceeded() {
        val evicted = mutableListOf<String>()
        val pool = TtsSessionPool<String>(maxEntries = 2) { evicted.add(it) }

        pool.put("m1", "session1")
        pool.put("m2", "session2")
        // 访问 m1 使其变为最近使用
        assertEquals("session1", pool.get("m1"))

        pool.put("m3", "session3")

        assertEquals(2, pool.size())
        assertEquals(listOf("session2"), evicted)
        assertNull(pool.get("m2"))
        assertEquals("session1", pool.get("m1"))
        assertEquals("session3", pool.get("m3"))
    }

    @Test
    fun trimToSizeEvictsOldestEntriesAndClearFreesAll() {
        val evicted = mutableListOf<String>()
        val pool = TtsSessionPool<String>(maxEntries = 3) { evicted.add(it) }

        pool.put("m1", "s1")
        pool.put("m2", "s2")
        pool.put("m3", "s3")
        pool.get("m1") // order: m2, m3, m1

        pool.trimToSize(1)
        assertEquals(1, pool.size())
        assertEquals(listOf("s2", "s3"), evicted)
        assertEquals("s1", pool.get("m1"))

        pool.clear()
        assertEquals(0, pool.size())
        assertEquals(listOf("s2", "s3", "s1"), evicted)
    }

    @Test
    fun removeWhereEvictsMatchingPrefixOnly() {
        val evicted = mutableListOf<String>()
        val pool = TtsSessionPool<String>(maxEntries = 4) { evicted.add(it) }

        pool.put("kokoro:ja", "s_ja")
        pool.put("kokoro:en-us", "s_en")
        pool.put("vits_zh", "s_zh")

        pool.removeWhere { it == "kokoro" || it.startsWith("kokoro:") }
        assertEquals(1, pool.size())
        assertTrue(evicted.containsAll(listOf("s_ja", "s_en")))
        assertEquals("s_zh", pool.get("vits_zh"))
    }
}
