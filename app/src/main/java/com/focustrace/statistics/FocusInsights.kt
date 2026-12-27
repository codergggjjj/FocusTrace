package com.focustrace.statistics

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

const val LONG_FOCUS_SECONDS = 30 * 60L

enum class FocusRecordMode(val label: String) {
    POMODORO("番茄钟"), STOPWATCH("正向计时"), MANUAL("手动补录"), OTHER("其他")
}

data class ModeFocus(val mode: FocusRecordMode, val seconds: Long, val sessions: Int)

data class FocusWindow(val startHour: Int, val seconds: Long) {
    val nextHour get() = (startHour + 1) % 24
    val endHour get() = (startHour + 2) % 24
    val label get() = "%02d:00 - %02d:00%s".format(startHour,
        if (endHour == 0) 24 else endHour, if (endHour == 1) "（次日）" else "")
}

data class FocusInsights(
    val elapsedDays: Int,
    val activeDays: Int,
    val activePercent: Int?,
    val longSeconds: Long,
    val longSessionCount: Int,
    val longPercent: Int?,
    val longestSeconds: Long,
    val bestWindow: FocusWindow?,
    val modes: List<ModeFocus>
)

private fun percent(numerator: Long, denominator: Long): Int? =
    if (denominator > 0) (100.0 * numerator / denominator).roundToInt().coerceIn(0, 100) else null

/**
 * Analyze only the selected period's existing snapshot. All duration-based metrics
 * use the exact same clipped effective seconds as the main total, not wall time.
 * Manual records are included but labelled distinctly. No additional database reads.
 */
fun focusInsights(summary: StatisticsSummary, today: LocalDate = LocalDate.now(summary.range.zone)): FocusInsights {
    val elapsedUntil = minOf(summary.range.endExclusive, today.plusDays(1))
    val elapsedDays = ChronoUnit.DAYS.between(summary.range.start, elapsedUntil).toInt().coerceAtLeast(0)
    val activeDays = summary.days.count { it.date < elapsedUntil && it.totals.focusSeconds > 0 }
    val portions = summary.sessions.mapNotNull { session ->
        val seconds = session.focusSecondsBetween(summary.range.startMillis, summary.range.endMillis)
        if (seconds <= 0) null else {
            val mode = when {
                session.source == "MANUAL" -> FocusRecordMode.MANUAL
                session.type == 0 -> FocusRecordMode.POMODORO
                session.type == 1 -> FocusRecordMode.STOPWATCH
                else -> FocusRecordMode.OTHER
            }
            mode to seconds
        }
    }
    val long = portions.filter { it.second >= LONG_FOCUS_SECONDS }
    val longSeconds = long.sumOf { it.second }
    val modeBreakdown = portions.groupBy({ it.first }, { it.second }).map { (mode, durations) ->
        ModeFocus(mode, durations.sum(), durations.size)
    }.sortedBy { it.mode.ordinal }
    val hours = summary.hours.map { it.focusSeconds }
    // Aggregate clock-hour profiles across multiple days may wrap midnight. In a
    // single-day report 00:00 and 23:00 are not adjacent, so never sum those ends.
    // Stable earliest-start ties: iterate ascending hour and replace only on greater.
    var best: FocusWindow? = null
    if (hours.size == 24) {
        for (hour in 0..(if (summary.range.endExclusive == summary.range.start.plusDays(1)) 22 else 23)) {
            val seconds = hours[hour] + hours[(hour + 1) % 24]
            if (seconds > (best?.seconds ?: 0L)) best = FocusWindow(hour, seconds)
        }
    }
    return FocusInsights(elapsedDays, activeDays, percent(activeDays.toLong(), elapsedDays.toLong()),
        longSeconds, long.size, percent(longSeconds, summary.totals.focusSeconds),
        portions.maxOfOrNull { it.second } ?: 0L, best, modeBreakdown)
}


/** Read-only drill-down against the same computed and already filtered period snapshot. */
sealed interface StatisticsRecordScope {
    object All : StatisticsRecordScope
    object LongSessions : StatisticsRecordScope
    data class Task(val key: String?, val title: String) : StatisticsRecordScope
}

fun StatisticsSummary.recordsIn(scope: StatisticsRecordScope) = when (scope) {
    StatisticsRecordScope.All -> sessions
    StatisticsRecordScope.LongSessions -> sessions.filter {
        it.focusSecondsBetween(range.startMillis, range.endMillis) >= LONG_FOCUS_SECONDS
    }
    is StatisticsRecordScope.Task -> sessions.filter {
        statisticsTaskKey(it, recordTitles[it.id]) == scope.key
    }
}
