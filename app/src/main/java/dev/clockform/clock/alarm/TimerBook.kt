package dev.clockform.clock.alarm

import dev.clockform.clock.core.TimerSnapshot
import dev.clockform.clock.core.TimerSnapshot.State

/**
 * Pure state of every timer (no Android): an immutable value whose transitions return a new book. Unit-tested in
 * TimerBookTest; [TimerController] persists, schedules and notifies around it.
 *
 * Invariants kept by every transition (via [settled]): at most [MAX_TIMERS] timers; never empty (an IDLE slot
 * with the last used duration is created when the last timer goes); [focusedId] names an existing timer.
 * Times are elapsedRealtime millis (`now` parameters).
 */
data class TimerBook(
    /** Creation order. */
    val timers: List<TimerSnapshot> = emptyList(),
    val focusedId: Int = 0,
    val nextId: Int = 1,
    /** Duration of the most recently set or removed timer: the preset of a fresh IDLE slot. */
    val lastDurationMs: Long = 0L,
) {
    companion object {
        const val MAX_TIMERS = 8
        /** Ids stay below this so per-timer request codes and notification ids never collide. */
        const val MAX_ID = 999
        const val MAX_LABEL = 40
        const val MAX_ROUNDS = 99
        /** A timer this close to its end counts as finished (timers ending together ring together). */
        const val DUE_TOLERANCE_MS = 1_000L
    }

    operator fun get(id: Int): TimerSnapshot? = timers.firstOrNull { it.id == id }

    val focused: TimerSnapshot? get() = get(focusedId)

    val isFull: Boolean get() = timers.size >= MAX_TIMERS

    /** Adds a running interval timer: [rounds] times [workMs], with [restMs] between them. */
    fun createInterval(workMs: Long, restMs: Long, rounds: Int, label: String, now: Long): Pair<TimerBook, Int> {
        if (isFull || workMs <= 0L || rounds <= 0) return this to 0
        val (book, id) = create(workMs, label, true, now)
        return book.update(id) { it.copy(workMs = workMs, restMs = restMs.coerceAtLeast(0L), rounds = rounds.coerceAtMost(MAX_ROUNDS)) } to id
    }

    /** Adds a timer and focuses it. Returns the new book and its id (0 when [MAX_TIMERS] already exist). */
    fun create(durationMs: Long, label: String, start: Boolean, now: Long): Pair<TimerBook, Int> {
        if (isFull) return this to 0
        val id = freeId()
        val d = durationMs.coerceAtLeast(0L)
        val t = if (start && d > 0L) {
            TimerSnapshot(id, cleanLabel(label), State.RUNNING, d, now + d, 0L)
        } else {
            TimerSnapshot(id, cleanLabel(label), State.IDLE, d, 0L, 0L)
        }
        val book = copy(
            timers = timers + t,
            focusedId = id,
            nextId = if (id >= MAX_ID) 1 else id + 1,
            lastDurationMs = if (d > 0L) d else lastDurationMs,
        )
        return book to id
    }

    /** Compat start: the focused IDLE timer starts with [durationMs]; otherwise a new running timer is created. */
    fun start(durationMs: Long, now: Long): Pair<TimerBook, Int> {
        if (durationMs <= 0L) return this to 0
        val f = focused
        if (f != null && f.state == State.IDLE) {
            // An interval timer that was reset starts over from its first round.
            val book = update(f.id) { if (it.isInterval && durationMs == it.workMs) it.copy(state = State.RUNNING, durationMs = durationMs, endElapsed = now + durationMs, remainingMs = 0L, step = 0) else TimerSnapshot(it.id, it.label, State.RUNNING, durationMs, now + durationMs, 0L) }
                .copy(lastDurationMs = durationMs)
            return book to f.id
        }
        return create(durationMs, "", true, now)
    }

    fun focus(id: Int): TimerBook = if (get(id) == null) this else copy(focusedId = id)

    fun rename(id: Int, label: String): TimerBook = update(id) { it.copy(label = cleanLabel(label)) }

    fun pause(id: Int, now: Long): TimerBook = update(id) {
        if (it.state != State.RUNNING) it
        else it.copy(state = State.PAUSED, endElapsed = 0L, remainingMs = it.remainingAt(now))
    }

    fun resume(id: Int, now: Long): TimerBook = update(id) {
        when {
            it.state != State.PAUSED -> it
            it.remainingMs <= 0L -> idle(it)
            else -> it.copy(state = State.RUNNING, endElapsed = now + it.remainingMs, remainingMs = 0L)
        }
    }

    /** Back to IDLE with its duration kept as the preset (also silences a ringing timer's state). */
    fun reset(id: Int): TimerBook = update(id) { idle(it) }

    /**
     * Adds (negative: removes) time. RUNNING/PAUSED: extends remaining time and duration. IDLE: changes the preset.
     * RINGING: restarts it for [ms] ("+1 min").
     */
    fun addMs(id: Int, ms: Long, now: Long): TimerBook = update(id) {
        when (it.state) {
            State.RUNNING -> {
                val left = (it.endElapsed - now + ms).coerceAtLeast(0L)
                it.copy(endElapsed = now + left, durationMs = (it.durationMs + ms).coerceAtLeast(left))
            }
            State.PAUSED -> {
                val left = (it.remainingMs + ms).coerceAtLeast(0L)
                it.copy(remainingMs = left, durationMs = (it.durationMs + ms).coerceAtLeast(left))
            }
            State.IDLE -> it.copy(durationMs = (it.durationMs + ms).coerceAtLeast(0L))
            State.RINGING -> if (ms <= 0L) it else it.copy(state = State.RUNNING, durationMs = ms, endElapsed = now + ms, remainingMs = 0L)
        }
    }

    fun remove(id: Int): TimerBook {
        val gone = get(id) ?: return this
        val rest = timers.filterNot { it.id == id }
        val last = if (gone.durationMs > 0L) gone.durationMs else lastDurationMs
        return copy(timers = rest, focusedId = if (focusedId == id) 0 else focusedId, lastDurationMs = last).settled()
    }

    /** Takes [remove] back: the timer as it was (one that ran went on running), in front again. */
    fun restore(t: TimerSnapshot): TimerBook {
        if (t.state != State.RUNNING && t.state != State.PAUSED) return this
        val rest = timers.filter { it.state != State.IDLE }
        return if (rest.any { it.id == t.id } || rest.size >= MAX_TIMERS) this else copy(timers = (rest + t).sortedBy { it.id }, focusedId = t.id)
    }

    /**
     * Interval timers at the end of a step that is not their last go on with the next one (several, if the phone slept
     * through them). Returns the ids that moved. Call before [fire].
     */
    fun advance(now: Long): Pair<TimerBook, List<Int>> {
        val moved = ArrayList<Int>()
        val list = timers.map { t0 ->
            var t = t0
            while (t.state == State.RUNNING && t.isInterval && t.step < t.steps - 1 && t.endElapsed - now <= DUE_TOLERANCE_MS) {
                val step = t.step + 1
                val length = if (t.restMs > 0L && step % 2 == 1) t.restMs else t.workMs
                t = t.copy(step = step, durationMs = length, endElapsed = t.endElapsed + length)
            }
            if (t !== t0) moved += t.id
            t
        }
        return (if (moved.isEmpty()) this else copy(timers = list)) to moved
    }

    /** Every RUNNING timer at (or within [DUE_TOLERANCE_MS] of) its end becomes RINGING. Returns them, focused first. */
    fun fire(now: Long): Pair<TimerBook, List<Int>> {
        val due = timers.filter { it.state == State.RUNNING && it.endElapsed - now <= DUE_TOLERANCE_MS }.map { it.id }
        if (due.isEmpty()) return this to due
        val book = copy(
            timers = timers.map { if (it.id in due) it.copy(state = State.RINGING) else it },
            // The finishing timer takes the stage unless the focused one is finishing too.
            focusedId = if (focusedId in due) focusedId else due.first(),
        )
        return book to due
    }

    /** Dismissed after ringing: removed, unless it is the only timer (then reset, keeping its duration). */
    fun dismissRung(ids: Collection<Int>): TimerBook {
        var book = this
        for (id in ids) {
            if (book[id]?.state != State.RINGING) continue
            book = if (book.timers.size > 1) book.remove(id) else book.reset(id)
        }
        return book.settled()
    }

    /** Ringing timers restart for [ms] (the ring screen's "+1 min"). */
    fun restartRung(ids: Collection<Int>, ms: Long, now: Long): TimerBook {
        var book = this
        for (id in ids) if (book[id]?.state == State.RINGING) book = book.addMs(id, ms, now)
        return book
    }

    /** Ringing timers go back to IDLE (auto-silenced, interrupted). */
    fun silenceRung(ids: Collection<Int>): TimerBook {
        var book = this
        for (id in ids) if (book[id]?.state == State.RINGING) book = book.reset(id)
        return book
    }

    /** Restores the invariants: not empty, at most [MAX_TIMERS], a valid focus. */
    fun settled(): TimerBook {
        var book = if (timers.size > MAX_TIMERS) copy(timers = timers.take(MAX_TIMERS)) else this
        if (book.timers.isEmpty()) {
            book = book.create(lastDurationMs, "", false, 0L).first
        }
        if (book[book.focusedId] == null) book = book.copy(focusedId = book.preferredFocus())
        return book
    }

    /** Ringing first, then the running one ending soonest, then paused, else the newest. */
    private fun preferredFocus(): Int =
        timers.firstOrNull { it.state == State.RINGING }?.id
            ?: timers.filter { it.state == State.RUNNING }.minByOrNull { it.endElapsed }?.id
            ?: timers.lastOrNull { it.state == State.PAUSED }?.id
            ?: timers.lastOrNull()?.id
            ?: 0

    private fun update(id: Int, change: (TimerSnapshot) -> TimerSnapshot): TimerBook {
        if (get(id) == null) return this
        return copy(timers = timers.map { if (it.id == id) change(it) else it })
    }

    private fun idle(t: TimerSnapshot) = TimerSnapshot(t.id, t.label, State.IDLE, if (t.isInterval) t.workMs else t.durationMs, 0L, 0L, t.workMs, t.restMs, t.rounds, 0)

    private fun freeId(): Int {
        var id = nextId.coerceIn(1, MAX_ID)
        repeat(MAX_ID) {
            if (get(id) == null) return id
            id = if (id >= MAX_ID) 1 else id + 1
        }
        return id
    }

    private fun cleanLabel(label: String) = label.trim().take(MAX_LABEL)
}
