package com.focustrace.lifecycle

import com.focustrace.focus.TimerInstant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class StudyAppTrackerTest {
    private fun at(t: Long) = TimerInstant(100000 + t, t, 1)

    @Test fun switchesBetweenTicksPreserveTimesAndIgnoreRepeatedResume() = runBlocking {
        val events = listOf(AppSwitch(99900, "book"), AppSwitch(100100, "notes"),
            AppSwitch(100250, "game"), AppSwitch(100300, "game"), AppSwitch(100900, "book"))
        val tracker = StudyAppTracker("self") { from, until -> events.filter { it.time in from until until } }
        assertTrue(tracker.start(at(0), setOf("book", "notes")))
        val changes = mutableListOf<Pair<Boolean, Long>>()
        for (t in listOf(1000L, 2000L)) tracker.advance(at(t)) { allowed, stamp ->
            changes += allowed to stamp.elapsed
        }
        assertEquals(listOf(false to 250L, true to 900L), changes)
    }

    @Test fun noSelectionSkipsLookupAndRevocationEndsExemption() = runBlocking {
        var access = true
        var calls = 0
        val tracker = StudyAppTracker("self") { _, _ ->
            calls++
            if (access) listOf(AppSwitch(100000, "book")) else null
        }
        assertFalse(tracker.start(at(0), emptySet()))
        assertEquals(0, calls)
        assertTrue(tracker.start(at(0), setOf("book")))
        access = false
        val changes = mutableListOf<Boolean>()
        tracker.advance(at(1000)) { allowed, _ -> changes += allowed }
        tracker.advance(at(2000)) { allowed, _ -> changes += allowed }
        tracker.reset()
        tracker.advance(at(3000)) { _, _ -> fail() }
        assertEquals(listOf(false), changes)
        assertFalse(tracker.start(at(4000), setOf("book")))
    }
}
