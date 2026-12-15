package com.focustrace.data.repository

import com.focustrace.data.local.dao.FocusSessionDao
import com.focustrace.statistics.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import java.time.LocalDate
import java.time.ZoneId

data class TodoFocusSummary(val focusSeconds: Long, val taskSessions: Map<Long, Int>)

class StatisticsRepository(private val sessions: FocusSessionDao) {
    fun focusSeconds(range: StatisticsRange, taskId: Long? = null, title: String? = null) =
        sessions.observeFocusSeconds(range.startMillis, range.endMillis, taskId, title).distinctUntilChanged()

    fun todoSummary(range: StatisticsRange) = sessions.observeTaskTotals(range.startMillis, range.endMillis)
        .distinctUntilChanged()
        .map { totals ->
            // Free focus and deleted tasks contribute time but have no current task card.
            val counts = buildMap {
                for (row in totals) if (row.seconds > 0) row.taskId?.let { put(it, row.sessions) }
            }
            TodoFocusSummary(totals.sumOf { it.seconds }, counts)
        }.flowOn(Dispatchers.Default)

    fun learningGoals(today: LocalDate, zone: ZoneId, dailyMinutes: Int, weeklyMinutes: Int): kotlinx.coroutines.flow.Flow<LearningGoalsSummary> {
        val week = statisticsRange(today, StatisticsPeriod.WEEK, zone)
        if (dailyMinutes == 0 && weeklyMinutes == 0) return flowOf(LearningGoalsSummary(today, week.start,
            LearningGoalProgress(0, 0), LearningGoalProgress(0, 0)))
        val day = statisticsRange(today, StatisticsPeriod.DAY, zone)
        return sessions.observeGoalTotals(week.startMillis, week.endMillis, day.startMillis, day.endMillis)
            .distinctUntilChanged()
            .map { totals ->
                LearningGoalsSummary(today, week.start, LearningGoalProgress(dailyMinutes, totals.dailySeconds),
                    LearningGoalProgress(weeklyMinutes, totals.weeklySeconds))
            }
    }
    fun taskStudy(taskId: Long, range: StatisticsRange) = sessions.observeTaskStatistics(taskId)
        .distinctUntilChanged()
        .map { rows ->
            val records = rows.map { it.session }
            val byDay = records.groupBy { java.time.Instant.ofEpochMilli(it.startTime).atZone(range.zone).toLocalDate() }
            TaskStudySummary(records.sumOf { it.focusSeconds }, records, byDay,
                summarizeStatistics(rows, range, taskId),
                records.asSequence().flatMap { it.focusDates(range.zone) }.distinct().count())
        }.flowOn(Dispatchers.Default)
    fun sessionsBetween(start: Long, end: Long) = sessions.getSessionsBetween(start, end)
    fun statistics(range: StatisticsRange) = statistics(range, null)
    fun statistics(range: StatisticsRange, taskId: Long?, title: String? = null) = sessions.observeStatistics(range.startMillis, range.endMillis, title)
        .distinctUntilChanged()
        .map { summarizeStatistics(it, range, taskId) }
        .flowOn(Dispatchers.Default)
    fun dashboard(range: StatisticsRange, period: StatisticsPeriod, taskId: Long? = null, title: String? = null) = combine(
        statistics(range, taskId, title), focusSeconds(previousStatisticsRange(range, period), taskId, title)
    ) { current, previous -> StatisticsDashboard(current, previous) }
        .flowOn(Dispatchers.Default)
    fun habits(today: LocalDate, zone: ZoneId, taskId: Long? = null, title: String? = null) = sessions.observeValidSessions(title)
        .distinctUntilChanged()
        .map { summarizeHabits(it, today, zone, taskId) }
        .flowOn(Dispatchers.Default)
}
