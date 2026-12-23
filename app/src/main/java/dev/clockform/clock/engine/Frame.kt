package dev.clockform.clock.engine

import android.os.SystemClock
import dev.clockform.clock.core.Mode
import dev.clockform.clock.core.Pulse
import dev.clockform.clock.core.SceneEvent
import dev.clockform.clock.core.SceneState
import dev.clockform.clock.core.StopwatchSnapshot
import dev.clockform.clock.core.TimeBus
import dev.clockform.clock.core.TimerSnapshot
import java.nio.FloatBuffer
import java.util.Locale
import java.util.TimeZone
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Everything the shaders know about this moment, once per frame: the `Frame` uniform block of lib/frame.glsl.
 * Reads [SceneState] and [TimeBus], does all smoothing. Allocation-free per frame.
 */
internal class Frame(val state: SceneState) {
    /** std140 image of the uniform block. */
    val data = FloatArray(VEC4S * 4)
    private val bytes = Gl.direct(VEC4S * 16)
    private val floats: FloatBuffer = bytes.asFloatBuffer()

    // ---- the moment ----
    var time = 0.0; private set
    var dt = 0f; private set
    var nowElapsed = 0L; private set
    var nowWall = 0L; private set
    var hour = 0; private set
    var minute = 0; private set
    var second = 0; private set
    /** Fractions of the current second, minute. */
    var subSecond = 0f; private set
    var locale: Locale = Locale.getDefault(); private set
    /** Changes when the date, the locale or the zone does: labels and daily bakes depend on it. */
    var dateKey = 0; private set
    var epochDay = Long.MIN_VALUE; private set
    private var tz: TimeZone = TimeZone.getDefault()
    private var tzSeen: TimeZone? = null
    private var tzCheckedAt = Long.MIN_VALUE
    val zone: TimeZone get() = tz

    var timer = TimerSnapshot(); private set
    var stopwatch = StopwatchSnapshot(); private set
    var nextAlarmAt = 0L; private set
    var dialMs = -1L; private set

    // ---- smoothed ----
    val modeW = FloatArray(4)
    var modePos = 0f; private set
    var ring = 0f; private set
    var veil = 0f; private set
    var night = 0f; private set
    var motion = 1f; private set
    var energy = 0f; private set
    private var energyRaw = 0f
    private val modeSpring = Spring(state.mode.ordinal.toFloat())
    private val fraction = Glide(0.02f, 9f)
    private val urgency = Spring(); private val active = Spring()
    private val running = Spring(); private val ringSpring = Spring(); private val dawnSpring = Spring()
    private val press = Spring(); private val veilSpring = Spring(); private val nightSpring = Spring(); private val energySpring = Spring()
    private var flow = 0.0
    private var calm = 0.0
    private var ringStart = -1.0
    private var touching = false
    private var touchX = 0f; private var touchY = 0f; private var touchAt = -1e9
    private var pulseX = 0f; private var pulseY = 0f; private var pulseAt = -1e9; private var pulseS = 0f; private var pulseKind = 0f
    private val ripples = FloatArray(RIPPLES * 4) { if (it % 4 == 2) -1e6f else 0f }
    private var rippleNext = 0
    private var lastSecond = -1; private var lastMinute = -1; private var lastHour = -1
    private var secondAt = -1e9; private var minuteAt = -1e9; private var hourAt = -1e9
    /** Impulses of this frame, for the numerals and simulations: how many, and the strongest. */
    var pulsesNow = 0; private set
    /** Uptime of the last thing worth full frame rate (touch, impulse, mode or style change). */
    var busyUntil = 0.0

    private var w = 1f
    private var h = 1f

    /** [heroX], [heroY]: the numerals' centre in surface pixels, origin top-left (impulses without a place start there). */
    fun update(frameDt: Float, width: Int, height: Int, density: Float, sceneScale: Float, heroX: Float, heroY: Float, tilt: Tilt) {
        dt = frameDt
        time += dt
        if (time > WRAP) { time -= WRAP; shiftTimes(-WRAP) }
        w = width.toFloat(); h = height.toFloat()
        nowElapsed = SystemClock.elapsedRealtime()
        nowWall = System.currentTimeMillis() + Dev.clockOffsetMs
        if (Dev.frozenWallMs > 0L) nowWall = Dev.frozenWallMs

        veil = veilSpring.update(state.veil.coerceIn(0f, 1f), 7f, dt).coerceIn(0f, 1f)
        night = nightSpring.update(state.night.coerceIn(0f, 1f), 3f, dt).coerceIn(0f, 1f)
        motion = approach(motion, state.motion.coerceIn(0f, 1f), 4f, dt)
        calm += dt * (1f - 0.75f * veil) * mix(0.35f, 1f, motion)

        timer = TimeBus.timer; stopwatch = TimeBus.stopwatch; nextAlarmAt = (if (state.editAt > 0L) state.editAt else TimeBus.nextAlarmAt); dialMs = state.dialMs
        calendar()
        mode()
        val run = running.update(if (stopwatch.running) 1f else 0f, 6f, dt).coerceIn(0f, 1f)
        flow += dt * (1.0 + 2.2 * run * modeW[3] + 3.0 * ring) * (1f - 0.75f * veil) * mix(0.35f, 1f, motion)

        val raw = state.ringing.coerceIn(0f, 1f)
        ring = ringSpring.update(raw, 3f, dt).coerceIn(0f, 1f)
        if (raw > 0f) { if (ringStart < 0.0) ringStart = time } else ringStart = -1.0

        // ---- the uniform block ----
        put(0, w, h, density, sceneScale)
        put(1, time.toFloat(), dt, calm.toFloat(), motion)
        put(5, 0f, 0f, 0f, 0f)
        timerBlock()
        val el = stopwatch.elapsedAt(nowElapsed)
        val laps = stopwatch.laps
        put(6, (el % 3_600_000L) / 1000f, run, (flow % 4096.0).toFloat(), if (laps.isEmpty()) 1e4f else (el - laps[laps.size - 1]) / 1000f)
        put(7, if (nextAlarmAt > 0L) max(0L, nextAlarmAt - nowWall) / 3_600_000f else -1f, ring,
            if (ringStart < 0.0) 0f else (time - ringStart).toFloat(), dawnSpring.update(state.dawn.coerceIn(0f, 1f), 2f, dt).coerceIn(0f, 1f))
        events(heroX, heroY)
        put(8, touchX, h - touchY, press.update(if (touching) 1f else 0f, 18f, dt).coerceIn(0f, 1f), age(touchAt))
        put(9, pulseX, h - pulseY, age(pulseAt), pulseS)
        energyRaw *= exp(-dt / 1.4f)
        energyRaw = max(energyRaw, max(ring, data[5 * 4 + 3] * 0.8f))
        energy = energySpring.update(energyRaw.coerceIn(0f, 1f), 14f, dt).coerceIn(0f, 1f)
        put(10, pulseKind, energy, veil, night)
        put(11, tilt.x * motion, tilt.y * motion, tilt.gx, tilt.gy)
        put(BEAT, age(secondAt), age(minuteAt), age(hourAt), 0f)
        for (i in 0 until RIPPLES) {
            val a = ripples[i * 4 + 2]
            put(RIPPLE + i, ripples[i * 4], ripples[i * 4 + 1], if (a < -1e5f) 1e4f else min(1e4, time - a).toFloat(), ripples[i * 4 + 3])
        }
    }

    private fun age(at: Double): Float = if (at < -1e8) 1e4f else min(1e4, time - at).toFloat()

    fun put(i: Int, x: Float, y: Float, z: Float, ww: Float) { val o = i * 4; data[o] = x; data[o + 1] = y; data[o + 2] = z; data[o + 3] = ww }

    /** The block as a buffer, ready for glBufferSubData. */
    fun buffer(): java.nio.ByteBuffer { floats.position(0); floats.put(data, 0, data.size); bytes.position(0); return bytes }

    fun offsetAt(millis: Long): Int = tz.getOffset(millis)

    private fun calendar() {
        val wanted = state.zone
        if (tzCheckedAt == Long.MIN_VALUE || nowElapsed - tzCheckedAt > 5_000L || wanted !== tzSeen) {
            tzCheckedAt = nowElapsed
            tzSeen = wanted
            val z = wanted ?: TimeZone.getDefault()
            val l = Locale.getDefault()
            if (z.id != tz.id || l != locale || dateKey == 0) { tz = z; locale = l; dateKey++; epochDay = Long.MIN_VALUE }
        }
        val local = nowWall + tz.getOffset(nowWall)
        val inDay = Math.floorMod(local, 86_400_000L)
        val ed = Math.floorDiv(local, 86_400_000L)
        hour = (inDay / 3_600_000L).toInt()
        minute = ((inDay / 60_000L) % 60L).toInt()
        second = ((inDay / 1000L) % 60L).toInt()
        subSecond = (inDay % 1000L) / 1000f
        val hours = inDay / 3_600_000.0
        if (ed != epochDay) { epochDay = ed; dateKey++ }
        if (second != lastSecond) { if (lastSecond >= 0) secondAt = time - subSecond; lastSecond = second }
        if (minute != lastMinute) { if (lastMinute >= 0) { minuteAt = time; busyUntil = time + 3.0 }; lastMinute = minute }
        if (hour != lastHour) { if (lastHour >= 0) hourAt = time; lastHour = hour }
        put(2, hours.toFloat(), ((inDay % 3_600_000L) / 60_000.0).toFloat(), ((inDay % 60_000L) / 1000.0).toFloat(), Math.floorMod(ed + 3L, 7L) + (hours / 24.0).toFloat())
        val seed = hash(ed)
        put(3, (hours / 24.0).toFloat(), sin((hours - 6.0) / 12.0 * PI).toFloat(), (Math.floorMod(ed + 0L, 365L) / 365f), seed)
    }

    private fun hash(v: Long): Float { var x = v * -0x61c8864680b583ebL; x = x xor (x ushr 31); return ((x and 0xFFFFFFL).toFloat() / 0x1000000).coerceIn(0f, 0.9999f) }

    private fun mode() {
        val drag = state.modeDrag
        val dragging = !drag.isNaN()
        val goal = if (dragging) drag.coerceIn(0f, 3f) else state.mode.ordinal.toFloat()
        val p = modeSpring.update(goal, if (dragging) 34f else 11f, dt).coerceIn(0f, 3f)
        if (dragging || !modeSpring.settledAt(goal, 0.002f)) busyUntil = max(busyUntil, time + 0.5)
        modePos = p
        java.util.Arrays.fill(modeW, 0f)
        if (p >= 3f) modeW[3] = 1f else {
            val i = floor(p).toInt().coerceIn(0, 2)
            val s = smoothstep(0f, 1f, p - i)
            modeW[i] = 1f - s; modeW[i + 1] = s
        }
        put(4, modeW[0], modeW[1], modeW[2], modeW[3])
    }

    private fun timerBlock() {
        val dial = dialMs
        val left = if (dial >= 0L) dial else timer.remainingAt(nowElapsed)
        val f = if (dial >= 0L) (if (dial > 0L) 1f else 0f) else if (timer.state == TimerSnapshot.State.IDLE) 1f else timer.fractionAt(nowElapsed)
        val isActive = timer.state == TimerSnapshot.State.RUNNING || timer.state == TimerSnapshot.State.PAUSED
        val u = when (timer.state) {
            TimerSnapshot.State.RINGING -> 1f
            TimerSnapshot.State.RUNNING -> if (left < 10_000L) 1f - left / 10_000f else 0f
            else -> 0f
        }
        val on = if (state.mode == Mode.TIMER) 1f else 0f
        put(5, fraction.update(f, dt).coerceIn(0f, 1f), left / 1000f, active.update(if (isActive) 1f else 0f, 5f, dt).coerceIn(0f, 1f),
            urgency.update(u * on, 6f, dt).coerceIn(0f, 1f))
    }

    private fun events(heroX: Float, heroY: Float) {
        pulsesNow = 0
        var guard = 0
        while (guard++ < 256) {
            when (val e = state.events.poll() ?: break) {
                is SceneEvent.Touch -> {
                    touchX = e.x; touchY = e.y
                    when (e.action) { 0 -> { touching = true; touchAt = time; ripple(e.x, e.y, 0.6f) }; 2 -> touching = false }
                    busyUntil = max(busyUntil, time + 2.5)
                }
                is SceneEvent.Impulse -> {
                    val x = if (e.x.isNaN()) heroX else e.x
                    val y = if (e.y.isNaN()) heroY else e.y
                    val s = max(0f, e.strength)
                    // A strong recent impulse stays until it has decayed below the new one.
                    val held = if (pulseAt < -1e8) 0f else pulseS * exp(-(time - pulseAt).toFloat() / 1.5f)
                    if (s >= held) { pulseX = x; pulseY = y; pulseS = s; pulseKind = e.kind.ordinal.toFloat(); pulseAt = time }
                    ripple(x, y, s)
                    energyRaw = min(1f, energyRaw + KICK[e.kind.ordinal] * s)
                    pulsesNow++
                    busyUntil = max(busyUntil, time + 4.0)
                }
            }
        }
    }

    private fun ripple(x: Float, y: Float, s: Float) {
        val o = rippleNext * 4
        ripples[o] = x; ripples[o + 1] = h - y; ripples[o + 2] = time.toFloat(); ripples[o + 3] = s
        rippleNext = (rippleNext + 1) % RIPPLES
    }

    private fun shiftTimes(by: Double) {
        touchAt += by; pulseAt += by; secondAt += by; minuteAt += by; hourAt += by; busyUntil += by
        if (ringStart >= 0.0) ringStart = max(0.0, ringStart + by)
        for (i in 0 until RIPPLES) ripples[i * 4 + 2] += by.toFloat()
    }

    companion object {
        /** Seconds after which shader time starts again: float precision stays below half a millisecond. */
        private const val WRAP = 7200.0
        const val SLOTS = 16
        const val RIPPLES = 8
        const val ACTORS = 32
        const val HERO = 12
        const val BEAT = 13
        const val FIELD_BOX = 14
        const val BASE = 15
        const val ACCENT = 16
        const val INK = 17
        const val SLOT_A = 18
        const val SLOT_B = SLOT_A + SLOTS
        const val RIPPLE = SLOT_B + SLOTS
        const val ACT = RIPPLE + RIPPLES
        const val VEC4S = ACT + ACTORS

        private val KICK = FloatArray(Pulse.entries.size) { i ->
            when (Pulse.entries[i]) {
                Pulse.TAP -> 0.12f
                Pulse.MODE -> 0.15f
                Pulse.TIMER_COMPLETE -> 1f
                Pulse.ALARM_DISMISS -> 0.8f
                Pulse.MILESTONE, Pulse.STYLE -> 0.5f
                else -> 0.3f
            }
        }
    }
}
