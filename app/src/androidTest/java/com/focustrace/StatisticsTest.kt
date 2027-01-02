package com.focustrace

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.focustrace.data.local.FocusTraceDatabase
import com.focustrace.data.local.entity.*
import com.focustrace.data.repository.StatisticsRepository
import com.focustrace.statistics.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import androidx.lifecycle.viewModelScope
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.*

@RunWith(AndroidJUnit4::class)
class StatisticsTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val date = LocalDate.of(2024, 2, 29)
    private fun row(id: Long, focus: Long, duration: Long = 0): StatisticsRecord {
        val start = date.atStartOfDay(zone).toInstant().toEpochMilli()
        return StatisticsRecord(FocusSessionEntity(id = id, type = 0, startTime = start,
            endTime = start + focus.coerceAtLeast(1) * 1000, plannedSeconds = 100, focusSeconds = focus, status = 4),
            if (duration == 0L) emptyList() else listOf(DistractionEventEntity(id, id, start + 10000, start + 10000 + duration * 1000, duration)))
    }

    @Test fun historyOrdersByOriginalStartTimeNotEndOrInsertionOrder() {
        fun session(id: Long, day: LocalDate, hour: Int, seconds: Long): StatisticsRecord {
            val start = day.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()
            val source = row(id, seconds)
            return source.copy(session = source.session.copy(startTime = start,
                endTime = start + seconds * 1000, source = if (id == 9L) "MANUAL" else "TIMER"))
        }
        val inputs = listOf(
            session(9, date, 8, 14400),         // inserted later; ends after the 10:00 record
            session(2, date, 10, 1800),
            session(7, date, 10, 3600),         // same start: deterministic ID tie break
            session(3, date.minusDays(1), 23, 36000) // overlaps today, but started yesterday
        )
        StatisticsPeriod.entries.forEach { period ->
            val summary = summarizeStatistics(inputs, statisticsRange(date, period, zone))
            assertEquals(listOf(3L, 9L, 2L, 7L), summary.sessions.map { it.id })
        }
    }

    @Test fun trendAverageUsesElapsedCalendarDaysOrMonths() {
        val zone = ZoneId.of("Asia/Shanghai")
        val today = LocalDate.of(2024, 6, 12)
        val week = statisticsRange(today, StatisticsPeriod.WEEK, zone)
        val year = statisticsRange(today, StatisticsPeriod.YEAR, zone)
        assertEquals(3, elapsedStatisticsDays(week, today))
        assertEquals(7, elapsedStatisticsDays(week, today.plusWeeks(1)))
        assertEquals(6, elapsedStatisticsMonths(year, today))
        assertEquals(12, elapsedStatisticsMonths(year, today.plusYears(1)))
    }

    @Test fun monthDashboardReusesItsOwnHeatmapQuery() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), FocusTraceDatabase::class.java).build()
        val realDao = db.focusSessionDao()
        val month = statisticsRange(LocalDate.now(), StatisticsPeriod.MONTH, ZoneId.systemDefault())
        val count = java.util.concurrent.atomic.AtomicInteger()
        val dao = object : com.focustrace.data.local.dao.FocusSessionDao by realDao {
            override fun observeStatistics(start: Long, end: Long, title: String?): kotlinx.coroutines.flow.Flow<List<StatisticsRecord>> {
                if (start == month.startMillis && end == month.endMillis) count.incrementAndGet()
                return realDao.observeStatistics(start, end, title)
            }
        }
        val vm = com.focustrace.ui.statistics.StatisticsViewModel(StatisticsRepository(dao),
            com.focustrace.data.repository.FocusRepository(realDao, db.distractionDao()),
            com.focustrace.data.repository.TaskRepository(db.taskDao()))
        try {
            val observer = launch { vm.heatmap.collect { } }
            try {
                kotlinx.coroutines.withTimeout(5000) { vm.heatmap.first { it is com.focustrace.ui.components.LoadState.Ready } }
                assertEquals(1, count.get())
                vm.choose(StatisticsPeriod.MONTH)
                kotlinx.coroutines.withTimeout(5000) { vm.heatmap.first { it is com.focustrace.ui.components.LoadState.Loading } }
                val result = kotlinx.coroutines.withTimeout(5000) { vm.uiState.first {
                    it is com.focustrace.ui.components.LoadState.Ready && it.value.current.range == month
                } } as com.focustrace.ui.components.LoadState.Ready
                assertEquals(month, result.value.current.range)
                assertEquals(2, count.get())
            } finally { observer.cancel() }
        } finally { vm.viewModelScope.cancel(); db.close() }
    }

    @Test fun calendarMonthNavigationKeepsDashboardAndUsesExactQuery() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), FocusTraceDatabase::class.java).build()
        val dao = db.focusSessionDao()
        val vm = com.focustrace.ui.statistics.StatisticsViewModel(StatisticsRepository(dao),
            com.focustrace.data.repository.FocusRepository(dao, db.distractionDao()),
            com.focustrace.data.repository.TaskRepository(db.taskDao()))
        try {
            vm.viewDay(LocalDate.of(2024, 1, 31))
            val selection = kotlinx.coroutines.withTimeout(5000) { vm.selection.first { it.range.start == LocalDate.of(2024, 1, 31) } }
            vm.shiftCalendarMonth(-1)
            assertEquals(YearMonth.of(2023, 12), vm.calendarMonth(selection, vm.calendarMonthOverride.value))
            val january = vm.dashboardRequest.first { it.selection == selection }
            assertEquals(LocalDate.of(2023, 12, 1), vm.heatmapQuery(january, vm.calendarMonthOverride.value)?.range?.start)
            assertEquals(LocalDate.of(2024, 1, 31), vm.selection.value.range.start)
            vm.shiftCalendarMonth(1)
            assertEquals(YearMonth.of(2024, 1), vm.calendarMonth(selection, vm.calendarMonthOverride.value))
            vm.viewDay(LocalDate.of(2024, 2, 29))
            assertNull(vm.calendarMonthOverride.value)
            vm.current()
            vm.shiftCalendarMonth(1)
            assertNull(vm.calendarMonthOverride.value)
        } finally { vm.viewModelScope.cancel(); db.close() }
    }

    @Test fun hourlyChartSplitsTimerSessionByActualHourOverlap() {
        val source = row(1, 6600, 20)
        val start = date.atTime(13, 0).atZone(zone).toInstant().toEpochMilli()
        val session = source.copy(session = source.session.copy(startTime = start,
            endTime = date.atTime(14, 50).atZone(zone).toInstant().toEpochMilli()))
        val result = summarizeStatistics(listOf(session), statisticsRange(date, StatisticsPeriod.DAY, zone))
        assertEquals(24, result.hours.size)
        assertEquals(3600L, result.hours[13].focusSeconds)
        assertEquals(3000L, result.hours[14].focusSeconds)
        assertEquals(20L, result.hours[13].distractionSeconds)
        assertEquals(result.totals.focusSeconds, result.hours.sumOf { it.focusSeconds })
    }

    @Test fun hourlyChartSplitsManualSessionAcrossEveryCoveredHour() {
        val start = date.atTime(13, 30).atZone(zone).toInstant().toEpochMilli()
        val manual = row(2, 6000).copy(session = row(2, 6000).session.copy(
            startTime = start,
            endTime = date.atTime(15, 10).atZone(zone).toInstant().toEpochMilli(),
            type = 1,
            source = "MANUAL"
        ))
        val result = summarizeStatistics(listOf(manual), statisticsRange(date, StatisticsPeriod.DAY, zone))
        assertEquals(1800L, result.hours[13].focusSeconds)
        assertEquals(3600L, result.hours[14].focusSeconds)
        assertEquals(600L, result.hours[15].focusSeconds)
        assertEquals(6000L, result.hours.sumOf { it.focusSeconds })
    }

    @Test fun hourlyChartKeepsEffectiveTotalWhenWallTimeIncludesPauses() {
        val start = date.atTime(13, 0).atZone(zone).toInstant().toEpochMilli()
        val timer = row(3, 3600).copy(session = row(3, 3600).session.copy(
            startTime = start,
            endTime = date.atTime(15, 0).atZone(zone).toInstant().toEpochMilli()
        ))
        val result = summarizeStatistics(listOf(timer), statisticsRange(date, StatisticsPeriod.DAY, zone))
        assertEquals(1800L, result.hours[13].focusSeconds)
        assertEquals(1800L, result.hours[14].focusSeconds)
        assertEquals(3600L, result.hours.sumOf { it.focusSeconds })
    }

    @Test fun heatmapThresholdsAreStable() {
        assertEquals(listOf(0, 1, 1, 2, 2, 3, 3, 4),
            listOf(0L, 1L, 1799L, 1800L, 3599L, 3600L, 7199L, 7200L).map { com.focustrace.ui.statistics.heatLevel(it) })
    }
    @Test fun calendarRangesUseMondayLeapMonthAndDst() {
        val week = statisticsRange(LocalDate.of(2023, 1, 1), StatisticsPeriod.WEEK, zone)
        assertEquals(LocalDate.of(2022, 12, 26), week.start)
        assertEquals(LocalDate.of(2023, 1, 2), week.endExclusive)
        val month = statisticsRange(date, StatisticsPeriod.MONTH, zone)
        assertEquals(29, summarizeStatistics(emptyList(), month).days.size)
        val year = statisticsRange(date, StatisticsPeriod.YEAR, zone)
        assertEquals(LocalDate.of(2024, 1, 1), year.start)
        assertEquals(LocalDate.of(2025, 1, 1), year.endExclusive)
        assertEquals(LocalDate.of(2023, 1, 1), previousStatisticsRange(year, StatisticsPeriod.YEAR).start)
        val ny = ZoneId.of("America/New_York")
        val spring = statisticsRange(LocalDate.of(2024, 3, 10), StatisticsPeriod.DAY, ny)
        val fall = statisticsRange(LocalDate.of(2024, 11, 3), StatisticsPeriod.DAY, ny)
        assertEquals(23 * 3600000L, spring.endMillis - spring.startMillis)
        assertEquals(25 * 3600000L, fall.endMillis - fall.startMillis)
    }

    @Test fun weightedTotalsExcludeUnfinishedAndShortSessions() {
        val a = row(1, 301, 100)
        val b = row(2, 900)
        val active = row(3, 800).let { it.copy(session = it.session.copy(status = 1, endTime = null)) }
        val resting = row(4, 0).let { it.copy(session = it.session.copy(status = 3)) }
        val fiveMinutes = row(5, 300, 50)
        val range = statisticsRange(date, StatisticsPeriod.MONTH, zone)
        val result = summarizeStatistics(listOf(a, b, active, resting, fiveMinutes), range)
        assertEquals(1201L, result.totals.focusSeconds)
        assertEquals(2, result.totals.sessions)
        assertEquals(2, result.totals.pomodoros)
        assertEquals(92, result.totals.focusPercent)
        assertEquals(100L, result.totals.averageDistractionSeconds)
        assertEquals(10L, result.totals.averageFirstDistractionSeconds)
        assertEquals(0L, result.days.first().totals.focusSeconds)
        assertEquals(1201L, result.days.last().totals.focusSeconds)
        assertFalse(result.sessions.any { it.id == fiveMinutes.session.id })
        assertEquals(0, summarizeStatistics(listOf(a), statisticsRange(date.plusDays(1), StatisticsPeriod.DAY, zone)).totals.sessions)
        assertNull(summarizeStatistics(emptyList(), range).totals.focusPercent)
    }

    @Test fun taskDistributionHoursAndHabitsComeFromValidSessions() {
        val firstStart = date.minusDays(1).atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
        val first = row(1, 1800).copy(session = row(1, 1800).session.copy(taskId = 7, taskTitleSnapshot = "算法",
            startTime = firstStart, endTime = firstStart + 1800000))
        val secondDay = date
        val secondStart = secondDay.atTime(20, 0).atZone(zone).toInstant().toEpochMilli()
        val second = row(2, 3600).copy(session = row(2, 3600).session.copy(taskId = 7, taskTitleSnapshot = "算法",
            startTime = secondStart, endTime = secondStart + 3600000))
        val short = row(3, 300).copy(session = row(3, 300).session.copy(taskTitleSnapshot = "不应计入"))
        val range = statisticsRange(date, StatisticsPeriod.MONTH, zone)
        val result = summarizeStatistics(listOf(first, second, short), range)
        assertEquals(1, result.taskDistribution.size)
        assertEquals("算法", result.taskDistribution.single().title)
        assertEquals(5400L, result.taskDistribution.single().focusSeconds)
        assertEquals(3600L, result.hours[20].focusSeconds)
        val habits = summarizeHabits(listOf(first.session, second.session, short.session), secondDay, zone)
        assertEquals(2, habits.currentStreak)
        assertEquals(2, habits.longestStreak)
        assertEquals(2, habits.focusedDaysInMonth)
    }

    @Test fun taskFilterScopesTotalsChartsRecordsAndHabitsTogether() {
        val firstStart = date.atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
        val first = row(10, 1800).copy(session = row(10, 1800).session.copy(taskId = 7,
            taskTitleSnapshot = "算法", startTime = firstStart, endTime = firstStart + 1_800_000))
        val secondStart = date.atTime(14, 0).atZone(zone).toInstant().toEpochMilli()
        val second = row(11, 3600).copy(session = row(11, 3600).session.copy(taskId = 8,
            taskTitleSnapshot = "英语", startTime = secondStart, endTime = secondStart + 3_600_000))
        val range = statisticsRange(date, StatisticsPeriod.DAY, zone)

        val filtered = summarizeStatistics(listOf(first, second), range, taskId = 7)
        assertEquals(1800L, filtered.totals.focusSeconds)
        assertEquals(1, filtered.totals.sessions)
        assertEquals(listOf("算法"), filtered.taskDistribution.map { it.title })
        assertEquals(listOf(10L), filtered.sessions.map { it.id })
        assertEquals(1800L, filtered.hours[9].focusSeconds)
        assertEquals(0L, filtered.hours[14].focusSeconds)

        val habits = summarizeHabits(listOf(first.session, second.session), date, zone, taskId = 7)
        assertEquals(1, habits.currentStreak)
        assertEquals(1, habits.focusedDaysInMonth)
    }

    @Test fun overnightSessionSplitsAcrossYearWeekAndDayWithoutDuplicatingHistory() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), FocusTraceDatabase::class.java).build()
        try {
            val dao = db.focusSessionDao()
            val repository = StatisticsRepository(dao)
            val task = db.taskDao().insert(TaskEntity(title = "跨夜", targetMinutes = 120, createdAt = 1, updatedAt = 1))
            val monday = LocalDate.of(2024, 1, 1)
            val midnight = monday.atStartOfDay(zone).toInstant().toEpochMilli()
            val session = row(1, 7200).session.copy(taskId = task, startTime = midnight - 3600000,
                endTime = midnight + 3600000, plannedSeconds = 7200)
            dao.insert(session)
            for (day in listOf(monday.minusDays(1), monday)) {
                val range = statisticsRange(day, StatisticsPeriod.DAY, zone)
                val stats = repository.statistics(range).first()
                assertEquals(listOf(session), stats.sessions)
                assertEquals(3600L, stats.totals.focusSeconds)
                assertEquals(3600L, stats.hours[if (day == monday) 0 else 23].focusSeconds)
                assertEquals(3600L, stats.taskDistribution.single().focusSeconds)
                assertEquals(3600L, repository.focusSeconds(range, task).first())
                val todo = repository.todoSummary(range).first()
                assertEquals(3600L, todo.focusSeconds)
                assertEquals(mapOf(task to 1), todo.taskSessions)
                assertEquals(mapOf(task to 3600L), todo.taskSeconds)
                val goals = repository.learningGoals(day, zone, 120, 600).first()
                assertEquals(3600L, goals.daily.focusSeconds)
                assertEquals(3600L, goals.weekly.focusSeconds)
                for (period in listOf(StatisticsPeriod.WEEK, StatisticsPeriod.MONTH, StatisticsPeriod.YEAR)) {
                    val result = repository.statistics(statisticsRange(day, period, zone)).first()
                    assertEquals(3600L, result.totals.focusSeconds)
                    assertEquals(3600L, result.days.single { it.date == day }.totals.focusSeconds)
                }
            }
            val both = StatisticsRange(monday.minusDays(1), monday.plusDays(1), zone)
            val study = repository.taskStudy(task, both).first()
            assertEquals(2, study.focusedDays)
            assertEquals(1, study.trend.totals.sessions)
            assertEquals(1, study.trend.totals.pomodoros)
            assertEquals(listOf(3600L, 3600L), study.trend.days.map { it.totals.focusSeconds })
            assertEquals(2, repository.habits(monday, zone).first().currentStreak)
            dao.update(session.copy(endTime = midnight))
            assertTrue(repository.statistics(statisticsRange(monday, StatisticsPeriod.DAY, zone)).first().sessions.isEmpty())
        } finally { db.close() }
    }

    @Test fun midnightRoundingPreservesShortPortionsAndEffectiveTotal() {
        val first = statisticsRange(date, StatisticsPeriod.DAY, zone)
        val second = statisticsRange(date.plusDays(1), StatisticsPeriod.DAY, zone)
        val original = row(1, 301)
        val overnight = original.copy(session = original.session.copy(startTime = first.endMillis - 300000,
            endTime = first.endMillis + 300000))
        assertEquals(150L, summarizeStatistics(listOf(overnight), first).totals.focusSeconds)
        assertEquals(151L, summarizeStatistics(listOf(overnight), second).totals.focusSeconds)
        val short = overnight.copy(session = overnight.session.copy(focusSeconds = 300))
        assertEquals(0L, summarizeStatistics(listOf(short), second).totals.focusSeconds)
    }

    @Test fun sameTitleIncludesAllCopiesButPreservesIndividualReports() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), FocusTraceDatabase::class.java).build()
        try {
            val dao = db.focusSessionDao()
            val repo = StatisticsRepository(dao)
            val task = TaskEntity(title = "编译原理", targetMinutes = 25, createdAt = 1, updatedAt = 1)
            val root = db.taskDao().insert(task.copy(repeatType = "DAILY"))
            val child = db.taskDao().insert(task.copy(repeatParentId = root, repeatDate = date.toString()))
            val other = db.taskDao().insert(task.copy(title = "Android"))
            val day = statisticsRange(date, StatisticsPeriod.DAY, zone)
            dao.insert(row(1, 600).session.copy(taskId = root, taskTitleSnapshot = "原名称"))
            dao.insert(row(2, 900).session.copy(taskId = child, taskTitleSnapshot = task.title, source = "MANUAL"))
            dao.insert(row(3, 1200).session.copy(taskId = other, taskTitleSnapshot = "Android"))
            dao.insert(row(4, 300).session.copy(taskId = root))
            dao.insert(row(5, 450).session.copy(taskId = child, startTime = day.startMillis - 450000,
                endTime = day.startMillis, taskTitleSnapshot = task.title))
            val dashboard = repo.dashboard(day, StatisticsPeriod.DAY, title = task.title).first()
            assertEquals(450L, dashboard.previousFocusSeconds)
            assertEquals(1500L, dashboard.current.totals.focusSeconds)
            assertEquals(2, dashboard.current.totals.sessions)
            assertEquals("原名称", dashboard.current.sessions.single { it.id == 1L }.taskTitleSnapshot)
            assertEquals(2, repo.habits(date, zone, title = task.title).first().currentStreak)
            val all = repo.statistics(day).first()
            assertEquals(2700L, all.totals.focusSeconds)
            assertEquals(2, all.taskDistribution.size)
            assertEquals(1500L, all.taskDistribution.single { it.title == task.title }.focusSeconds)
            db.taskDao().delete(task.copy(id = child))
            assertEquals(1500L, repo.statistics(day, null, task.title).first().totals.focusSeconds)
        } finally { db.close() }
    }

    @Test fun lightweightTotalsMatchFullStatisticsAndTaskFilter() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), FocusTraceDatabase::class.java).build()
        try {
            val dao = db.focusSessionDao()
            val repository = StatisticsRepository(dao)
            val range = statisticsRange(date, StatisticsPeriod.DAY, zone)
            val nextDay = statisticsRange(date.plusDays(1), StatisticsPeriod.DAY, zone)
            val taskId = db.taskDao().insert(TaskEntity(title = "测试", targetMinutes = 25, createdAt = 1, updatedAt = 1))
            assertEquals(0L, repository.focusSeconds(range).first())
            assertTrue(repository.todoSummary(range).first().taskSessions.isEmpty())

            dao.insert(row(1, 300).session.copy(taskId = taskId))
            dao.insert(row(2, 301).session.copy(taskId = taskId))
            dao.insert(row(3, 600).session.copy(taskId = taskId, source = "MANUAL"))
            dao.insert(row(4, 420).session.copy(status = 3))
            dao.insert(row(5, 500).session.copy(taskId = taskId, status = 2))
            dao.insert(row(6, 800).session.copy(taskId = taskId, endTime = null))
            dao.insert(row(7, 900).session.copy(startTime = range.endMillis, endTime = range.endMillis + 900_000))

            val todo = repository.todoSummary(range).first()
            assertEquals(1321L, todo.focusSeconds)
            assertEquals(mapOf(taskId to 2), todo.taskSessions)
            assertEquals(mapOf(taskId to 901L), todo.taskSeconds)
            for (filter in listOf(null, taskId)) {
                val full = repository.statistics(range, filter).first().totals.focusSeconds
                assertEquals(if (filter == null) 1321L else 901L, full)
                assertEquals(full, repository.focusSeconds(range, filter).first())
                assertEquals(full, repository.dashboard(nextDay, StatisticsPeriod.DAY, filter).first().previousFocusSeconds)
            }
        } finally { db.close() }
    }

    @Test fun roomStatisticsObserveUpdatedRecords() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), FocusTraceDatabase::class.java).build()
        try {
            val taskId = db.taskDao().insert(TaskEntity(title = "测试", targetMinutes = 25, createdAt = 1, updatedAt = 1))
            val sample = row(1, 300, 20)
            db.focusSessionDao().insert(sample.session.copy(taskId = taskId))
            db.distractionDao().insert(sample.events.single())
            val range = statisticsRange(date, StatisticsPeriod.DAY, zone)
            val flow = db.focusSessionDao().observeStatistics(range.startMillis, range.endMillis)
            val result = summarizeStatistics(flow.first(), range)
            assertEquals(0L, result.totals.focusSeconds)
            assertEquals(0L, result.totals.distractionSeconds)
            assertEquals(0L, db.focusSessionDao().observeTaskFocusSeconds(taskId).first())
            db.focusSessionDao().update(sample.session.copy(taskId = taskId, focusSeconds = 301))
            assertEquals(301L, summarizeStatistics(flow.first(), range).totals.focusSeconds)
            assertEquals(301L, db.focusSessionDao().observeTaskFocusSeconds(taskId).first())
        } finally { db.close() }
    }
}
