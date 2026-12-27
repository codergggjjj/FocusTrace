package com.focustrace.statistics

import com.focustrace.data.local.entity.StatisticsRecord
import com.focustrace.data.local.entity.FocusSessionEntity
import java.math.BigInteger
import java.time.*
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import kotlin.math.roundToInt
import kotlin.math.roundToLong

const val MIN_VALID_FOCUS_SECONDS = 5 * 60L
fun isValidFocusSession(session: com.focustrace.data.local.entity.FocusSessionEntity) =
    session.focusSeconds > MIN_VALID_FOCUS_SECONDS

enum class StatisticsPeriod(val label: String, val unit: String) {
    DAY("日", "日"), WEEK("周", "周"), MONTH("月", "月"), YEAR("年", "年")
}
data class StatisticsRange(val start: LocalDate, val endExclusive: LocalDate, val zone: ZoneId) {
    val startMillis get() = start.atStartOfDay(zone).toInstant().toEpochMilli()
    val endMillis get() = endExclusive.atStartOfDay(zone).toInstant().toEpochMilli()
}
fun statisticsRange(date: LocalDate, period: StatisticsPeriod, zone: ZoneId): StatisticsRange {
    val start = when (period) {
        StatisticsPeriod.DAY -> date
        StatisticsPeriod.WEEK -> date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        StatisticsPeriod.MONTH -> date.withDayOfMonth(1)
        StatisticsPeriod.YEAR -> date.withDayOfYear(1)
    }
    val end = when (period) {
        StatisticsPeriod.DAY -> start.plusDays(1)
        StatisticsPeriod.WEEK -> start.plusWeeks(1)
        StatisticsPeriod.MONTH -> start.plusMonths(1)
        StatisticsPeriod.YEAR -> start.plusYears(1)
    }
    return StatisticsRange(start, end, zone)
}

internal fun elapsedStatisticsDays(range: StatisticsRange, today: LocalDate = LocalDate.now(range.zone)): Int =
    ChronoUnit.DAYS.between(range.start, minOf(range.endExclusive, today.plusDays(1))).toInt().coerceAtLeast(1)

internal fun elapsedStatisticsMonths(range: StatisticsRange, today: LocalDate = LocalDate.now(range.zone)): Int =
    ChronoUnit.MONTHS.between(YearMonth.from(range.start),
        YearMonth.from(minOf(range.endExclusive.minusDays(1), today)).plusMonths(1)).toInt().coerceAtLeast(1)

fun previousStatisticsRange(range: StatisticsRange, period: StatisticsPeriod): StatisticsRange {
    val start = when (period) {
        StatisticsPeriod.DAY -> range.start.minusDays(1)
        StatisticsPeriod.WEEK -> range.start.minusWeeks(1)
        StatisticsPeriod.MONTH -> range.start.minusMonths(1)
        StatisticsPeriod.YEAR -> range.start.minusYears(1)
    }
    return StatisticsRange(start, range.start, range.zone)
}

data class StatisticsTotals(val focusSeconds: Long, val sessions: Int, val pomodoros: Int,
    val distractions: Int, val distractionSeconds: Long, val focusPercent: Int?,
    val averageDistractionSeconds: Long?, val averageFirstDistractionSeconds: Long?)
data class DailyStatistics(val date: LocalDate, val totals: StatisticsTotals)
data class TaskFocusDistribution(val taskId: Long?, val title: String, val focusSeconds: Long, val sessions: Int,
    val activeDays: Int = 0, val statisticsKey: String? = null)
data class StatisticsSummary(val range: StatisticsRange, val totals: StatisticsTotals,
    val days: List<DailyStatistics>, val sessions: List<com.focustrace.data.local.entity.FocusSessionEntity>,
    val hours: List<StatisticsTotals> = emptyList(), val taskDistribution: List<TaskFocusDistribution> = emptyList(),
    val recordTitles: Map<Long, String> = emptyMap())
data class StatisticsDashboard(val current: StatisticsSummary, val previousFocusSeconds: Long,
    val insights: FocusInsights = focusInsights(current))

data class HabitStatistics(val currentStreak: Int, val longestStreak: Int, val focusedDaysInMonth: Int, val monthDaysSoFar: Int)

// Subtract cumulative whole seconds so independent adjacent queries never lose a second.
internal fun FocusSessionEntity.focusSecondsBetween(from: Long, until: Long): Long {
    val end = endTime ?: return 0
    if (end <= startTime) return if (startTime >= from && startTime < until) focusSeconds else 0
    fun cumulative(at: Long) = when {
        at <= startTime -> 0L
        at >= end -> focusSeconds
        else -> (focusSeconds.toDouble() * (at - startTime) / (end - startTime)).toLong()
    }
    return cumulative(until) - cumulative(from)
}

/** The canonical title key deliberately distinguishes a real task named 自由专注 from unassigned focus. */
internal fun statisticsTaskKey(session: FocusSessionEntity, canonicalTitle: String?): String? {
    val title = (canonicalTitle ?: session.taskTitleSnapshot)?.let(com.focustrace.data.repository.TaskIdentity::key)
    return if (session.taskId == null && session.taskGroupId == null && title in listOf(null, "自由专注")) null else title
}

private fun StatisticsRecord.clipped(from: Long, until: Long): StatisticsRecord? {
    val end = session.endTime ?: return null
    val seconds = session.focusSecondsBetween(from, until)
    if (seconds <= 0) return null
    if (session.startTime >= from && end <= until) return this
    return copy(session = session.copy(startTime = maxOf(session.startTime, from),
        endTime = minOf(end, until), focusSeconds = seconds,
        // Count a completed pomodoro only in the period containing its last instant.
        plannedSeconds = if (end <= until && session.plannedSeconds > 0 &&
            session.focusSeconds >= session.plannedSeconds) seconds else 0),
        events = events.filter { it.backgroundTime >= from && it.backgroundTime < until })
}

private inline fun FocusSessionEntity.forEachDay(zone: ZoneId, from: Long, until: Long,
    visit: (LocalDate, Long, Long) -> Unit) {
    val end = endTime ?: return
    var cursor = maxOf(startTime, from)
    var day = Instant.ofEpochMilli(cursor).atZone(zone).toLocalDate()
    do {
        val next = day.plusDays(1)
        val midnight = next.atStartOfDay(zone).toInstant().toEpochMilli()
        visit(day, cursor, minOf(midnight, until))
        day = next
        cursor = midnight
    } while (cursor < end && cursor < until)
}

internal fun FocusSessionEntity.focusDates(zone: ZoneId) = buildList {
    forEachDay(zone, startTime, Long.MAX_VALUE) { date, from, until ->
        if (focusSecondsBetween(from, until) > 0) add(date)
    }
}

/**
 * Splits each session's effective focus time across every local clock hour touched by
 * its [startTime, endTime) interval. Timer sessions may include pauses or distractions,
 * so their effective seconds are distributed in proportion to wall-clock overlap. The
 * integer remainder is assigned to the largest fractional overlaps to keep the sum exact.
 */
private fun hourlyFocusSeconds(records: List<StatisticsRecord>, zone: ZoneId): LongArray {
    val result = LongArray(24)
    records.forEach { row ->
        val session = row.session
        val endMillis = session.endTime ?: return@forEach
        val focusSeconds = session.focusSeconds.coerceAtLeast(0)
        if (focusSeconds == 0L) return@forEach
        // Recovery can preserve monotonic elapsed time even when wall time moved backwards.
        // With no reliable wall interval, credit its recorded start hour, matching the
        // same fallback already used by focusSecondsBetween and daily allocation.
        if (endMillis <= session.startTime) {
            val hour = Instant.ofEpochMilli(session.startTime).atZone(zone).hour
            result[hour] += focusSeconds
            return@forEach
        }

        val overlapMillis = LongArray(24)
        var cursor = Instant.ofEpochMilli(session.startTime)
        val end = Instant.ofEpochMilli(endMillis)
        while (cursor < end) {
            val localCursor = cursor.atZone(zone)
            val nextHour = localCursor.truncatedTo(ChronoUnit.HOURS).plusHours(1).toInstant()
            val segmentEnd = minOf(end, nextHour)
            val segmentMillis = Duration.between(cursor, segmentEnd).toMillis().coerceAtLeast(0)
            overlapMillis[localCursor.hour] += segmentMillis
            if (segmentEnd <= cursor) break
            cursor = segmentEnd
        }

        val wallMillis = overlapMillis.sum()
        if (wallMillis <= 0L) return@forEach
        val divisor = BigInteger.valueOf(wallMillis)
        val target = BigInteger.valueOf(focusSeconds)
        val remainders = mutableListOf<Pair<Int, BigInteger>>()
        var allocated = 0L
        overlapMillis.forEachIndexed { hour, millis ->
            if (millis <= 0L) return@forEachIndexed
            val quotientAndRemainder = BigInteger.valueOf(millis).multiply(target).divideAndRemainder(divisor)
            val seconds = quotientAndRemainder[0].toLong()
            result[hour] += seconds
            allocated += seconds
            remainders += hour to quotientAndRemainder[1]
        }
        var remainderSeconds = focusSeconds - allocated
        val remainderOrder = remainders.sortedWith(
            compareByDescending<Pair<Int, BigInteger>> { it.second }.thenBy { it.first }
        )
        var index = 0
        while (remainderSeconds > 0 && remainderOrder.isNotEmpty()) {
            val hour = remainderOrder[index % remainderOrder.size].first
            result[hour] = result[hour] + 1
            remainderSeconds -= 1
            index += 1
        }
    }
    return result
}

fun summarizeHabits(sessions: List<com.focustrace.data.local.entity.FocusSessionEntity>, today: LocalDate, zone: ZoneId,
    taskId: Long? = null): HabitStatistics {
    val focusedDays = sessions.asSequence().filter { taskId == null || it.taskId == taskId }.filter(::isValidFocusSession)
        .filter { it.endTime != null && it.status in listOf(3, 4) }
        .flatMap { it.focusDates(zone) }
        .filter { it <= today }.toSortedSet()
    var longest = 0
    var running = 0
    var previous: LocalDate? = null
    focusedDays.forEach { day ->
        running = if (previous?.plusDays(1) == day) running + 1 else 1
        longest = maxOf(longest, running)
        previous = day
    }
    val streakEnd = when {
        today in focusedDays -> today
        today.minusDays(1) in focusedDays -> today.minusDays(1)
        else -> null
    }
    var current = 0
    var cursor = streakEnd
    while (cursor != null && cursor in focusedDays) {
        current += 1
        cursor = cursor.minusDays(1)
    }
    val month = YearMonth.from(today)
    return HabitStatistics(
        currentStreak = current,
        longestStreak = longest,
        focusedDaysInMonth = focusedDays.count { YearMonth.from(it) == month },
        monthDaysSoFar = today.dayOfMonth
    )
}

fun summarizeStatistics(records: List<StatisticsRecord>, range: StatisticsRange, taskId: Long? = null): StatisticsSummary {
    val startMillis = range.startMillis
    val endMillis = range.endMillis
    val eligible = records.filter { (taskId == null || it.session.taskId == taskId) &&
        it.session.status in 3..4 && isValidFocusSession(it.session) && it.session.startTime < endMillis &&
        it.session.focusSecondsBetween(startMillis, endMillis) > 0 }
    val valid = eligible.mapNotNull { it.clipped(startMillis, endMillis) }
    // A clipped row no longer contains the original start or departures before its boundary.
    // First-distraction latency is a property of the whole round, attributed only where that
    // actual first departure belongs; a later departure never becomes a new "first".
    val originalFirst = eligible.mapNotNull { row ->
        row.events.minByOrNull { it.id }?.let { row.session.id to (it to row.session.startTime) }
    }.toMap()
    fun totals(rows: List<StatisticsRecord>, from: Long = startMillis, until: Long = endMillis): StatisticsTotals {
        val focus = rows.sumOf { it.session.focusSeconds.coerceAtLeast(0) }
        val events = rows.flatMap { it.events }
        val distraction = events.sumOf { it.durationSeconds.coerceAtLeast(0) }
        val firstTimes = rows.mapNotNull { row ->
            val (first, originalStart) = originalFirst[row.session.id] ?: return@mapNotNull null
            if (first.backgroundTime >= from && first.backgroundTime < until &&
                row.events.any { it.id == first.id }) {
                (first.backgroundTime - originalStart).takeIf { it >= 0 }?.div(1000)
            } else null
        }
        val denominator = focus.toDouble() + distraction.toDouble()
        return StatisticsTotals(focus, rows.size,
            rows.count { it.session.type == 0 && it.session.plannedSeconds > 0 && it.session.focusSeconds >= it.session.plannedSeconds },
            events.size, distraction, if (denominator == 0.0) null else (100 * focus / denominator).roundToInt(),
            if (events.isEmpty()) null else (distraction.toDouble() / events.size).roundToLong(),
            if (firstTimes.isEmpty()) null else firstTimes.average().roundToLong())
    }
    val byDay = mutableMapOf<LocalDate, MutableList<StatisticsRecord>>()
    for (row in eligible) {
        row.session.forEachDay(range.zone, startMillis, endMillis) { day, from, until ->
            row.clipped(from, until)?.let { byDay.getOrPut(day) { mutableListOf() }.add(it) }
        }
    }
    val days = generateSequence(range.start) { it.plusDays(1) }.takeWhile { it < range.endExclusive }
        .map { day ->
            val from = day.atStartOfDay(range.zone).toInstant().toEpochMilli()
            val until = day.plusDays(1).atStartOfDay(range.zone).toInstant().toEpochMilli()
            DailyStatistics(day, totals(byDay[day].orEmpty(), from, until))
        }.toList()
    val byStartHour = valid.groupBy { Instant.ofEpochMilli(it.session.startTime).atZone(range.zone).hour }
    val focusByHour = hourlyFocusSeconds(byDay.values.flatten(), range.zone)
    val hours = (0..23).map { hour ->
        val startHourTotals = totals(byStartHour[hour].orEmpty())
        val focus = focusByHour[hour]
        val denominator = focus.toDouble() + startHourTotals.distractionSeconds.toDouble()
        startHourTotals.copy(
            focusSeconds = focus,
            focusPercent = if (denominator == 0.0) null else (100 * focus / denominator).roundToInt()
        )
    }
    // Use the same canonical title key for both time and covered dates. DAO resolves stable
    // task-group names before aggregation; multiple same-name records on one day count once.
    fun taskKey(row: StatisticsRecord): String? = statisticsTaskKey(row.session, row.statisticsTitle)
    val taskDays = byDay.values.asSequence()
        .flatMap { rows -> rows.asSequence().map(::taskKey).distinct() }
        .groupingBy { it }.eachCount()
    val taskDistribution = valid.groupBy(::taskKey).map { (key, rows) ->
        val title = key?.let { (rows.first().statisticsTitle ?: rows.first().session.taskTitleSnapshot)?.trim() }
        val firstId = rows.first().session.taskId
        val singleId = firstId?.takeIf { id -> rows.all { it.session.taskId == id } }
        TaskFocusDistribution(singleId, title ?: "自由专注",
            rows.sumOf { it.session.focusSeconds }, rows.size, taskDays[key] ?: 0, key)
    }
        .sortedWith(compareByDescending<TaskFocusDistribution> { it.focusSeconds }.thenBy { it.title })
    return StatisticsSummary(range, totals(valid), days,
        eligible.map { it.session }.sortedWith(compareBy<com.focustrace.data.local.entity.FocusSessionEntity> { it.startTime }.thenBy { it.id }),
        hours, taskDistribution, eligible.mapNotNull { row -> row.statisticsTitle?.let { row.session.id to it } }.toMap())
}
