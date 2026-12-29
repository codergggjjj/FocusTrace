package com.focustrace

import com.focustrace.data.local.entity.FocusSessionEntity
import com.focustrace.focus.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class FocusRateTest {
    private val session = FocusSessionEntity(id = 7, type = 1, startTime = 1000, plannedSeconds = 0,
        status = 1, anchorWall = 1000, anchorElapsed = 0, bootCount = 1)
    private val now = TimerInstant(541000, 540000, 1)

    @Test fun firstAndLaterBoundariesUseEffectiveAndDistractedTime() {
        assertNull(focusRateSample(session, now, 539999))
        assertEquals(100, focusRateSample(session, now, 540000)?.percent)
        val distracted = session.copy(distractionSeconds = 180)
        assertEquals(FocusRateSample("7:1000", 1, 67), focusRateSample(distracted, now, 360000))
        assertEquals(2L, focusRateSample(distracted, now, 900000)?.interval)
        assertNull(focusRateSample(distracted.copy(status = 2), now, 360000))
        assertNull(focusRateSample(distracted.copy(status = 3), now, 360000))
        assertNull(focusRateSample(distracted.copy(status = 4), now, 360000))
    }

    @Test fun pendingDepartureUsesMonotonicClockAndCapturedThreshold() {
        val away = session.copy(backgroundWall = 361000, backgroundElapsed = 360000, backgroundBoot = 1)
        assertEquals(67, focusRateSample(away, now.copy(wall = 10), 360000)?.percent)
        assertEquals(100, focusRateSample(away.copy(backgroundThresholdMillis = 900000), now, 360000)?.percent)
        val rebooted = now.copy(boot = 2)
        assertEquals(67, focusRateSample(away, rebooted, 360000)?.percent)
        // Settling the same qualified departure preserves the measurement and interval.
        assertEquals(focusRateSample(away, now, 360000),
            focusRateSample(session.copy(distractionSeconds = 180), now, 360000))
    }

    @Test fun reminderIsStrictlyBelowThresholdAndOffAtZero() {
        val sample = FocusRateSample("7:1000", 1, 80)
        assertFalse(FocusRateClaim(sample, true, 80, true).shouldRemind)
        assertTrue(FocusRateClaim(sample, true, 81, false).shouldRemind)
        assertFalse(FocusRateClaim(sample, true, 0, true).shouldRemind)
        assertFalse(FocusRateClaim(sample, false, 90, true).shouldRemind)
    }

    @Test fun monitorClaimsOnlyNewIntervalsAndRestoresLastSampleWithoutDuplicateReminder() = runBlocking {
        val clock = object : TimerClock {
            var time = 0L
            override fun wall() = 1000 + time
            override fun elapsed() = time
            override fun boot() = 1
        }
        var checkpoint: FocusRateSample? = null
        var claims = 0
        var reminders = 0
        fun monitor() = FocusRateMonitor(clock, { _, at -> (at.elapsed - 180000).coerceAtLeast(0) },
            { reading ->
                claims++
                val previous = checkpoint
                val fresh = previous == null || previous.sessionKey != reading.sessionKey || previous.interval < reading.interval
                if (fresh) checkpoint = reading
                FocusRateClaim(checkNotNull(checkpoint), fresh, 90, false)
            }, { reminders++ })
        val current = session.copy(distractionSeconds = 180)
        var m = monitor()
        clock.time = 539999
        m.check(current)
        assertEquals(0, claims)
        clock.time = 540000
        m.check(current)
        m.check(current)
        assertEquals(1, claims)
        assertEquals(1, reminders)
        assertEquals(67, m.sample.value?.percent)
        m = monitor()
        m.check(current)
        assertEquals(2, claims)
        assertEquals(1, reminders)
        assertEquals(67, m.sample.value?.percent)
        clock.time = 1080000
        m.check(current.copy(status = 2))
        assertEquals(2, claims)
        m.check(current)
        assertEquals(2L, m.sample.value?.interval)
        assertEquals(2, reminders)
        clock.time = 1620000
        m.check(current.copy(id = 8))
        assertEquals("8:1000", m.sample.value?.sessionKey)
    }

    @Test fun eachSettledDistractionRefreshesEvenBeforeNineMinutesWithoutClaimingCheckpoint() = runBlocking {
        val clock = object : TimerClock {
            var time = 0L
            override fun wall() = 1000 + time
            override fun elapsed() = time
            override fun boot() = 1
        }
        var claims = 0
        var reminders = 0
        val monitor = FocusRateMonitor(clock, { row, _ -> row.elapsedMillis },
            { sample -> claims++; FocusRateClaim(sample, true, 90, false) }, { reminders++ })
        val first = session.copy(elapsedMillis = 60000, distractionSeconds = 30, distractionCount = 1)
        monitor.onSessionChanged(first.copy(backgroundWall = 61000))
        assertNull(monitor.sample.value)
        monitor.onSessionChanged(first)
        assertEquals(FocusRateSample("7:1000", 0, 67), monitor.sample.value)
        monitor.check(first.copy(elapsedMillis = 90000))
        assertEquals(67, monitor.sample.value?.percent) // Normal time ticks do not refresh.
        val second = first.copy(elapsedMillis = 180000, distractionSeconds = 120, distractionCount = 2)
        monitor.onSessionChanged(second)
        assertEquals(60, monitor.sample.value?.percent)
        assertEquals(0, claims)
        assertEquals(0, reminders)
        val atNine = second.copy(elapsedMillis = 420000)
        monitor.check(atNine)
        assertEquals(78, monitor.sample.value?.percent)
        assertEquals(1L, monitor.sample.value?.interval)
        assertEquals(1, claims)
        assertEquals(1, reminders)
        // A return in the same periodic interval changes the display but never repeats its alert.
        val third = atNine.copy(distractionSeconds = 180, distractionCount = 3)
        monitor.onSessionChanged(third)
        assertEquals(70, monitor.sample.value?.percent)
        monitor.check(third)
        assertEquals(1, claims)
        assertEquals(1, reminders)
        assertEquals(70, monitor.sample.value?.percent)
    }

    @Test fun restartDoesNotReplaceNewerSettledReadingWithPreviouslyClaimedCheckpoint() = runBlocking {
        val clock = object : TimerClock {
            override fun wall() = 701000L
            override fun elapsed() = 700000L
            override fun boot() = 1
        }
        val old = FocusRateSample("7:1000", 1, 90)
        var reminders = 0
        val monitor = FocusRateMonitor(clock, { row, _ -> row.elapsedMillis },
            { FocusRateClaim(old, false, 95, true) }, { reminders++ })
        val settled = session.copy(elapsedMillis = 420000, distractionSeconds = 180, distractionCount = 1)
        monitor.onSessionChanged(settled)
        assertEquals(70, monitor.sample.value?.percent)
        monitor.check(settled)
        assertEquals(70, monitor.sample.value?.percent)
        assertEquals(0, reminders)
    }
}
