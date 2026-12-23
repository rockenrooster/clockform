package dev.clockform.clock.ui

import android.os.SystemClock
import dev.clockform.clock.alarm.StopwatchController
import dev.clockform.clock.alarm.TimerController
import dev.clockform.clock.core.Cue
import dev.clockform.clock.core.Mode
import dev.clockform.clock.core.Pulse
import dev.clockform.clock.core.SceneState
import dev.clockform.clock.core.SettingsStore
import dev.clockform.clock.core.StopwatchSnapshot
import dev.clockform.clock.core.TimerSnapshot
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Moments that come by themselves while the app is visible: the hour, a timer's last ten seconds, a round of an
 * interval, a stopwatch's minutes. Each is heard, felt and seen at once, on the true second. Ringing belongs to alarm/.
 */
object Conductor {
    private var scope: CoroutineScope? = null
    private val seen = HashMap<Int, TimerSnapshot.State>()
    private var tock = false

    fun start(scene: SceneState) {
        if (scope != null) return
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope = s
        seen.clear(); TimerController.timers.value.forEach { seen[it.id] = it.state }
        TimerController.onStep = { t -> Fx.moment(if (t.isRest) Cue.TIMER_SET else Cue.MINUTE_CHIME, Pulse.MILESTONE); true }
        s.launch { clock(scene) }
        s.launch { TimerController.timers.collectLatest { list -> coroutineScope { for (t in list) launch { timer(t) } } } }
        s.launch { StopwatchController.state.collectLatest { watch(it) } }
    }

    fun stop() { scope?.cancel(); scope = null; TimerController.onStep = null }

    private suspend fun clock(scene: SceneState) {
        while (true) {
            delay(1000L - System.currentTimeMillis() % 1000L + 3L)
            if (scene.mode != Mode.CLOCK || !scene.modeDrag.isNaN() || scene.night > 0.5f) continue
            // The nearest second, so that waking a little early or late still names the right one.
            val t = Instant.ofEpochSecond((System.currentTimeMillis() + 300L) / 1000L).atZone(ZoneId.systemDefault())
            val s = SettingsStore.value
            when {
                t.second == 0 && t.minute == 0 -> { if (s.hourChime) Fx.moment(Cue.HOUR_CHIME, Pulse.MILESTONE) else Fx.pulse(Pulse.MILESTONE) }
                t.second == 0 -> Fx.pulse(Pulse.MILESTONE, strength = 0.35f)
                s.clockTick && scene.veil < 0.5f -> { tock = !tock; Fx.cue(Cue.CLOCK_TICK, if (tock) 0.5f else 0.42f, if (tock) 0.12f else -0.12f) }
            }
        }
    }

    private suspend fun timer(t: TimerSnapshot) {
        val was = seen.put(t.id, t.state)
        if (t.state == TimerSnapshot.State.RINGING && was == TimerSnapshot.State.RUNNING) Fx.pulse(Pulse.TIMER_COMPLETE)
        if (t.state != TimerSnapshot.State.RUNNING) return
        // Short interval steps get their last three seconds only.
        for (k in (if (t.isInterval) 3 else 10) downTo 1) {
            val wait = t.endElapsed - k * 1000L - SystemClock.elapsedRealtime()
            if (wait < -250L) continue
            if (wait > 0L) delay(wait)
            Fx.moment(Cue.TIMER_FINAL_TICK, Pulse.MILESTONE, strength = 0.35f + 0.65f * (10 - k) / 9f)
        }
    }

    private suspend fun watch(s: StopwatchSnapshot) {
        if (!s.running) return
        while (true) { val e = s.elapsedAt(SystemClock.elapsedRealtime()); delay((e / 60_000L + 1L) * 60_000L - e); Fx.moment(Cue.MINUTE_CHIME, Pulse.MILESTONE, strength = 0.6f) }
    }
}
