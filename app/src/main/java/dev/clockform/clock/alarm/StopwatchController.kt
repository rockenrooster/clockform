package dev.clockform.clock.alarm

import android.content.Context
import android.os.SystemClock
import dev.clockform.clock.core.SceneBus
import dev.clockform.clock.core.StopwatchSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * The stopwatch: elapsedRealtime-based, so process death is harmless; persisted (device-protected, atomic) with
 * the wall-clock start too, so a reboot while running carries on from the wall clock. A low-importance ongoing
 * notification shows it while it holds time. Main thread only.
 */
object StopwatchController {
    private const val FILE = "stopwatch.json"
    private const val MAX_LAPS = 999

    private val _state = MutableStateFlow(StopwatchSnapshot())
    val state: StateFlow<StopwatchSnapshot> = _state.asStateFlow()

    private lateinit var app: Context
    private lateinit var store: JsonFile
    @Volatile private var initialized = false

    /** Starts, or resumes after [pause]. */
    fun start() {
        val s = _state.value
        if (s.running || !initialized) return
        apply(s.copy(running = true, startElapsed = SystemClock.elapsedRealtime()))
    }

    fun pause() {
        val s = _state.value
        if (!s.running) return
        val now = SystemClock.elapsedRealtime()
        apply(s.copy(running = false, accumulatedMs = s.elapsedAt(now), startElapsed = 0L))
    }

    fun reset() {
        if (!initialized) return
        apply(StopwatchSnapshot())
    }

    /** Records a split (total elapsed at this moment). Only while running. */
    fun lap() {
        val s = _state.value
        if (!s.running || s.laps.size >= MAX_LAPS) return
        apply(s.copy(laps = s.laps + s.elapsedAt(SystemClock.elapsedRealtime())))
    }

    // ---- package-internal ----

    internal fun init(context: Context) {
        if (initialized) return
        app = context.applicationContext
        store = JsonFile(app, FILE)
        initialized = true
        restore()
    }

    internal fun refreshNotification() {
        if (initialized) Notifications.updateStopwatch(app, _state.value)
    }

    private fun apply(next: StopwatchSnapshot) {
        _state.value = next
        SceneBus.stopwatch = next
        save(next)
        Notifications.updateStopwatch(app, next)
    }

    private fun save(s: StopwatchSnapshot) {
        val nowE = SystemClock.elapsedRealtime()
        val laps = JSONArray()
        for (l in s.laps) laps.put(l)
        store.write(
            JSONObject()
                .put("running", s.running)
                .put("startElapsed", s.startElapsed)
                .put("startWall", if (s.running) System.currentTimeMillis() - (nowE - s.startElapsed) else 0L)
                .put("accumulated", s.accumulatedMs)
                .put("laps", laps)
                .put("boot", Boot.count(app))
                .put("savedElapsed", nowE),
        )
    }

    private fun restore() {
        val o = store.read()
        if (o == null) {
            SceneBus.stopwatch = _state.value
            return
        }
        val running = o.optBoolean("running", false)
        val accumulated = o.optLong("accumulated", 0L).coerceAtLeast(0L)
        val arr = o.optJSONArray("laps") ?: JSONArray()
        val laps = (0 until arr.length()).map { arr.optLong(it, 0L) }
        var startElapsed = o.optLong("startElapsed", 0L)
        if (running && !Boot.isSameBoot(app, o.optInt("boot", -1), o.optLong("savedElapsed", Long.MAX_VALUE))) {
            // Rebooted while running: carry on from the wall clock (best effort; elapsedRealtime restarted at 0).
            val since = (System.currentTimeMillis() - o.optLong("startWall", System.currentTimeMillis())).coerceAtLeast(0L)
            startElapsed = SystemClock.elapsedRealtime() - since
        }
        val s = StopwatchSnapshot(running, if (running) startElapsed else 0L, accumulated, laps)
        _state.value = s
        SceneBus.stopwatch = s
        Notifications.updateStopwatch(app, s)
    }
}
