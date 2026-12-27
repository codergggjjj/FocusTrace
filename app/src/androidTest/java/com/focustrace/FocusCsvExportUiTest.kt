package com.focustrace

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.focustrace.data.local.entity.FocusSessionEntity
import com.focustrace.data.local.entity.StatisticsRecord
import com.focustrace.statistics.*
import com.focustrace.ui.components.LoadState
import com.focustrace.ui.statistics.StudyRecordsDialog
import com.focustrace.ui.theme.FocusTraceTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class FocusCsvExportUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun exportOnlyAvailableForCurrentNonemptyDialogScope() {
        val range = statisticsRange(LocalDate.of(2026, 1, 5), StatisticsPeriod.DAY, ZoneId.of("Asia/Shanghai"))
        val row = StatisticsRecord(FocusSessionEntity(id = 1, type = 1, startTime = range.startMillis,
            endTime = range.startMillis + 600_000L, plannedSeconds = 0, focusSeconds = 600, status = 4), emptyList())
        val loaded = summarizeStatistics(listOf(row), range)
        val state = mutableStateOf<LoadState<StatisticsSummary>>(LoadState.Loading)
        val scope = mutableStateOf<StatisticsRecordScope>(StatisticsRecordScope.All)
        val exporting = mutableStateOf(false)
        var selected: StatisticsSummary? = null
        compose.setContent {
            FocusTraceTheme {
                StudyRecordsDialog(state.value, onDismiss = {}, onRetry = {}, onAdd = {}, onEdit = {},
                    busy = false, onDelete = {}, scope = scope.value, exporting = exporting.value,
                    onExport = { selected = it }, onReport = {})
            }
        }
        val export = compose.onNodeWithTag("statistics-export-csv")
        export.assertIsNotEnabled()
        compose.runOnIdle { state.value = LoadState.Error("读取失败") }
        export.assertIsNotEnabled()
        compose.runOnIdle { state.value = LoadState.Ready(summarizeStatistics(emptyList(), range)) }
        export.assertIsNotEnabled()
        compose.runOnIdle { state.value = LoadState.Ready(loaded) }
        export.assertIsEnabled().performClick()
        compose.runOnIdle { assertSame(loaded, selected); scope.value = StatisticsRecordScope.LongSessions }
        export.assertIsNotEnabled()
        compose.runOnIdle { scope.value = StatisticsRecordScope.All; exporting.value = true }
        export.assertIsNotEnabled()
    }
}
