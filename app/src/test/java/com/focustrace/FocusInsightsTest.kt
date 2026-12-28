package com.focustrace

import com.focustrace.data.local.entity.FocusSessionEntity
import com.focustrace.data.local.entity.StatisticsRecord
import com.focustrace.statistics.*
import org.junit.Assert.*
import org.junit.Test
import java.time.*

class FocusInsightsTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val monday = LocalDate.of(2024, 6, 10)

    private fun row(id: Long, date: LocalDate, hour: Int, minute: Int, seconds: Long,
        title: String? = "Web", taskId: Long? = 1L, group: String? = "web", type: Int = 1,
        source: String = "TIMER"): StatisticsRecord {
        val start = date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()
        return StatisticsRecord(FocusSessionEntity(id = id, taskId = taskId, taskGroupId = group,
            type = type, source = source, startTime = start, endTime = start + seconds * 1000,
            plannedSeconds = if (type == 0) 1500 else 0, focusSeconds = seconds, status = 4,
            taskTitleSnapshot = title?.lowercase()), emptyList(), title)
    }

    @Test fun highlightedInsightsUseRealSelectedTimeAndCanonicalTaskDays() {
        val input = listOf(
            row(1, monday, 9, 0, 1500, type = 0),
            row(2, monday, 10, 0, 2100, taskId = 2),
            row(3, monday.plusDays(1), 9, 0, 3600, taskId = 3, source = "MANUAL"),
            row(4, monday.plusDays(2), 15, 0, 900, "算法", 4, "algo"),
            row(5, monday.plusDays(2), 16, 0, 300, "算法", 4, "algo")
        )
        val s = summarizeStatistics(input, statisticsRange(monday, StatisticsPeriod.WEEK, zone))
        val a = focusInsights(s, monday.plusDays(2))
        assertEquals(8100L, s.totals.focusSeconds)
        assertEquals(3, a.elapsedDays)
        assertEquals(3, a.activeDays)
        assertEquals(100, a.activePercent)
        assertEquals(5700L, a.longSeconds)
        assertEquals(2, a.longSessionCount)
        assertEquals(70, a.longPercent)
        assertEquals(3600L, a.longestSeconds)
        assertEquals(8100L, a.modes.sumOf { it.seconds })
        assertEquals(4, a.modes.sumOf { it.sessions })
        assertEquals(3600L, a.modes.single { it.mode == FocusRecordMode.MANUAL }.seconds)
        val web = s.taskDistribution.single { it.title == "Web" }
        assertEquals(3, web.sessions)
        assertEquals(2, web.activeDays)
        assertEquals(7200L, web.focusSeconds)
        assertEquals(1, s.taskDistribution.single { it.title == "算法" }.activeDays)
    }

    @Test fun overnightRecordsCountBothDaysButOnlyOneSession() {
        val rows = listOf(row(1, monday, 23, 30, 3600))
        val both = summarizeStatistics(rows, statisticsRange(monday, StatisticsPeriod.WEEK, zone))
        val metrics = focusInsights(both, monday.plusDays(1))
        assertEquals(1, both.totals.sessions)
        assertEquals(2, both.taskDistribution.single().activeDays)
        assertEquals(2, metrics.activeDays)
        assertEquals(3600L, metrics.longSeconds)
        assertEquals(1800L, both.focusSecondsInHours(23, 24))
        assertEquals(1800L, both.focusSecondsInHours(0, 1))
        assertEquals(3600L, both.focusSecondsInHours(0, 24))
        for (d in listOf(monday, monday.plusDays(1))) {
            val one = summarizeStatistics(rows, statisticsRange(d, StatisticsPeriod.DAY, zone))
            assertEquals(1800L, one.totals.focusSeconds)
            assertEquals(1800L, focusInsights(one, d).longSeconds)
            assertEquals(1, one.taskDistribution.single().activeDays)
        }
    }

    @Test fun longThresholdUsesClippedDurationRatherThanWholeRecord() {
        val rows = listOf(row(1, monday, 23, 45, 2700))
        val first = focusInsights(summarizeStatistics(rows, statisticsRange(monday, StatisticsPeriod.DAY, zone)), monday)
        val second = focusInsights(summarizeStatistics(rows, statisticsRange(monday.plusDays(1), StatisticsPeriod.DAY, zone)), monday.plusDays(1))
        assertEquals(900L, first.longestSeconds)
        assertEquals(0L, first.longSeconds)
        assertEquals(0, first.longPercent)
        assertEquals(1800L, second.longSeconds)
        assertEquals(100, second.longPercent)
    }

    @Test fun emptyRangesHaveZeroTimeAndFutureDaysAreExcluded() {
        val summary = summarizeStatistics(emptyList(), statisticsRange(monday, StatisticsPeriod.WEEK, zone))
        val empty = focusInsights(summary, monday)
        assertEquals(1, empty.elapsedDays)
        assertEquals(0, empty.activeDays)
        assertNull(empty.longPercent)
        assertEquals(0L, summary.focusSecondsInHours(12, 16))
        assertTrue(empty.modes.isEmpty())
        val only = listOf(row(1, monday, 14, 0, 1800))
        val month = summarizeStatistics(only, statisticsRange(monday, StatisticsPeriod.MONTH, zone))
        val a = focusInsights(month, monday.plusDays(1))
        assertEquals(0L, month.focusSecondsInHours(13, 14))
        assertEquals(1800L, month.focusSecondsInHours(14, 15))
        assertEquals(11, a.elapsedDays)
        assertEquals(1, a.activeDays)
    }

    @Test fun daylightSavingFallbackAndMixedSourcesReconcileToTotal() {
        val ny = ZoneId.of("America/New_York")
        val date = LocalDate.of(2024, 11, 3)
        val start = date.atTime(0, 30).atZone(ny).toInstant().toEpochMilli()
        val session = FocusSessionEntity(id = 1, type = 0, source = "TIMER", startTime = start,
            endTime = start + 3 * 3600_000L, plannedSeconds = 1500, focusSeconds = 7200, status = 4)
        val s = summarizeStatistics(listOf(StatisticsRecord(session, emptyList())),
            statisticsRange(date, StatisticsPeriod.DAY, ny))
        val a = focusInsights(s, date)
        assertEquals(7200L, s.totals.focusSeconds)
        // Both occurrences of 01:00–02:00 contribute at 2/3 of their elapsed time.
        assertEquals(4800L, s.focusSecondsInHours(1, 2))
        assertEquals(s.totals.focusSeconds, s.hours.sumOf { it.focusSeconds })
        assertEquals(s.totals.focusSeconds, a.modes.sumOf { it.seconds })
        assertEquals(7200L, a.longSeconds)
        assertEquals(1, a.activeDays)
    }
    @Test fun recoveredWallClockRollbackStillHasConsistentHourlyTotals() {
        val base = row(1, monday, 14, 0, 2400)
        val recovered = base.copy(session = base.session.copy(endTime = base.session.startTime - 60_000))
        val s = summarizeStatistics(listOf(recovered), statisticsRange(monday, StatisticsPeriod.DAY, zone))
        val a = focusInsights(s, monday)
        assertEquals(2400L, s.totals.focusSeconds)
        assertEquals(2400L, s.hours[14].focusSeconds)
        assertEquals(s.totals.focusSeconds, s.hours.sumOf { it.focusSeconds })
        assertEquals(2400L, a.longSeconds)
        assertEquals(2400L, s.focusSecondsInHours(14, 15))
        assertEquals(0L, s.focusSecondsInHours(15, 16))
    }
    @Test fun dayDoesNotFuseSeparatedMidnightAndLateNightRecords() {
        val rows = listOf(row(1, monday, 0, 0, 3000), row(2, monday, 23, 0, 3600))
        val daySummary = summarizeStatistics(rows, statisticsRange(monday, StatisticsPeriod.DAY, zone))
        val weekSummary = summarizeStatistics(rows, statisticsRange(monday, StatisticsPeriod.WEEK, zone))
        assertEquals(3600L, daySummary.focusSecondsInHours(23, 24))
        assertEquals(3000L, weekSummary.focusSecondsInHours(0, 1))
        assertEquals(6600L, weekSummary.focusSecondsInHours(0, 24))
        assertThrows(IllegalArgumentException::class.java) { daySummary.focusSecondsInHours(23, 1) }
        assertThrows(IllegalArgumentException::class.java) { daySummary.focusSecondsInHours(1, 1) }
        assertThrows(IllegalArgumentException::class.java) { daySummary.focusSecondsInHours(0, 25) }
    }

    @Test fun selectedClockIntervalUsesOnlyOverlappingMinutesOfEachSelectedDateAndTask() {
        val rows = listOf(
            row(1, monday, 11, 50, 1800), // 12:00–12:20
            row(2, monday, 15, 40, 1800, source = "MANUAL"), // 15:40–16:00
            row(3, monday.plusDays(1), 12, 0, 1200),
            row(4, monday, 16, 0, 1500),
            row(5, monday, 13, 0, 300),
            row(6, monday, 14, 0, 1200, title = "其他任务", taskId = 2, group = "other")
        )
        StatisticsPeriod.entries.forEach { period ->
            val range = statisticsRange(monday, period, zone)
            val s = summarizeStatistics(rows, range, taskId = 1)
            val single = period == StatisticsPeriod.DAY
            assertEquals(if (single) 2400L else 3600L, s.focusSecondsInHours(12, 16))
            assertEquals(if (single) 1200L else 2400L, s.focusSecondsInHours(12, 13))
            assertEquals(0L, s.focusSecondsInHours(13, 15))
            assertEquals(s.totals.focusSeconds, s.focusSecondsInHours(0, 24))
        }
    }

    @Test fun validOriginalSessionIsNeverFilteredAgainAfterShortMidnightPart() {
        val rows = listOf(row(1, monday, 23, 58, 600, source = "MANUAL"))
        val first = summarizeStatistics(rows, statisticsRange(monday, StatisticsPeriod.DAY, zone))
        val second = summarizeStatistics(rows, statisticsRange(monday.plusDays(1), StatisticsPeriod.DAY, zone))
        val all = summarizeStatistics(rows, statisticsRange(monday, StatisticsPeriod.WEEK, zone))
        assertEquals(120L, first.totals.focusSeconds)
        assertEquals(480L, second.totals.focusSeconds)
        assertEquals(120L, first.focusSecondsInHours(23, 24))
        assertEquals(480L, all.focusSecondsInHours(0, 1))
        assertEquals(600L, all.hours.sumOf { it.focusSeconds })
        assertEquals(2, all.taskDistribution.single().activeDays)
        assertEquals(120L, focusInsights(first, monday).modes.single().seconds)
        assertEquals(480L, focusInsights(second, monday.plusDays(1)).modes.single().seconds)
    }

    @Test fun drilldownsPreserveOriginalOrderAndDistinguishRealNamedTaskFromFreeFocus() {
        val named = row(1, monday, 8, 0, 1800, title = "自由专注", taskId = 1, group = "named")
        val free = row(2, monday, 9, 0, 900, title = null, taskId = null, group = null)
        val long = row(3, monday, 10, 0, 2100)
        val s = summarizeStatistics(listOf(long, named, free), statisticsRange(monday, StatisticsPeriod.DAY, zone))
        assertEquals(listOf(1L, 3L), s.recordsIn(StatisticsRecordScope.LongSessions).map { it.id })
        assertEquals(listOf(2L), s.recordsIn(StatisticsRecordScope.Task(null, "自由专注")).map { it.id })
        assertEquals(listOf(1L), s.recordsIn(StatisticsRecordScope.Task("自由专注", "自由专注")).map { it.id })
        assertEquals(listOf(1L, 2L, 3L), s.recordsIn(StatisticsRecordScope.All).map { it.id })
    }
}
