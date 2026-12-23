package dev.clockform.clock.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** Times read x:xx: nothing the app writes has a zero in front. */
class FormatTest {
    @Test fun noTimeHasAZeroInFront() {
        assertEquals("8:05", Format.clock(8, 5, false).first)
        assertEquals("8:05", Format.clock(8, 5, true).first)
        assertEquals("12:00", Format.clock(0, 0, false).first)
        assertEquals("0:00", Format.clock(0, 0, true).first)
        assertEquals("20:05", Format.clock(20, 5, true).first)
        assertEquals("5:00", Format.countdown(300_000L))
        assertEquals("0:07", Format.countdown(6_400L))
        assertEquals("1:05:00", Format.countdown(3_900_000L))
        assertEquals("0:05.41", Format.split(5_410L))
        assertEquals("2:07.45", Format.split(127_450L))
        assertEquals("1:02:07.45", Format.split(3_727_450L))
        for (h in 0..23) for (h24 in listOf(true, false)) assertFalse(Format.clock(h, 9, h24).first.startsWith("00"))
        for (s in 0..7200 step 7) { assertFalse(Format.countdown(s * 1000L).matches(Regex("0\\d.*"))); assertFalse(Format.split(s * 1000L).matches(Regex("0\\d.*"))) }
    }
}
