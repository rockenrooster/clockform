package dev.clockform.clock.alarm

import dev.clockform.clock.core.Alarm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime

class AlarmMathTest {
    private val utc: ZoneId = ZoneOffset.UTC
    private val ny: ZoneId = ZoneId.of("America/New_York")

    private fun at(zone: ZoneId, y: Int, mo: Int, d: Int, h: Int, mi: Int, s: Int = 0): Long =
        ZonedDateTime.of(y, mo, d, h, mi, s, 0, zone).toInstant().toEpochMilli()

    private fun instant(iso: String): Long = Instant.parse(iso).toEpochMilli()

    private fun next(hour: Int, minute: Int, days: Int, now: Long, zone: ZoneId) =
        AlarmMath.nextOccurrence(hour, minute, days, now, zone)

    @Test fun dayBitsAreMondayFirst() {
        assertEquals(1, AlarmMath.dayBit(DayOfWeek.MONDAY))
        assertEquals(64, AlarmMath.dayBit(DayOfWeek.SUNDAY))
        assertEquals(AlarmMath.EVERY_DAY, AlarmMath.WEEKDAYS or AlarmMath.WEEKEND)
        assertTrue(AlarmMath.hasDay(AlarmMath.WEEKEND, DayOfWeek.SATURDAY))
        assertFalse(AlarmMath.hasDay(AlarmMath.WEEKEND, DayOfWeek.FRIDAY))
    }

    @Test fun oneShotLaterToday() {
        val now = at(utc, 2026, 12, 16, 6, 0)
        assertEquals(at(utc, 2026, 12, 16, 7, 30), next(7, 30, 0, now, utc))
    }

    @Test fun oneShotAlreadyPassedGoesToTomorrow() {
        val now = at(utc, 2026, 12, 16, 8, 0)
        assertEquals(at(utc, 2026, 12, 17, 7, 30), next(7, 30, 0, now, utc))
    }

    @Test fun exactlyNowIsNotNext() {
        val now = at(utc, 2026, 12, 16, 7, 30)
        assertEquals(at(utc, 2026, 12, 17, 7, 30), next(7, 30, 0, now, utc))
        // A few seconds into the minute it has rung already: tomorrow too.
        assertEquals(at(utc, 2026, 12, 17, 7, 30), next(7, 30, 0, now + 5_000, utc))
    }

    @Test fun repeatDaysPickTheNextAllowedDay() {
        val tuesday = LocalDateTime.of(2026, 12, 15, 9, 0)
        assertEquals(DayOfWeek.TUESDAY, tuesday.dayOfWeek)
        val now = tuesday.atZone(utc).toInstant().toEpochMilli()
        val monWed = AlarmMath.dayBit(DayOfWeek.MONDAY) or AlarmMath.dayBit(DayOfWeek.WEDNESDAY)
        assertEquals(at(utc, 2026, 12, 16, 7, 0), next(7, 0, monWed, now, utc))
    }

    @Test fun weekdaysFromFridayEveningIsMonday() {
        val friday = LocalDateTime.of(2026, 12, 18, 20, 0)
        assertEquals(DayOfWeek.FRIDAY, friday.dayOfWeek)
        val now = friday.atZone(utc).toInstant().toEpochMilli()
        assertEquals(at(utc, 2026, 12, 21, 6, 45), next(6, 45, AlarmMath.WEEKDAYS, now, utc))
    }

    @Test fun onlyTodaysWeekdayAfterItsTimeIsAWeekAway() {
        val sunday = LocalDateTime.of(2026, 12, 20, 8, 0)
        assertEquals(DayOfWeek.SUNDAY, sunday.dayOfWeek)
        val now = sunday.atZone(utc).toInstant().toEpochMilli()
        assertEquals(at(utc, 2026, 12, 27, 7, 0), next(7, 0, AlarmMath.dayBit(DayOfWeek.SUNDAY), now, utc))
    }

    @Test fun springForwardGapRingsAtTheJump() {
        // 2026-03-08: New York jumps 02:00 EST -> 03:00 EDT (07:00Z). 02:30 does not exist.
        val now = at(ny, 2026, 3, 8, 0, 0)
        assertEquals(instant("2026-03-08T07:00:00Z"), next(2, 30, 0, now, ny))
    }

    @Test fun normalTimeOnTheDstDayUsesTheNewOffset() {
        val now = at(ny, 2026, 3, 7, 8, 0) // EST
        assertEquals(instant("2026-03-08T11:00:00Z"), next(7, 0, AlarmMath.EVERY_DAY, now, ny)) // 07:00 EDT
    }

    @Test fun fallBackOverlapRingsOnceAtTheFirstOccurrence() {
        // 2026-11-01: New York falls back 02:00 EDT -> 01:00 EST; 01:30 happens at 05:30Z and 06:30Z.
        val now = at(ny, 2026, 11, 1, 0, 0)
        val first = next(1, 30, AlarmMath.EVERY_DAY, now, ny)
        assertEquals(instant("2026-11-01T05:30:00Z"), first)
        // After ringing (and also between the two 01:30s) the next ring is the next day, not 06:30Z.
        val after = next(1, 30, AlarmMath.EVERY_DAY, first + 1_000, ny)
        assertEquals(instant("2026-11-02T06:30:00Z"), after)
        assertEquals(after, next(1, 30, AlarmMath.EVERY_DAY, instant("2026-11-01T06:00:00Z"), ny))
    }

    @Test fun snoozeWinsWhenEarlierAndIsIgnoredOncePassed() {
        val now = at(utc, 2026, 12, 16, 7, 1)
        val snooze = now + 9 * 60_000L
        val alarm = Alarm(id = 1, hour = 7, minute = 0, days = AlarmMath.EVERY_DAY, snoozeUntil = snooze)
        assertEquals(snooze, AlarmMath.nextTrigger(alarm, now, utc))
        val later = snooze + 60_000L
        assertEquals(at(utc, 2026, 12, 17, 7, 0), AlarmMath.nextTrigger(alarm, later, utc))
    }

    @Test fun oneShotDetection() {
        assertTrue(AlarmMath.isOneShot(Alarm(id = 1, hour = 7, minute = 0)))
        assertFalse(AlarmMath.isOneShot(Alarm(id = 1, hour = 7, minute = 0, days = AlarmMath.WEEKEND)))
    }

    @Test fun classifyDueTriggers() {
        val now = 1_000_000_000L
        assertEquals(AlarmMath.Due.FUTURE, AlarmMath.classify(now + 10_000, now))
        assertEquals(AlarmMath.Due.RING, AlarmMath.classify(now + 1_000, now)) // a touch early still rings
        assertEquals(AlarmMath.Due.RING, AlarmMath.classify(now - 30_000, now))
        assertEquals(AlarmMath.Due.MISSED, AlarmMath.classify(now - AlarmMath.RING_GRACE_MS - 1, now))
        assertEquals(AlarmMath.Due.MISSED, AlarmMath.classify(now - 3_600_000, now)) // device was off: not rung late
    }

    @Test fun minuteOfDayFollowsTheZone() {
        assertEquals(7 * 60 + 30, AlarmMath.minuteOfDay(at(ny, 2026, 6, 1, 7, 30), ny))
    }

    @Test fun durationsFormatLikeACountdown() {
        assertEquals("5:00", AlarmMath.formatDuration(300_000))
        assertEquals("0:01", AlarmMath.formatDuration(1))          // rounds up while counting down
        assertEquals("0:00", AlarmMath.formatDuration(999, roundUp = false))
        assertEquals("1:05:00", AlarmMath.formatDuration(3_900_000))
    }

    @Test fun skippingTheNextOccurrenceRingsTheOneAfter() {
        val now = at(utc, 2026, 12, 15, 21, 0) // a Tuesday evening
        val a = Alarm(1, 7, 0, days = AlarmMath.WEEKDAYS)
        val wednesday = AlarmMath.nextTrigger(a, now, utc)
        assertEquals(at(utc, 2026, 12, 16, 7, 0), wednesday)
        val skipped = a.copy(skipUntil = wednesday + 1_000L)
        assertEquals(at(utc, 2026, 12, 17, 7, 0), AlarmMath.nextTrigger(skipped, now, utc))
        // Once the skipped morning has passed, the skip changes nothing any more.
        val later = at(utc, 2026, 12, 16, 12, 0)
        assertEquals(AlarmMath.nextTrigger(a, later, utc), AlarmMath.nextTrigger(skipped, later, utc))
    }

    @Test fun anAlarmDueWhileThePhoneRestartedRingsLate() {
        val t = at(utc, 2026, 12, 16, 7, 0); val min = 60_000L
        fun due(now: Long, up: Long) = AlarmMath.classify(t, now, AlarmMath.graceAfterStart(t, now, up))
        // Off at 6:59, back at 7:02, looked at half a minute later.
        assertEquals(AlarmMath.Due.RING, due(t + 150_000L, 30_000L))
        // Started at 6:58; the app was only woken at 7:02.
        assertEquals(AlarmMath.Due.RING, due(t + 2 * min, 4 * min))
        // Off until 7:20: too late to be of use, reported as missed.
        assertEquals(AlarmMath.Due.MISSED, due(t + 20 * min, 1 * min))
        // The phone has been on for a day: a trigger that is five minutes old comes from a clock put forward.
        assertEquals(AlarmMath.Due.MISSED, due(t + 5 * min, 24 * 60 * min))
    }

    @Test fun aLateDeliveryStillRingsButAnOldTriggerAfterAClockChangeDoesNot() {
        val t = at(utc, 2026, 12, 16, 7, 0)
        val now = t + 6 * 60_000L
        assertEquals(AlarmMath.Due.RING, AlarmMath.classify(t, now, AlarmMath.LATE_GRACE_MS))
        assertEquals(AlarmMath.Due.MISSED, AlarmMath.classify(t, now))
        assertEquals(AlarmMath.Due.MISSED, AlarmMath.classify(t, t + 16 * 60_000L, AlarmMath.LATE_GRACE_MS))
    }
}
