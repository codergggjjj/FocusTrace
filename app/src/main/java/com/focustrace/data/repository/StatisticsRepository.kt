package com.focustrace.data.repository

import com.focustrace.data.local.dao.FocusSessionDao
import com.focustrace.data.local.entity.StatisticsRecord
import com.focustrace.data.local.entity.TaskEntity
import kotlinx.coroutines.flow.Flow
import com.focustrace.statistics.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import java.time.LocalDate
import java.time.ZoneId

data class TodoFocusSummary(val focusSeconds: Long, val taskSessions: Map<Long, Int>,
    val taskSeconds: Map<Long, Long>)

private data class FocusAmount(val sessions: Int, val seconds: Long)

internal data class TodoDaySnapshot(val date: LocalDate, val tasks: List<TaskEntity>,
    val pending: List<TaskEntity>, val summary: TodoFocusSummary)

internal data class TaskStudyWindows(val week: TaskStudySummary, val month: TaskStudySummary)

class StatisticsRepository(private val sessions: FocusSessionDao) {
    fun focusSeconds(range: StatisticsRange, taskId: Long? = null, title: String? = null, groupId: String? = null) =
        (if (groupId == null) sessions.observeFocusSeconds(range.startMillis, range.endMillis, taskId, title)
        else sessions.observeFocusSecondsByGroup(range.startMillis, range.endMillis, groupId)).distinctUntilChanged()

    fun todoSummary(range: StatisticsRange) =
        todoDaySnapshot(range, sessions.observeVisibleTasks()).map { it.summary }.distinctUntilChanged()

    /** Share the visible task stream with repeat reconciliation and reduce each group only once. */
    internal fun todoDaySnapshot(range: StatisticsRange, visibleTasks: Flow<List<TaskEntity>>): Flow<TodoDaySnapshot> {
        val totals = sessions.observeTaskTotals(range.startMillis, range.endMillis)
            .distinctUntilChanged().map { rows ->
                val grouped = rows.filter { it.taskGroupId != null }.groupBy { it.taskGroupId }
                    .mapValues { (_, values) -> FocusAmount(values.sumOf { it.sessions }, values.sumOf { it.seconds }) }
                val legacy = rows.filter { it.taskGroupId == null &&
                    (it.taskId != null || TaskIdentity.orphanKey(it.statisticsTitle) != null) }
                    .groupBy { it.statisticsTitle?.let(TaskIdentity::key) }
                    .mapValues { (_, values) -> FocusAmount(values.sumOf { it.sessions }, values.sumOf { it.seconds }) }
                Triple(rows.sumOf { it.seconds }, grouped, legacy)
            }
        val taskLists = visibleTasks.distinctUntilChanged().map { tasks ->
            tasks to TaskRepeat.pending(tasks, range.start)
        }
        return combine(totals, taskLists) { (total, grouped, legacy), (tasks, pending) ->
            val counts = mutableMapOf<Long, Int>()
            val seconds = mutableMapOf<Long, Long>()
            for (task in tasks) {
                val group = grouped[task.taskGroupId]
                val old = legacy[TaskIdentity.key(task.title)]
                val count = (group?.sessions ?: 0) + (old?.sessions ?: 0)
                val duration = (group?.seconds ?: 0L) + (old?.seconds ?: 0L)
                if (count > 0) counts[task.id] = count
                if (duration > 0L) seconds[task.id] = duration
            }
            TodoDaySnapshot(range.start, tasks, pending, TodoFocusSummary(total, counts, seconds))
        }.distinctUntilChanged().flowOn(Dispatchers.Default)
    }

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
    private fun taskStudyRows(taskId: Long) = sessions.observeTaskStatistics(taskId).distinctUntilChanged()

    private fun List<StatisticsRecord>.inRange(range: StatisticsRange) = filter { row ->
        row.session.startTime < range.endMillis &&
            row.session.focusSecondsBetween(range.startMillis, range.endMillis) > 0
    }

    private fun summarizeTaskStudy(rows: List<StatisticsRecord>, range: StatisticsRange,
        recent: List<StatisticsRecord>): TaskStudySummary {
        // The DAO sorts by original start time descending. Keep the same lifetime order and date grouping.
        val records = rows.map { it.session }
        val byDay = records.groupBy { java.time.Instant.ofEpochMilli(it.startTime).atZone(range.zone).toLocalDate() }
        return TaskStudySummary(records.sumOf { it.focusSeconds }, records, byDay,
            summarizeStatistics(recent, range),
            records.asSequence().flatMap { it.focusDates(range.zone) }.distinct().count(),
            rows.mapNotNull { row -> row.statisticsTitle?.let { row.session.id to it } }.toMap())
    }

    fun taskStudy(taskId: Long, range: StatisticsRange) = taskStudyRows(taskId)
        .map { rows -> summarizeTaskStudy(rows, range, rows.inRange(range)) }.flowOn(Dispatchers.Default)

    /** One lifetime observation; both rolling windows share the lifetime lists and group metadata. */
    internal fun taskStudyWindows(taskId: Long, calendar: Flow<Pair<LocalDate, ZoneId>>) =
        combine(taskStudyRows(taskId), calendar.distinctUntilChanged()) { rows, (today, zone) ->
            val end = today.plusDays(1)
            val monthRange = StatisticsRange(today.minusDays(29), end, zone)
            val weekRange = StatisticsRange(today.minusDays(6), end, zone)
            val recent = rows.inRange(monthRange)
            val month = summarizeTaskStudy(rows, monthRange, recent)
            TaskStudyWindows(month.copy(trend = summarizeStatistics(recent.inRange(weekRange), weekRange)), month)
        }.flowOn(Dispatchers.Default)

    fun sessionsBetween(start: Long, end: Long) = sessions.getSessionsBetween(start, end)
    fun statistics(range: StatisticsRange, taskId: Long? = null, title: String? = null, groupId: String? = null) =
        (when {
            groupId != null -> sessions.observeStatisticsByGroup(range.startMillis, range.endMillis, groupId)
            taskId == null -> sessions.observeStatistics(range.startMillis, range.endMillis, title)
            else -> sessions.observeTaskStatistics(taskId)
        }).distinctUntilChanged()
        .map { rows -> summarizeStatistics(if (groupId != null || taskId == null || title == null) rows else
            rows.filter { TaskIdentity.key(it.statisticsTitle.orEmpty()) == TaskIdentity.key(title) }, range) }
        .flowOn(Dispatchers.Default)
    fun dashboard(range: StatisticsRange, period: StatisticsPeriod, taskId: Long? = null, title: String? = null, groupId: String? = null,
        today: LocalDate = LocalDate.now(range.zone)) = combine(
        statistics(range, taskId, title, groupId), focusSeconds(previousStatisticsRange(range, period), taskId, title, groupId)
    ) { current, previous -> StatisticsDashboard(current, previous, focusInsights(current, today)) }
        .flowOn(Dispatchers.Default)
    fun habits(today: LocalDate, zone: ZoneId, taskId: Long? = null, title: String? = null) =
        (if (taskId == null) sessions.observeValidSessions(title)
        else sessions.observeTaskStatistics(taskId).map { rows ->
            rows.filter { title == null || TaskIdentity.key(it.statisticsTitle.orEmpty()) == TaskIdentity.key(title) }.map { it.session }
        }).distinctUntilChanged()
        .map { summarizeHabits(it, today, zone) }
        .flowOn(Dispatchers.Default)
}
