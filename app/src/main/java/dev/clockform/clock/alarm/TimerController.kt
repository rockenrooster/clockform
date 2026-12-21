package dev.clockform.clock.alarm

import android.content.Context
import android.os.SystemClock
import android.util.Log
import dev.clockform.clock.core.SceneBus
import dev.clockform.clock.core.TimerSnapshot
import dev.clockform.clock.core.TimerSnapshot.State
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

/**
 * The countdown timer. Time is elapsedRealtime-based (immune to sleep and wall-clock changes); the end is
 * scheduled with setAlarmClock at wall time `now + remaining`, re-derived from elapsedRealtime on every change
 * and on TIME_SET. The wall-clock end is persisted too, so a reboot (which resets elapsedRealtime) is survived:
 * an end that passed while the device was off rings once on boot.
 *
 * Every change keeps three things consistent: the persisted state, the scheduled alarm, the ongoing notification.
 * Main thread only.
 */
object TimerController {
    private const val FILE = "timer.json"

    private val _state = MutableStateFlow(TimerSnapshot())
    val state: StateFlow<TimerSnapshot> = _state.asStateFlow()

    private lateinit var app: Context
    private lateinit var store: JsonFile
    @Volatile private var initialized = false

    /** Wall-clock end while RUNNING (for notifications, AlarmManager and reboots), 0 otherwise. */
    private var endWall = 0L

    fun start(durationMs: Long) {
        if (durationMs <= 0L || !initialized) return
        val wasRinging = _state.value.state == State.RINGING
        apply(TimerSnapshot(State.RUNNING, durationMs, SystemClock.elapsedRealtime() + durationMs, 0L))
        if (wasRinging) RingService.endTimerQuietly()
    }

    fun pause() {
        val s = _state.value
        if (s.state != State.RUNNING) return
        val left = s.remainingAt(SystemClock.elapsedRealtime())
        apply(TimerSnapshot(State.PAUSED, s.durationMs, 0L, left))
    }

    fun resume() {
        val s = _state.value
        if (s.state != State.PAUSED) return
        if (s.remainingMs <= 0L) { reset(); return }
        apply(TimerSnapshot(State.RUNNING, s.durationMs, SystemClock.elapsedRealtime() + s.remainingMs, 0L))
    }

    /** Back to IDLE, keeping the duration as the preset. Also silences a ringing timer. */
    fun reset() {
        val s = _state.value
        if (!initialized) return
        apply(TimerSnapshot(State.IDLE, s.durationMs, 0L, 0L))
        if (s.state == State.RINGING) RingService.endTimerQuietly()
    }

    /**
     * Adds (or with a negative value removes) time. RUNNING/PAUSED: extends the remaining time and the duration.
     * IDLE: changes the preset. RINGING: silences it and restarts with [ms] ("+1 min").
     */
    fun addMs(ms: Long) {
        val s = _state.value
        if (!initialized) return
        val now = SystemClock.elapsedRealtime()
        when (s.state) {
            State.RUNNING -> {
                val left = (s.endElapsed - now + ms).coerceAtLeast(0L)
                apply(s.copy(endElapsed = now + left, durationMs = (s.durationMs + ms).coerceAtLeast(left)))
            }
            State.PAUSED -> {
                val left = (s.remainingMs + ms).coerceAtLeast(0L)
                apply(s.copy(remainingMs = left, durationMs = (s.durationMs + ms).coerceAtLeast(left)))
            }
            State.IDLE -> apply(s.copy(durationMs = (s.durationMs + ms).coerceAtLeast(0L)))
            State.RINGING -> {
                if (ms <= 0L) return
                apply(TimerSnapshot(State.RUNNING, ms, now + ms, 0L))
                RingService.endTimerQuietly()
            }
        }
    }

    // ---- package-internal ----

    internal fun init(context: Context) {
        if (initialized) return
        app = context.applicationContext
        store = JsonFile(app, FILE)
        initialized = true
        restore()
    }

    /**
     * The timer's AlarmManager entry fired. Rings only if the timer is still RUNNING and actually at its end, so a
     * stale or duplicate delivery can never ring twice (RINGING is persisted before the sound starts).
     */
    internal fun onFired(context: Context) {
        val s = _state.value
        if (s.state != State.RUNNING) {
            Log.i(TAG, "timer alarm ignored in state ${s.state}")
            return
        }
        val left = s.endElapsed - SystemClock.elapsedRealtime()
        if (left > AlarmMath.EARLY_TOLERANCE_MS) {
            apply(s) // early or stale (time was added): re-arm at the right moment
            return
        }
        apply(s.copy(state = State.RINGING))
        RingService.ringTimer(context)
    }

    /** The ring session for the timer ended (dismissed or timed out). */
    internal fun onRingEnded() {
        val s = _state.value
        if (s.state == State.RINGING) apply(TimerSnapshot(State.IDLE, s.durationMs, 0L, 0L))
    }

    /** TIME_SET and friends: the wall-clock end must be re-derived from elapsedRealtime. */
    internal fun reschedule() {
        if (!initialized) return
        val s = _state.value
        if (s.state == State.RUNNING || s.state == State.PAUSED) apply(s)
    }

    private fun apply(next: TimerSnapshot) {
        val nowE = SystemClock.elapsedRealtime()
        val nowW = System.currentTimeMillis()
        endWall = if (next.state == State.RUNNING) nowW + (next.endElapsed - nowE) else 0L
        _state.value = next
        SceneBus.timer = next
        save(next, nowE)
        try {
            if (next.state == State.RUNNING) {
                // A past end (reboot catch-up) fires immediately, through the alarm path (FGS-start exemption).
                AlarmScheduler.scheduleTimer(app, maxOf(endWall, nowW + 250L))
            } else {
                AlarmScheduler.cancelTimer(app)
            }
        } catch (e: Exception) {
            Log.e(TAG, "timer scheduling failed", e)
        }
        Notifications.updateTimer(app, next, endWall)
    }

    private fun save(s: TimerSnapshot, nowElapsed: Long) {
        store.write(
            JSONObject()
                .put("state", s.state.name)
                .put("duration", s.durationMs)
                .put("endElapsed", s.endElapsed)
                .put("remaining", s.remainingMs)
                .put("endWall", endWall)
                .put("boot", Boot.count(app))
                .put("savedElapsed", nowElapsed),
        )
    }

    private fun restore() {
        val o = store.read()
        if (o == null) {
            SceneBus.timer = _state.value
            return
        }
        val state = State.entries.firstOrNull { it.name == o.optString("state") } ?: State.IDLE
        val duration = o.optLong("duration", 0L).coerceAtLeast(0L)
        val savedEndElapsed = o.optLong("endElapsed", 0L)
        val remaining = o.optLong("remaining", 0L).coerceAtLeast(0L)
        val savedEndWall = o.optLong("endWall", 0L)
        val sameBoot = Boot.isSameBoot(app, o.optInt("boot", -1), o.optLong("savedElapsed", Long.MAX_VALUE))
        val nowE = SystemClock.elapsedRealtime()
        val nowW = System.currentTimeMillis()
        when (state) {
            State.IDLE -> apply(TimerSnapshot(State.IDLE, duration, 0L, 0L))
            State.PAUSED -> apply(TimerSnapshot(State.PAUSED, duration, 0L, remaining))
            State.RUNNING -> {
                val end = if (sameBoot) savedEndElapsed else nowE + (savedEndWall - nowW).coerceAtLeast(0L)
                // apply() re-arms the alarm; an end already passed fires at once and rings exactly once.
                apply(TimerSnapshot(State.RUNNING, duration, end, 0L))
            }
            State.RINGING -> {
                // A previous process died while this timer rang: it already rang, so never ring it again.
                apply(TimerSnapshot(State.IDLE, duration, 0L, 0L))
                Notifications.postMissedTimer(app, duration)
            }
        }
    }
}
