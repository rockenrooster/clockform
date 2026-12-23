package dev.clockform.clock.alarm

import dev.clockform.clock.core.Alarm
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * Pure alarm-time logic: no Android types, unit-tested on the JVM (see AlarmMathTest).
 *
 * Days are a bitmask, Monday = bit 0 ... Sunday = bit 6; 0 = one-shot (the next occurrence of hour:minute).
 * Wall-clock times are resolved through the zone's rules, so DST is handled at computation time:
 * - a time inside a spring-forward gap (02:30 when clocks jump 02:00 -> 03:00) rings at the moment of the jump;
 * - a time inside a fall-back overlap (01:30 happening twice) rings once, at the first occurrence.
 */
object AlarmMath {
    const val EVERY_DAY = 0x7F
    const val WEEKDAYS = 0x1F
    const val WEEKEND = 0x60

    /** How late an alarm may still ring (delivery lag, reboot jitter). Later than this it is missed, never rung late. */
    const val RING_GRACE_MS = 60_000L

    /**
     * How late a delivery by AlarmManager may be and still ring: with exact alarms revoked (Android 12) Android batches
     * them, and a late alarm is far better than none. The same goes for what was due while the phone was off or starting
     * ([graceAfterStart]); after a clock change [RING_GRACE_MS] applies.
     */
    const val LATE_GRACE_MS = 15 * 60_000L

    /** For so long after the phone has started, apps may still be waiting for their turn. */
    const val STARTING_MS = 4 * 60_000L

    /** A trigger this close in the future counts as due now (AlarmManager may deliver a little early). */
    const val EARLY_TOLERANCE_MS = 2_000L

    fun dayBit(day: DayOfWeek): Int = 1 shl (day.value - 1)

    fun hasDay(days: Int, day: DayOfWeek): Boolean = days and dayBit(day) != 0

    fun isOneShot(alarm: Alarm): Boolean = alarm.days and EVERY_DAY == 0

    /** First instant strictly after [afterMs] at which the wall clock in [zone] reads hour:minute on an allowed day. */
    fun nextOccurrence(hour: Int, minute: Int, days: Int, afterMs: Long, zone: ZoneId): Long {
        val mask = days and EVERY_DAY
        val after = Instant.ofEpochMilli(afterMs)
        val startDate = after.atZone(zone).toLocalDate()
        val time = LocalTime.of(hour.coerceIn(0, 23), minute.coerceIn(0, 59))
        // 0..7 covers "today's time already passed and only today's weekday is allowed"; 8 is slack for DST oddities.
        for (i in 0..8) {
            val date = startDate.plusDays(i.toLong())
            if (mask != 0 && !hasDay(mask, date.dayOfWeek)) continue
            val at = resolve(date.atTime(time), zone)
            if (at.isAfter(after)) return at.toEpochMilli()
        }
        // Unreachable for any valid zone; fall back to a day later rather than throwing in the ring path.
        return afterMs + 86_400_000L
    }

    /** The next time [alarm] should ring (ignores [Alarm.enabled]); a pending snooze wins if it is earlier. */
    fun nextTrigger(alarm: Alarm, nowMs: Long, zone: ZoneId): Long {
        val regular = nextOccurrence(alarm.hour, alarm.minute, alarm.days, maxOf(nowMs, alarm.skipUntil), zone)
        return if (alarm.snoozeUntil > nowMs) minOf(alarm.snoozeUntil, regular) else regular
    }

    /** Wall-clock local time -> instant, with the DST policy described on the object. */
    fun resolve(local: LocalDateTime, zone: ZoneId): Instant {
        val rules = zone.rules
        val offsets = rules.getValidOffsets(local)
        return if (offsets.isNotEmpty()) {
            // One offset normally; two in an overlap, the earlier offset first (= the earlier instant).
            local.toInstant(offsets[0])
        } else {
            // In a gap: ring at the instant the clocks jump over it.
            rules.getTransition(local)?.instant ?: local.atZone(zone).toInstant()
        }
    }

    enum class Due { FUTURE, RING, MISSED }

    /** Whether a trigger at [triggerMs] should ring now, later, or was missed (too late to ring). */
    fun classify(triggerMs: Long, nowMs: Long, graceMs: Long = RING_GRACE_MS): Due = when {
        triggerMs - nowMs > EARLY_TOLERANCE_MS -> Due.FUTURE
        nowMs - triggerMs <= graceMs -> Due.RING
        else -> Due.MISSED
    }

    /**
     * How late a trigger found at start-up may ring. A phone that restarts at seven still has to wake its owner at two
     * minutes past; an old trigger found hours after the start (a clock put forward, a stopped app) must not go off.
     * [upMs]: time since the phone was started.
     */
    fun graceAfterStart(triggerMs: Long, nowMs: Long, upMs: Long): Long = if (triggerMs < nowMs - upMs + STARTING_MS) LATE_GRACE_MS else RING_GRACE_MS

    /** Minutes since local midnight of [ms] in [zone]. */
    fun minuteOfDay(ms: Long, zone: ZoneId): Int {
        val t = Instant.ofEpochMilli(ms).atZone(zone)
        return t.hour * 60 + t.minute
    }

    /** "1:05:00" / "5:00" / "0:07" (rounded up to whole seconds, as countdowns read). */
    fun formatDuration(ms: Long, roundUp: Boolean = true): String {
        val totalS = if (roundUp) (ms.coerceAtLeast(0L) + 999L) / 1000L else ms.coerceAtLeast(0L) / 1000L
        val h = totalS / 3600
        val m = (totalS / 60) % 60
        val s = totalS % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }
}
