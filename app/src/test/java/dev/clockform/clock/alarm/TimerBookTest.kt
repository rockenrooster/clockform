package dev.clockform.clock.alarm

import dev.clockform.clock.core.TimerSnapshot.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimerBookTest {
    private val now = 1_000_000L
    private val min = 60_000L

    private fun empty() = TimerBook().settled()

    @Test fun anEmptyBookSettlesToOneIdleFocusedSlot() {
        val b = empty()
        assertEquals(1, b.timers.size)
        assertEquals(State.IDLE, b.timers[0].state)
        assertEquals(b.timers[0].id, b.focusedId)
    }

    @Test fun createRunsFocusesAndGivesDistinctIds() {
        val (b1, a) = empty().create(5 * min, "Tea", start = true, now = now)
        val (b2, c) = b1.create(10 * min, "", start = true, now = now)
        assertNotEquals(a, c)
        assertEquals(c, b2.focusedId)
        assertEquals(State.RUNNING, b2[a]!!.state)
        assertEquals(now + 5 * min, b2[a]!!.endElapsed)
        assertEquals("Tea", b2[a]!!.label)
    }

    @Test fun createStopsAtEight() {
        var b = TimerBook()
        repeat(TimerBook.MAX_TIMERS) { b = b.create(min, "", true, now).first }
        val (full, id) = b.create(min, "", true, now)
        assertEquals(0, id)
        assertEquals(TimerBook.MAX_TIMERS, full.timers.size)
    }

    @Test fun compatStartUsesTheFocusedIdleSlotThenCreates() {
        val b0 = empty()
        val slot = b0.focusedId
        val (b1, first) = b0.start(3 * min, now)
        assertEquals(slot, first)
        assertEquals(1, b1.timers.size)
        assertEquals(State.RUNNING, b1[first]!!.state)
        val (b2, second) = b1.start(4 * min, now)
        assertNotEquals(first, second)
        assertEquals(2, b2.timers.size)
    }

    @Test fun pauseResumeAndAddActOnTheirOwnTimerOnly() {
        var (b, a) = empty().create(5 * min, "", true, now)
        val (b2, c) = b.create(10 * min, "", true, now)
        b = b2.pause(a, now + min)
        assertEquals(State.PAUSED, b[a]!!.state)
        assertEquals(4 * min, b[a]!!.remainingMs)
        assertEquals(State.RUNNING, b[c]!!.state)
        b = b.addMs(c, min, now + min)
        assertEquals(now + 11 * min, b[c]!!.endElapsed)
        assertEquals(11 * min, b[c]!!.durationMs)
        b = b.resume(a, now + 2 * min)
        assertEquals(now + 6 * min, b[a]!!.endElapsed)
    }

    @Test fun timersEndingTogetherFireTogetherAndOnlyOnce() {
        var (b, a) = empty().create(5 * min, "", true, now)
        val (b2, c) = b.create(5 * min, "", true, now + 500) // ends half a second later
        val (b3, d) = b2.create(9 * min, "", true, now)
        val (fired, due) = b3.fire(now + 5 * min)
        assertEquals(setOf(a, c), due.toSet())
        assertEquals(State.RINGING, fired[a]!!.state)
        assertEquals(State.RUNNING, fired[d]!!.state)
        assertTrue(fired.focusedId in due)
        // A duplicate delivery finds nothing more to ring.
        assertTrue(fired.fire(now + 5 * min + 100).second.isEmpty())
    }

    @Test fun dismissRemovesARungTimerUnlessItIsTheLast() {
        var (b, a) = TimerBook().create(min, "", true, now)
        val (b2, c) = b.create(2 * min, "", true, now)
        b = b2.fire(now + min).first
        b = b.dismissRung(listOf(a))
        assertNull(b[a])
        assertEquals(c, b.focusedId)
        b = b.fire(now + 2 * min).first.dismissRung(listOf(c))
        assertEquals(1, b.timers.size)
        assertEquals(State.IDLE, b[c]!!.state)
        assertEquals(2 * min, b[c]!!.durationMs)
    }

    @Test fun plusOneMinuteRestartsARungTimer() {
        val (b, a) = empty().create(min, "", true, now)
        val rung = b.fire(now + min).first
        val again = rung.restartRung(listOf(a), min, now + min + 10)
        assertEquals(State.RUNNING, again[a]!!.state)
        assertEquals(now + 2 * min + 10, again[a]!!.endElapsed)
    }

    @Test fun removingTheLastLeavesAnIdleSlotWithItsDuration() {
        val b0 = TimerBook()
        val (b, a) = b0.create(7 * min, "", true, now)
        val after = b.remove(a)
        assertEquals(1, after.timers.size)
        val slot = after.focused!!
        assertEquals(State.IDLE, slot.state)
        assertEquals(7 * min, slot.durationMs)
        assertNotEquals(0, after.focusedId)
    }

    @Test fun removingTheFocusedTimerFocusesARunningOne() {
        var (b, a) = TimerBook().create(5 * min, "", true, now)
        val (b2, c) = b.create(1 * min, "", false, now)
        b = b2.remove(c)
        assertEquals(a, b.focusedId)
    }

    @Test fun aRemovedTimerComesBackAsItWas() {
        val (b0, a) = empty().create(60_000L, "Tea", true, now)
        val (b1, b) = b0.create(90_000L, "Eggs", true, now)
        val tea = b1[a]!!
        val back = b1.remove(a).restore(tea)
        assertEquals(listOf(a, b), back.timers.map { it.id })
        assertEquals(tea, back[a])
        assertEquals(a, back.focusedId)
        // Also the only one: the idle slot that took its place makes room again.
        val alone = b0.remove(a).restore(tea)
        assertEquals(listOf(tea), alone.timers)
        assertEquals(back, back.restore(tea)) // twice changes nothing
    }

    @Test fun silenceResetsRungTimersToIdle() {
        val (b, a) = empty().create(min, "", true, now)
        val s = b.fire(now + min).first.silenceRung(listOf(a))
        assertEquals(State.IDLE, s[a]!!.state)
    }

    @Test fun labelsAreTrimmedAndCapped() {
        val (b, a) = empty().create(min, "  " + "x".repeat(100) + " ", true, now)
        assertEquals(TimerBook.MAX_LABEL, b[a]!!.label.length)
        assertEquals("Eggs", b.rename(a, " Eggs ")[a]!!.label)
    }

    @Test fun intervalsAlternateWorkAndRestAndRingOnlyAtTheEnd() {
        val (b0, id) = empty().createInterval(40_000L, 20_000L, 3, "Rope", now)
        val t = b0[id]!!
        assertTrue(t.isInterval)
        assertEquals(5, t.steps) // work, rest, work, rest, work
        assertEquals(40_000L, t.durationMs)
        var b = b0
        val lengths = ArrayList<Long>()
        var at = now
        while (true) {
            at = b[id]!!.endElapsed
            val (next, moved) = b.advance(at)
            if (moved.isEmpty()) break
            b = next
            lengths += b[id]!!.durationMs
        }
        assertEquals(listOf(20_000L, 40_000L, 20_000L, 40_000L), lengths)
        assertEquals(now + 160_000L, at)
        val (rung, due) = b.fire(at)
        assertEquals(listOf(id), due)
        assertEquals(State.RINGING, rung[id]!!.state)
    }

    @Test fun anIntervalTimerCatchesUpWhenThePhoneSleptThroughSteps() {
        val (b0, id) = empty().createInterval(60_000L, 0L, 5, "", now)
        assertEquals(5, b0[id]!!.steps) // no rest: rounds follow each other
        val (b, moved) = b0.advance(now + 150_000L)
        assertEquals(listOf(id), moved)
        assertEquals(3, b[id]!!.round)
        assertEquals(now + 180_000L, b[id]!!.endElapsed)
    }

    @Test fun aResetIntervalTimerStartsFromTheFirstRound() {
        val (b0, id) = empty().createInterval(30_000L, 10_000L, 4, "", now)
        val moved = b0.advance(now + 31_000L).first
        assertTrue(moved[id]!!.isRest)
        val idle = moved.reset(id)
        assertEquals(State.IDLE, idle[id]!!.state)
        assertEquals(30_000L, idle[id]!!.durationMs)
        val (again, same) = idle.start(30_000L, now + 99_000L)
        assertEquals(id, same)
        assertEquals(1, again[id]!!.round)
        assertTrue(again[id]!!.isInterval)
    }
}
