package dev.clockform.clock.render

import android.os.SystemClock
import dev.clockform.clock.core.BurstKind
import dev.clockform.clock.core.SceneBus
import dev.clockform.clock.core.SceneEvent
import dev.clockform.clock.core.StopwatchSnapshot
import dev.clockform.clock.core.TimerSnapshot
import java.util.Locale
import java.util.TimeZone
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Everything the scene uniforms need, computed once per frame from SceneBus, the wall clock and elapsedRealtime,
 * with the engine's own smoothing. Allocation-free per frame (time zone, locale and date text refresh rarely).
 */
internal class SceneInputs(private val bursts: BurstRing) {
    // ---- time ----
    var time = 0.0
        private set
    var dt = 0f
        private set
    /** Clock for particles: slows down while the veil is up. */
    var particleTime = 0.0
        private set
    var nowElapsed = 0L
        private set
    var nowWall = 0L
        private set

    // ---- calendar (local time) ----
    private var tz: TimeZone = TimeZone.getDefault()
    private var tzCheckedAt = Long.MIN_VALUE
    var locale: Locale = Locale.getDefault()
        private set
    var hour = 0
        private set
    var minute = 0
        private set
    var second = 0
        private set
    private var epochDay = Long.MIN_VALUE
    var dateString = ""
        private set
    var amString = "AM"
        private set
    var pmString = "PM"
        private set
    var use24h = false
        private set

    // ---- snapshots of SceneBus, read once per frame ----
    var timerSnap = TimerSnapshot()
        private set
    /** All timers (SceneBus.timers); [timerSnap] is the focused one the hero shows. */
    var timers: List<TimerSnapshot> = emptyList()
        private set
    var swSnap = StopwatchSnapshot()
        private set
    var nextAlarmAt = 0L
        private set
    var dialPreviewMs = -1L
        private set
    var ringingRaw = 0f
        private set
    var ringingMinuteOfDay = -1
        private set
    var insetTop = 0f
        private set
    var insetBottom = 0f
        private set
    var insetLeft = 0f
        private set
    var insetRight = 0f
        private set

    // ---- uniform values ----
    val clock = FloatArray(4)
    val day = FloatArray(4)
    val modeW = FloatArray(4)
    var modePos = 0f
        private set
    val timer = FloatArray(4)
    val stopwatch = FloatArray(4)
    val alarm = FloatArray(4)
    /** Touch in surface pixels (top-left origin); converted to target pixels at upload. */
    var touchX = 0f
        private set
    var touchY = 0f
        private set
    var touchPressed = 0f
        private set
    var touchAge = 1e4f
        private set
    /** Latest burst in surface pixels (top-left origin). */
    var burstX = 0f
        private set
    var burstY = 0f
        private set
    var burstAge = 1e4f
        private set
    var burstStrength = 0f
        private set
    var burstKind = 0f
        private set
    var energy = 0f
        private set
    var veil = 0f
        private set
    var motion = 1f
        private set

    // ---- smoothing state ----
    private val modeSpring = CritSpring(SceneBus.mode.ordinal.toFloat())
    private val timerFraction = JumpSmoother(0.02f, 9f)
    private val urgency = CritSpring()
    private val swRunning = CritSpring()
    private val ringing = CritSpring()
    private val pressed = CritSpring()
    private val energyOut = CritSpring()
    private val veilSpring = CritSpring()
    private var energyRaw = 0f
    private var touchDownAt = -1e9
    private var burstAt = -1e9
    private var ringStart = -1.0
    private var started = false

    fun update(dtSec: Float, heroScreenX: Float, heroScreenY: Float) {
        dt = dtSec
        time += dtSec
        nowElapsed = SystemClock.elapsedRealtime()
        nowWall = System.currentTimeMillis()
        val d = dtSec

        veilSpring.update(SceneBus.veil.coerceIn(0f, 1f), 7f, d)
        veil = veilSpring.x.coerceIn(0f, 1f)
        motion = Ease.approach(motion, SceneBus.motion.coerceIn(0f, 1f), 4f, d)
        particleTime += d * (1f - 0.7f * veil)

        updateCalendar()
        updateMode(d)

        timerSnap = SceneBus.timer
        timers = SceneBus.timers
        swSnap = SceneBus.stopwatch
        nextAlarmAt = SceneBus.nextAlarmAt
        dialPreviewMs = SceneBus.dialPreviewMs
        ringingRaw = SceneBus.ringing
        ringingMinuteOfDay = SceneBus.ringingMinuteOfDay
        insetTop = SceneBus.insetTopPx
        insetBottom = SceneBus.insetBottomPx
        insetLeft = SceneBus.insetLeftPx
        insetRight = SceneBus.insetRightPx
        use24h = SceneBus.use24h

        updateTimer(d)
        updateStopwatch(d)
        updateAlarm(d)
        drainEvents(heroScreenX, heroScreenY)

        pressed.update(if (touchDownNow) 1f else 0f, 18f, d)
        touchPressed = pressed.x.coerceIn(0f, 1f)
        touchAge = if (touchDownAt < -1e8) 1e4f else min(1e4, time - touchDownAt).toFloat()
        burstAge = if (burstAt < -1e8) 1e4f else min(1e4, time - burstAt).toFloat()

        energyRaw *= exp(-d / 1.4f)
        val floorE = max(alarm[1], timer[3] * 0.9f)
        energyRaw = max(energyRaw, floorE)
        energyOut.update(energyRaw.coerceIn(0f, 1f), 14f, d)
        energy = energyOut.x.coerceIn(0f, 1f)
        started = true
    }

    /** Offset of local time from UTC at [millis]. Allocation-free. */
    fun offsetAt(millis: Long): Int = tz.getOffset(millis)

    private var touchDownNow = false

    private fun updateCalendar() {
        if (nowElapsed - tzCheckedAt > 5_000L || tzCheckedAt == Long.MIN_VALUE) {
            tzCheckedAt = nowElapsed
            tz = TimeZone.getDefault()
            val l = Locale.getDefault()
            if (l != locale || !started) {
                locale = l
                val ap = DateText.amPm(l)
                amString = ap[0]
                pmString = ap[1]
                epochDay = Long.MIN_VALUE
            }
        }
        val local = nowWall + tz.getOffset(nowWall)
        val dayMs = Math.floorMod(local, 86_400_000L)
        val ed = Math.floorDiv(local, 86_400_000L)
        val hoursD = dayMs / 3_600_000.0
        hour = (dayMs / 3_600_000L).toInt()
        minute = ((dayMs / 60_000L) % 60L).toInt()
        second = ((dayMs / 1000L) % 60L).toInt()
        clock[0] = hoursD.toFloat()
        clock[1] = ((dayMs % 3_600_000L) / 60_000.0).toFloat()
        clock[2] = ((dayMs % 60_000L) / 1000.0).toFloat()

        if (ed != epochDay) {
            epochDay = ed
            civilFromDays(ed)
            dateString = DateText.format(nowWall, locale)
        }
        // Monday = 0: 1970-01-01 was a Thursday.
        val dow = Math.floorMod(ed + 3L, 7L).toInt()
        clock[3] = dow + (hoursD / 24.0).toFloat()
        val leap = (civYear % 4L == 0L && civYear % 100L != 0L) || civYear % 400L == 0L
        val daysInYear = if (leap) 366f else 365f
        val dayOfYear = (ed - daysFromCivil(civYear, 1, 1)).toFloat()
        day[0] = ((dayOfYear + hoursD / 24.0) / daysInYear).toFloat()
        day[1] = (0.5 - 0.5 * cos(2.0 * PI * hoursD / 24.0)).toFloat()
        val dim = DAYS_IN_MONTH[civMonth - 1] + if (civMonth == 2 && leap) 1 else 0
        day[2] = (civMonth - 1) + ((civDay - 1) + hoursD / 24.0).toFloat() / dim
        day[3] = 0f
    }

    private var civYear = 1970L
    private var civMonth = 1
    private var civDay = 1

    private fun civilFromDays(z0: Long) {
        val z = z0 + 719_468L
        val era = Math.floorDiv(z, 146_097L)
        val doe = z - era * 146_097L
        val yoe = (doe - doe / 1460L + doe / 36_524L - doe / 146_096L) / 365L
        val doy = doe - (365L * yoe + yoe / 4L - yoe / 100L)
        val mp = (5L * doy + 2L) / 153L
        civDay = (doy - (153L * mp + 2L) / 5L + 1L).toInt()
        civMonth = (if (mp < 10L) mp + 3L else mp - 9L).toInt()
        civYear = yoe + era * 400L + if (civMonth <= 2) 1L else 0L
    }

    private fun daysFromCivil(y0: Long, m: Int, dd: Int): Long {
        val y = if (m <= 2) y0 - 1L else y0
        val era = Math.floorDiv(y, 400L)
        val yoe = y - era * 400L
        val mp = ((m + 9) % 12).toLong()
        val doy = (153L * mp + 2L) / 5L + dd - 1L
        val doe = yoe * 365L + yoe / 4L - yoe / 100L + doy
        return era * 146_097L + doe - 719_468L
    }

    private fun updateMode(d: Float) {
        val drag = SceneBus.modeDrag
        val dragging = !drag.isNaN()
        val target = if (dragging) drag.coerceIn(0f, 3f) else SceneBus.mode.ordinal.toFloat()
        modeSpring.update(target, if (dragging) 30f else 10f, d)
        val p = modeSpring.x.coerceIn(0f, 3f)
        modePos = p
        modeW[0] = 0f; modeW[1] = 0f; modeW[2] = 0f; modeW[3] = 0f
        if (p >= 3f) {
            modeW[3] = 1f
        } else {
            val i = floor(p).toInt().coerceIn(0, 2)
            val s = Ease.smoothstep(0f, 1f, p - i)
            modeW[i] = 1f - s
            modeW[i + 1] = s
        }
    }

    private fun updateTimer(d: Float) {
        val snap = timerSnap
        val preview = dialPreviewMs
        val remaining = if (preview >= 0L) preview else snap.remainingAt(nowElapsed)
        val frac = if (preview >= 0L) (if (preview > 0L) 1f else 0f) else snap.fractionAt(nowElapsed)
        timer[0] = timerFraction.update(frac, d).coerceIn(0f, 1f)
        timer[1] = remaining / 1000f
        timer[2] = snap.state.ordinal.toFloat()
        val urg = when (snap.state) {
            TimerSnapshot.State.RINGING -> 1f
            TimerSnapshot.State.RUNNING -> if (remaining < 10_000L) 1f - remaining / 10_000f else 0f
            else -> 0f
        }
        urgency.update(urg, 6f, d)
        timer[3] = urgency.x.coerceIn(0f, 1f)
    }

    private fun updateStopwatch(d: Float) {
        val snap = swSnap
        val el = snap.elapsedAt(nowElapsed)
        stopwatch[0] = el / 1000f
        swRunning.update(if (snap.running) 1f else 0f, 8f, d)
        stopwatch[1] = swRunning.x.coerceIn(0f, 1f)
        stopwatch[2] = (el % 1000L) / 1000f
        val laps = snap.laps
        stopwatch[3] = if (laps.isEmpty()) 1e4f else (el - laps[laps.size - 1]) / 1000f
    }

    private fun updateAlarm(d: Float) {
        val next = nextAlarmAt
        alarm[0] = if (next > 0L) max(0L, next - nowWall) / 3_600_000f else -1f
        val raw = ringingRaw.coerceIn(0f, 1f)
        ringing.update(raw, 4f, d)
        alarm[1] = ringing.x.coerceIn(0f, 1f)
        if (raw > 0f) {
            if (ringStart < 0.0) ringStart = time
        } else {
            ringStart = -1.0
        }
        alarm[2] = if (ringStart < 0.0) 0f else (time - ringStart).toFloat()
        alarm[3] = 0f
    }

    private fun drainEvents(heroX: Float, heroY: Float) {
        var guard = 0
        while (guard++ < 256) {
            val e = SceneBus.events.poll() ?: break
            when (e) {
                is SceneEvent.Touch -> {
                    touchX = e.x
                    touchY = e.y
                    when (e.action) {
                        0 -> {
                            touchDownNow = true
                            touchDownAt = time
                        }
                        2 -> touchDownNow = false
                    }
                }
                is SceneEvent.Burst -> {
                    val x = if (e.x.isNaN()) heroX else e.x
                    val y = if (e.y.isNaN()) heroY else e.y
                    val s = max(0f, e.strength)
                    // uBurst keeps a strong recent burst until it has decayed below the new one.
                    val held = if (burstAt < -1e8) 0f else burstStrength * exp(-(time - burstAt).toFloat() / 1.5f)
                    if (s >= held) {
                        burstX = x
                        burstY = y
                        burstStrength = s
                        burstKind = e.kind.ordinal.toFloat()
                        burstAt = time
                    }
                    bursts.add(e.kind.ordinal, x, y, s, particleTime, e.x.isNaN() || e.y.isNaN())
                    energyRaw = min(1f, energyRaw + ENERGY_KICK[e.kind.ordinal] * s)
                }
            }
        }
    }

    companion object {
        private val DAYS_IN_MONTH = intArrayOf(31, 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31)
        /** Energy added per burst, by BurstKind ordinal. */
        private val ENERGY_KICK = FloatArray(BurstKind.entries.size) { i ->
            when (BurstKind.entries[i]) {
                BurstKind.TAP -> 0.12f
                BurstKind.MODE_CHANGE -> 0.15f
                BurstKind.TIMER_COMPLETE -> 1f
                BurstKind.ALARM_DISMISS -> 0.8f
                BurstKind.MILESTONE, BurstKind.THEME_CHANGE -> 0.5f
                else -> 0.3f
            }
        }
    }
}
