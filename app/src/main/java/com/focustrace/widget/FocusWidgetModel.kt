package com.focustrace.widget

import com.focustrace.statistics.LearningGoalProgress
import com.focustrace.statistics.StatisticsRange
import com.focustrace.ui.components.compactFocusDuration
import kotlinx.coroutines.ExperimentalCoroutinesApi
import java.io.IOException
import android.database.sqlite.SQLiteCantOpenDatabaseException
import android.database.sqlite.SQLiteDatabaseLockedException
import android.database.sqlite.SQLiteDiskIOException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest

internal data class FocusWidgetModel(
    val range: StatisticsRange, val completedSeconds: Long, val targetMinutes: Int, val timerStatus: Int?
) {
    val dateLabel get() = "${range.start.monthValue}月${range.start.dayOfMonth}日 · 专注"
    val duration get() = compactFocusDuration(completedSeconds)
    private val goal get() = LearningGoalProgress(targetMinutes.coerceAtLeast(0), completedSeconds.coerceAtLeast(0))
    val goalEnabled get() = goal.enabled
    val goalPercent get() = goal.percent
    val goalLabel get() = when {
        !goal.enabled -> "未设学习目标"
        goal.reached -> "目标已达成 · ${compactFocusDuration(goal.targetSeconds)}"
        else -> "目标 ${compactFocusDuration(goal.targetSeconds)} · ${goal.percent}%"
    }
    val statusLabel get() = when (timerStatus) {
        1 -> "专注中 · 打开专迹"
        2 -> "已暂停 · 打开专迹"
        3 -> "休息中 · 打开专迹"
        else -> "打开专迹"
    }
}

/** Only actual date or zone changes replace the Room observation; goal and status changes do not. */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun focusWidgetModels(
    ranges: Flow<StatisticsRange>, focusSeconds: (StatisticsRange) -> Flow<Long>,
    dailyGoals: Flow<Int>, timerStatus: Flow<Int?>
): Flow<FocusWidgetModel> = ranges.distinctUntilChanged().flatMapLatest { range ->
    combine(focusSeconds(range).distinctUntilChanged(), dailyGoals.distinctUntilChanged(),
        timerStatus.distinctUntilChanged()) { seconds, goal, status ->
        FocusWidgetModel(range, seconds, goal, status)
    }
}.distinctUntilChanged()

/** Retry transient reads only, at most twice, then report failure to the provider. */
internal fun <T> Flow<T>.retryWidgetReads(onRetry: () -> Unit = {}): Flow<T> = retryWhen { cause, attempt ->
    val recoverable = cause is IOException || cause is SQLiteDatabaseLockedException ||
        cause is SQLiteDiskIOException || cause is SQLiteCantOpenDatabaseException
    if (!recoverable || attempt >= 2L) false
    else {
        onRetry()
        delay(if (attempt == 0L) 250L else 750L)
        true
    }
}
