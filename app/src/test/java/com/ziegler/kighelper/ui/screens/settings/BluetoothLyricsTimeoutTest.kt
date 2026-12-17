package com.ziegler.kighelper.ui.screens.settings

import com.ziegler.kighelper.media.timeoutDelayMillis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BluetoothLyricsTimeoutTest {

    @Test
    fun parsesPositiveIntegers() {
        assertEquals(10L, parseTimeoutSeconds("10"))
        assertEquals(10L, parseTimeoutSeconds("0010"))
        assertEquals(60L, parseTimeoutSeconds("60"))
    }

    @Test
    fun rejectsInvalidInput() {
        assertNull(parseTimeoutSeconds(""))
        assertNull(parseTimeoutSeconds("   "))
        assertNull(parseTimeoutSeconds("0"))
        assertNull(parseTimeoutSeconds("000"))
        assertNull(parseTimeoutSeconds("12a"))
        assertNull(parseTimeoutSeconds("-5"))
    }

    @Test
    fun saturatesUnlimitedLengthInput() {
        assertEquals(Long.MAX_VALUE, parseTimeoutSeconds("9".repeat(100)))
        assertEquals(
            Long.MAX_VALUE, parseTimeoutSeconds("1" + "0".repeat(100))
        )
    }

    @Test
    fun delayConversionIsOverflowSafe() {
        assertEquals(10_000L, timeoutDelayMillis(10))
        assertEquals(0L, timeoutDelayMillis(0))
        val maxDelay = timeoutDelayMillis(Long.MAX_VALUE)
        assertTrue(maxDelay > 0L)
        assertTrue(maxDelay <= Long.MAX_VALUE / 4L)
    }
}
