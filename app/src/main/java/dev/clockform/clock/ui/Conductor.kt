package dev.clockform.clock.ui

import android.os.SystemClock
import dev.clockform.clock.alarm.StopwatchController
import dev.clockform.clock.alarm.TimerController
import dev.clockform.clock.core.BurstKind
import dev.clockform.clock.core.Cue
import dev.clockform.clock.core.Mode
import dev.clockform.clock.core.SceneBus
import dev.clockform.clock.core.SettingsStore
import dev.clockform.clock.core.StopwatchSnapshot
import dev.clockform.clock.core.TimerSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

/**
 * The timeline of timed audiovisual moments while the app is visible (MainActivity starts it in onStart and stops
 * it in onStop). Every moment fires Feedback.cue and a scene Burst together, aligned to real boundaries:
 * wall-clock seconds for the clock, the timer's own end time for its final ten seconds, the stopwatch's elapsed
 * minutes. The ringing itself belongs to the alarm package.
 */
object Conductor {
    private var scope: CoroutineScope? = null
    /** Last seen state per timer id, to catch RUNNING → RINGING. */
    private val lastTimerState = HashMap<Int, TimerSnapshot.State>()
    private var tock = false

    fun start() {
        if (scope != null) return
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope = s
        lastTimerState.clear()
        TimerController.timers.value.forEach { lastTimerState[it.id] = it.state }
        s.launch { clock() }
        // Every timer counts down its own last ten seconds, focused or not.
        s.launch {
            TimerController.timers.collectLatest { list ->
                coroutineScope { for (t in list) launch { timer(t) } }
            }
        }
        s.launch { StopwatchController.state.collectLatest { stopwatch(it) } }
    }

    fun stop() {
        scope?.cancel()
        scope = null
    }

    private fun settledIn(mode: Mode) = SceneBus.mode == mode && SceneBus.modeDrag.isNaN()

    /** Clock tick (if enabled), minute chime, hour chime — on the clock face only. */
    private suspend fun clock() {
        while (true) {
            val now = System.currentTimeMillis()
            delay(1000L - now % 1000L + 3L)
            // Round to the nearest second so a slightly early or late wake still names the right one.
            val sec = (System.currentTimeMillis() + 300L) / 1000L
            if (!settledIn(Mode.CLOCK)) continue
            val t = Instant.ofEpochSecond(sec).atZone(ZoneId.systemDefault())
            val calm = SceneBus.veil < 0.5f
            when {
                t.second == 0 && t.minute == 0 -> Fx.moment(Cue.HOUR_CHIME, BurstKind.MILESTONE, strength = 1f)
                t.second == 0 -> Fx.moment(Cue.MINUTE_CHIME, BurstKind.MILESTONE, strength = 0.45f)
                SettingsStore.value.clockTick && calm -> {
                    tock = !tock
                    Fx.cue(Cue.CLOCK_TICK, if (tock) 0.5f else 0.42f, if (tock) 0.12f else -0.12f)
                    Fx.burst(BurstKind.MILESTONE, strength = 0.05f)
                }
            }
        }
    }

    /** The last ten seconds: a tick each second, rising in strength; a completion burst when it rings. */
    private suspend fun timer(s: TimerSnapshot) {
        val prev = lastTimerState[s.id]
        lastTimerState[s.id] = s.state
        if (s.state == TimerSnapshot.State.RINGING && prev == TimerSnapshot.State.RUNNING) {
            // Visual only: the ring service sounds the completion.
            Fx.burst(BurstKind.TIMER_COMPLETE, strength = 1f)
        }
        if (s.state != TimerSnapshot.State.RUNNING) return
        for (k in 10 downTo 1) {
            val at = s.endElapsed - k * 1000L
            val wait = at - SystemClock.elapsedRealtime()
            if (wait < -250L) continue // already past this one
            if (wait > 0L) delay(wait)
            val strength = 0.35f + 0.65f * (10 - k) / 9f
            Fx.moment(Cue.TIMER_FINAL_TICK, BurstKind.MILESTONE, strength = strength)
        }
    }

    /** Each whole minute of a running stopwatch. */
    private suspend fun stopwatch(s: StopwatchSnapshot) {
        if (!s.running) return
        while (true) {
            val e = s.elapsedAt(SystemClock.elapsedRealtime())
            val next = (e / 60_000L + 1L) * 60_000L
            delay(next - e)
            Fx.moment(Cue.MINUTE_CHIME, BurstKind.MILESTONE, strength = 0.6f)
        }
    }
}
