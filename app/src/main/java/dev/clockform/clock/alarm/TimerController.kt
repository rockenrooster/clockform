package dev.clockform.clock.alarm

import android.content.Context
import android.os.SystemClock
import android.util.Log
import dev.clockform.clock.core.TimeBus
import dev.clockform.clock.core.TimerSnapshot
import dev.clockform.clock.core.TimerSnapshot.State
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * Several countdown timers at once (up to [TimerBook.MAX_TIMERS]). Each is elapsedRealtime-based (immune to sleep
 * and wall-clock changes) and has its own exact setAlarmClock entry at wall time `now + remaining`, re-derived from
 * elapsedRealtime on every change and on TIME_SET, plus its own ongoing notification. Wall-clock ends are
 * persisted too, so a reboot (which resets elapsedRealtime) is survived: an end that passed while the device was
 * off rings once on boot. Timers ending together ring together.
 *
 * The state logic lives in the pure [TimerBook]; this object persists it (device-protected, atomic), keeps the
 * alarms and notifications consistent with it, and mirrors it into [TimeBus.timers] / [TimeBus.timer].
 * Main thread only.
 */
object TimerController {
    private const val FILE = "timer.json"

    private val _timers = MutableStateFlow<List<TimerSnapshot>>(emptyList())
    /** Every timer, in creation order. */
    val timers: StateFlow<List<TimerSnapshot>> = _timers.asStateFlow()

    private val _focusedId = MutableStateFlow(0)
    /** The timer the hero shows, 0 = none. */
    val focusedId: StateFlow<Int> = _focusedId.asStateFlow()

    private val _state = MutableStateFlow(TimerSnapshot())
    /** The focused timer (compat with the single-timer API). */
    val state: StateFlow<TimerSnapshot> = _state.asStateFlow()

    private lateinit var app: Context
    private lateinit var store: JsonFile
    @Volatile private var initialized = false

    private var book = TimerBook()
    /** id -> wall-clock end of each RUNNING timer (AlarmManager, notifications, reboots). */
    private val endWalls = HashMap<Int, Long>()

    // ---- public API ----

    /** Adds a timer (running if [start] and [durationMs] > 0) and focuses it. Returns its id, 0 if 8 exist already. */
    fun create(durationMs: Long, label: String = "", start: Boolean = true): Int {
        if (!initialized) return 0
        val (next, id) = book.create(durationMs, label, start, now())
        if (id != 0) commit(next)
        return id
    }

    /** Adds a running interval timer: [rounds] times [workMs] with [restMs] between. Returns its id, 0 if 8 exist. */
    fun createInterval(workMs: Long, restMs: Long, rounds: Int, label: String = ""): Int {
        if (!initialized) return 0
        val (next, id) = book.createInterval(workMs, restMs, rounds, label, now())
        if (id != 0) commit(next)
        return id
    }

    /** Told (main thread) when an interval timer starts its next step; true = seen to, no notification needed. */
    var onStep: ((TimerSnapshot) -> Boolean)? = null

    /** Compat: starts the focused IDLE timer with [durationMs]; otherwise creates a new running timer. */
    fun start(durationMs: Long) {
        if (!initialized) return
        val (next, id) = book.start(durationMs, now())
        if (id != 0) commit(next)
    }

    fun focus(id: Int) {
        if (initialized) commit(book.focus(id))
    }

    fun pause(id: Int = focusedId.value) {
        if (initialized) commit(book.pause(id, now()))
    }

    fun resume(id: Int = focusedId.value) {
        if (initialized) commit(book.resume(id, now()))
    }

    /** Back to IDLE, keeping its duration as the preset. Also silences it if it is ringing. */
    fun reset(id: Int = focusedId.value) {
        if (!initialized) return
        val wasRinging = book[id]?.state == State.RINGING
        commit(book.reset(id))
        if (wasRinging) RingService.endTimerQuietly(id)
    }

    /**
     * Adds (negative: removes) time. RUNNING/PAUSED: extends remaining time and duration. IDLE: changes the preset.
     * RINGING: silences it and restarts it for [ms] ("+1 min").
     */
    fun addMs(ms: Long, id: Int = focusedId.value) {
        if (!initialized) return
        val wasRinging = book[id]?.state == State.RINGING
        commit(book.addMs(id, ms, now()))
        if (wasRinging && book[id]?.state != State.RINGING) RingService.endTimerQuietly(id)
    }

    /** Deletes a timer (silencing it if ringing). Removing the last one leaves a fresh IDLE timer with its duration. */
    fun remove(id: Int) {
        if (!initialized) return
        val wasRinging = book[id]?.state == State.RINGING
        commit(book.remove(id))
        if (wasRinging) RingService.endTimerQuietly(id)
    }

    /** Undo of [remove]. A timer whose end has passed meanwhile rings at once. */
    fun restore(t: TimerSnapshot) {
        if (initialized) commit(book.restore(t))
    }

    fun rename(id: Int, label: String) {
        if (initialized) commit(book.rename(id, label))
    }

    // ---- package-internal ----

    internal fun init(context: Context) {
        if (initialized) return
        app = context.applicationContext
        store = JsonFile(app, FILE)
        initialized = true
        restore()
    }

    internal fun get(id: Int): TimerSnapshot? = book[id]

    /**
     * A timer's AlarmManager entry fired. Every RUNNING timer at its end starts ringing (so timers ending together
     * ring as one); a stale or duplicate delivery finds nothing due and never rings twice (RINGING is persisted
     * before the sound starts). Anything not yet due is simply re-armed.
     */
    internal fun onFired(context: Context) {
        if (!initialized) return
        val (stepped, moved) = book.advance(now())
        if (moved.isNotEmpty()) {
            commit(stepped)
            for (id in moved) book[id]?.let { t -> if (onStep?.invoke(t) != true) Notifications.postInterval(context, t) }
        }
        val (next, due) = book.fire(now())
        if (due.isEmpty()) {
            if (moved.isNotEmpty()) return
            Log.i(TAG, "timer alarm fired with nothing due; re-arming")
            commit(book, force = true)
            return
        }
        commit(next)
        RingService.ringTimers(context, due.toIntArray())
    }

    /** The ring screen / notification dismissed these finished timers: removed, or reset if it is the only one. */
    internal fun dismissRung(ids: List<Int>) {
        if (initialized) commit(book.dismissRung(ids))
    }

    /** "+1 min" on finished timers: they run again for [ms]. */
    internal fun restartRung(ids: List<Int>, ms: Long) {
        if (initialized) commit(book.restartRung(ids, ms, now()))
    }

    /** Finished timers that rang unanswered (or were interrupted) go back to IDLE; reported as missed if asked. */
    internal fun silenceRung(ids: List<Int>, missed: Boolean) {
        if (!initialized) return
        val rung = ids.mapNotNull { book[it] }.filter { it.state == State.RINGING }
        commit(book.silenceRung(ids))
        if (missed) for (t in rung) Notifications.postMissedTimer(app, t)
    }

    /** TIME_SET and friends: every wall-clock end is re-derived from elapsedRealtime and re-armed. */
    internal fun reschedule() {
        if (initialized) commit(book, force = true)
    }

    // ---- internals ----

    private fun now() = SystemClock.elapsedRealtime()

    /**
     * Makes [next] current: publish, persist, then bring each changed timer's alarm and notification in line
     * ([force]: every timer, e.g. after a wall-clock change).
     */
    private fun commit(next: TimerBook, force: Boolean = false) {
        val prev = book
        book = next
        val nowE = SystemClock.elapsedRealtime()
        val nowW = System.currentTimeMillis()
        val prevById = prev.timers.associateBy { it.id }
        val changed = next.timers.filter { force || prevById[it.id] != it || (it.state == State.RUNNING && it.id !in endWalls) }
        for (t in changed) {
            if (t.state == State.RUNNING) endWalls[t.id] = nowW + (t.endElapsed - nowE) else endWalls.remove(t.id)
        }
        val ids = next.timers.mapTo(HashSet()) { it.id }
        endWalls.keys.retainAll(ids)

        publish()
        save(nowE)

        for (t in changed) {
            try {
                if (t.state == State.RUNNING) {
                    // A past end (reboot catch-up) fires immediately, through the alarm path (FGS-start exemption).
                    AlarmScheduler.scheduleTimer(app, t.id, maxOf(endWalls[t.id] ?: nowW, nowW + 250L))
                } else {
                    AlarmScheduler.cancelTimer(app, t.id)
                }
            } catch (e: Exception) {
                Log.e(TAG, "timer ${t.id} scheduling failed", e)
            }
            Notifications.updateTimer(app, t, endWalls[t.id] ?: 0L)
        }
        for (old in prev.timers) {
            if (old.id in ids) continue
            try { AlarmScheduler.cancelTimer(app, old.id) } catch (_: Exception) { }
            Notifications.cancelTimer(app, old.id)
        }
        Notifications.updateTimerSummary(app, next.timers)
    }

    private fun publish() {
        val list = book.timers
        val focused = book.focused ?: TimerSnapshot()
        _timers.value = list
        _focusedId.value = book.focused?.id ?: 0
        _state.value = focused
        TimeBus.timers = list
        TimeBus.timer = focused
    }

    private fun save(nowElapsed: Long) {
        val arr = JSONArray()
        for (t in book.timers) {
            arr.put(
                JSONObject()
                    .put("id", t.id)
                    .put("label", t.label)
                    .put("state", t.state.name)
                    .put("duration", t.durationMs)
                    .put("endElapsed", t.endElapsed)
                    .put("remaining", t.remainingMs)
                    .put("endWall", endWalls[t.id] ?: 0L)
                    .put("work", t.workMs)
                    .put("rest", t.restMs)
                    .put("rounds", t.rounds)
                    .put("step", t.step),
            )
        }
        store.write(
            JSONObject()
                .put("v", 2)
                .put("timers", arr)
                .put("focused", book.focusedId)
                .put("nextId", book.nextId)
                .put("lastDuration", book.lastDurationMs)
                .put("boot", Boot.count(app))
                .put("savedElapsed", nowElapsed),
        )
    }

    private fun restore() {
        // The single-timer build used one alarm and one untagged notification: retire both.
        try { AlarmScheduler.cancelLegacyTimer(app) } catch (_: Exception) { }
        Notifications.cancelLegacyTimer(app)

        val o = store.read()
        val sameBoot = o != null &&
            Boot.isSameBoot(app, o.optInt("boot", -1), o.optLong("savedElapsed", Long.MAX_VALUE))
        val nowE = SystemClock.elapsedRealtime()
        val nowW = System.currentTimeMillis()
        val missed = ArrayList<TimerSnapshot>()

        fun revive(t: JSONObject, fallbackId: Int): TimerSnapshot {
            val id = t.optInt("id", fallbackId).coerceIn(1, TimerBook.MAX_ID)
            val label = t.optString("label", "")
            val state = State.entries.firstOrNull { it.name == t.optString("state") } ?: State.IDLE
            val duration = t.optLong("duration", 0L).coerceAtLeast(0L)
            val remaining = t.optLong("remaining", 0L).coerceAtLeast(0L)
            val plain = when (state) {
                State.IDLE -> TimerSnapshot(id, label, State.IDLE, duration, 0L, 0L)
                State.PAUSED -> TimerSnapshot(id, label, State.PAUSED, duration, 0L, remaining)
                State.RUNNING -> {
                    val end = if (sameBoot) t.optLong("endElapsed", nowE)
                    else nowE + (t.optLong("endWall", nowW) - nowW).coerceAtLeast(0L)
                    // commit() re-arms it; an end already passed fires at once and rings exactly once.
                    TimerSnapshot(id, label, State.RUNNING, duration, end, 0L)
                }
                State.RINGING -> {
                    // A previous process died while this rang: it already rang, so never ring it again.
                    val idle = TimerSnapshot(id, label, State.IDLE, duration, 0L, 0L)
                    missed += idle
                    idle
                }
            }
            return plain.copy(workMs = t.optLong("work", 0L), restMs = t.optLong("rest", 0L), rounds = t.optInt("rounds", 0), step = if (plain.state == State.IDLE) 0 else t.optInt("step", 0))
        }

        val restored: TimerBook = when {
            o == null -> TimerBook()
            o.has("timers") -> {
                val arr = o.optJSONArray("timers") ?: JSONArray()
                val list = ArrayList<TimerSnapshot>()
                for (i in 0 until arr.length()) {
                    val t = arr.optJSONObject(i) ?: continue
                    val snap = revive(t, i + 1)
                    if (list.none { it.id == snap.id }) list += snap
                }
                TimerBook(
                    timers = list,
                    focusedId = o.optInt("focused", 0),
                    nextId = o.optInt("nextId", 1),
                    lastDurationMs = o.optLong("lastDuration", 0L),
                )
            }
            else -> {
                // Migrate the single-timer format: its fields sat at the top level.
                val t = revive(o, 1)
                TimerBook(timers = listOf(t), focusedId = t.id, nextId = 2, lastDurationMs = t.durationMs)
            }
        }
        book = TimerBook() // so commit() treats every timer as changed: alarms and notifications re-armed
        endWalls.clear()
        commit(restored.settled())
        for (t in missed) Notifications.postMissedTimer(app, t)
    }
}
