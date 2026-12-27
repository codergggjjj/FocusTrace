package com.focustrace

import com.focustrace.statistics.focusShareAngles
import com.focustrace.statistics.focusShareLabel
import com.focustrace.statistics.focusShareTenths
import com.focustrace.statistics.groupedFocusShareTenths
import com.focustrace.ui.components.compactFocusDuration
import org.junit.Assert.*
import org.junit.Test

class FocusSharesTest {
    @Test fun thirdsHaveExactDisplayedTotal() {
        val shares = focusShareTenths(listOf(60, 60, 60))
        assertEquals(listOf(334, 333, 333), shares)
        assertEquals(1000, shares.sum())
        assertEquals("33.4%", focusShareLabel(60, shares[0]))
    }
    @Test fun tinyAmountsKeepTrueGeometricProportion() {
        val amounts = listOf(1L, 9999L)
        val angles = focusShareAngles(amounts)
        assertEquals(360f, angles.sum(), .0001f)
        assertEquals(.036f, angles.first(), .0001f)
        assertEquals("<0.1%", focusShareLabel(1L, focusShareTenths(amounts).first()))
    }
    @Test fun emptySingleAndTwentyTasks() {
        assertTrue(focusShareTenths(emptyList()).isEmpty())
        assertEquals(listOf(0, 0), focusShareTenths(listOf(0, 0)))
        assertEquals(listOf(1000), focusShareTenths(listOf(1234)))
        assertEquals(listOf(360f), focusShareAngles(listOf(1234)))
        val twenty = (1L..20L).map { it * 301L }
        assertEquals(1000, focusShareTenths(twenty).sum())
        assertEquals(360f, focusShareAngles(twenty).sum(), .001f)
    }
    @Test fun groupedTinyTasksKeepTheirRealAggregateShareAndDisplayTotal() {
        val amounts = List(5) { 5988L * 60 } + List(10) { 6L * 60 }
        val shares = groupedFocusShareTenths(amounts)
        assertEquals(1000, shares.sum())
        assertEquals(2, shares.drop(5).sum())
        assertEquals("0.2%", focusShareLabel(amounts.drop(5).sum(), shares.drop(5).sum()))
        assertEquals(focusShareTenths(listOf(1, 2, 3)), groupedFocusShareTenths(listOf(1, 2, 3)))
    }
    @Test fun compactLabelsOmitZeroMinutesAndMatchUserFormat() {
        assertEquals("2h", compactFocusDuration(7200))
        assertEquals("1h23", compactFocusDuration(4980))
        assertEquals("1h05", compactFocusDuration(3900))
        assertEquals("55m", compactFocusDuration(3300))
        assertEquals("0m", compactFocusDuration(40))
        assertEquals("40s", compactFocusDuration(40, showSubMinuteSeconds = true))
    }
}
