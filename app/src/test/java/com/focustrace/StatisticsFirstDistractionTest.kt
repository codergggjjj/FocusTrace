package com.focustrace

import com.focustrace.data.local.entity.DistractionEventEntity
import com.focustrace.data.local.entity.FocusSessionEntity
import com.focustrace.data.local.entity.StatisticsRecord
import com.focustrace.statistics.StatisticsPeriod
import com.focustrace.statistics.StatisticsSummary
import com.focustrace.statistics.statisticsRange
import com.focustrace.statistics.summarizeStatistics
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class StatisticsFirstDistractionTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val day = LocalDate.of(2024, 6, 10)
    private val start = day.atTime(23, 0).atZone(zone).toInstant().toEpochMilli()
    private fun row(vararg offsets: Long): StatisticsRecord {
        val session = FocusSessionEntity(id = 1, type = 1, startTime = start,
            endTime = start + 7200_000, plannedSeconds = 0, focusSeconds = 6000, status = 4)
        return StatisticsRecord(session, offsets.mapIndexed { index, seconds ->
            val background = start + seconds * 1000
            DistractionEventEntity(id = index.toLong() + 1, sessionId = 1, backgroundTime = background,
                foregroundTime = background + 60_000, durationSeconds = 60)
        }.reversed()) // DAO event order is not guaranteed; persistent IDs determine first.
    }
    private fun summarize(row: StatisticsRecord, date: LocalDate, period: StatisticsPeriod): StatisticsSummary =
        summarizeStatistics(listOf(row), statisticsRange(date, period, zone))

    @Test fun firstDepartureAfterMidnightUsesOriginalStart() {
        val row = row(4500, 5400)
        val before = summarize(row, day, StatisticsPeriod.DAY)
        val after = summarize(row, day.plusDays(1), StatisticsPeriod.DAY)
        val week = summarize(row, day, StatisticsPeriod.WEEK)
        assertNull(before.totals.averageFirstDistractionSeconds)
        assertEquals(4500L, after.totals.averageFirstDistractionSeconds)
        assertEquals(4500L, week.totals.averageFirstDistractionSeconds)
        assertEquals(4500L, week.days[1].totals.averageFirstDistractionSeconds)
        assertEquals(0, before.totals.distractions)
        assertEquals(2, after.totals.distractions)
        assertEquals(120L, after.totals.distractionSeconds)
        assertEquals(6000L, before.totals.focusSeconds + after.totals.focusSeconds)
    }

    @Test fun laterDepartureOnNextDayIsNeverCountedAsAnotherFirst() {
        val row = row(1200, 4500)
        val before = summarize(row, day, StatisticsPeriod.DAY)
        val after = summarize(row, day.plusDays(1), StatisticsPeriod.DAY)
        val week = summarize(row, day, StatisticsPeriod.WEEK)
        assertEquals(1200L, before.totals.averageFirstDistractionSeconds)
        assertNull(after.totals.averageFirstDistractionSeconds)
        assertEquals(1200L, week.totals.averageFirstDistractionSeconds)
        assertNull(week.days[1].totals.averageFirstDistractionSeconds)
        assertEquals(1, before.totals.distractions)
        assertEquals(1, after.totals.distractions)
        assertEquals(120L, week.totals.distractionSeconds)
        assertEquals(6000L, before.totals.focusSeconds + after.totals.focusSeconds)
    }
}
