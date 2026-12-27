package com.focustrace

import com.focustrace.focus.TimerInstant
import com.focustrace.ui.focus.focusTimerText
import com.focustrace.ui.focus.pauseDisplayMillis
import org.junit.Assert.*
import org.junit.Test

class FocusClockDisplayTest {
    @Test fun hoursAndLongDurationsNeverWrap() {
        assertEquals("00:00", focusTimerText(-1))
        assertEquals("59:59", focusTimerText(3599))
        assertEquals("01:00:00", focusTimerText(3600))
        assertEquals("01:00:01", focusTimerText(3601))
        assertEquals("24:00:00", focusTimerText(86400))
        assertEquals("100:00:00", focusTimerText(360000))
    }

    @Test fun pauseUsesMonotonicClockOnSameBootAndSafeWallFallbackAfterReboot() {
        val anchor = TimerInstant(wall = 100000, elapsed = 50000, boot = 3)
        assertEquals(2000L, pauseDisplayMillis(anchor, TimerInstant(4000000, 52000, 3)))
        assertEquals(2000L, pauseDisplayMillis(anchor, TimerInstant(1000, 52000, 3)))
        assertEquals(5000L, pauseDisplayMillis(anchor, TimerInstant(105000, 1000, 4)))
        assertEquals(0L, pauseDisplayMillis(anchor, TimerInstant(90000, 1000, 4)))
    }
}
