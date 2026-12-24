package com.focustrace.ui.statistics

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.focustrace.statistics.*
import com.focustrace.ui.components.*
import com.focustrace.ui.theme.LocalWarmJournal
import java.time.*

@Composable
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
fun StatisticsScreen(viewModel: StatisticsViewModel, wide: Boolean, onReport: (Long) -> Unit) {
    val warm = LocalWarmJournal.current
    val colors = MaterialTheme.colorScheme
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val selection by viewModel.selection.collectAsStateWithLifecycle()
    val heatmap by viewModel.heatmap.collectAsStateWithLifecycle()
    var showDate by rememberSaveable { mutableStateOf(false) }
    var showRecords by rememberSaveable { mutableStateOf(false) }
    var showDetails by rememberSaveable { mutableStateOf(false) }
    var showRules by rememberSaveable { mutableStateOf(false) }
    var editorOpen by rememberSaveable { mutableStateOf(false) }
    var editingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var deletingId by rememberSaveable { mutableStateOf<Long?>(null) }
    val tasks by viewModel.tasks.collectAsStateWithLifecycle()
    val selectedTitle by viewModel.selectedTitle.collectAsStateWithLifecycle()
    val busy by viewModel.saving.collectAsStateWithLifecycle()
    val editError by viewModel.editError.collectAsStateWithLifecycle()
    val overlapWarning by viewModel.manualOverlap.collectAsStateWithLifecycle()
    val taskList = (tasks as? LoadState.Ready)?.value.orEmpty()
    val listState = rememberLazyGridState()
    if (showDate) PeriodDateDialog(selection, onDismiss = { showDate = false }) {
        viewModel.selectDate(it); showDate = false
    }
    val summaryState: LoadState<StatisticsSummary> = when (val value = state) {
        LoadState.Loading -> LoadState.Loading
        is LoadState.Error -> value
        is LoadState.Ready -> LoadState.Ready(value.value.current)
    }
    if (showRecords) StudyRecordsDialog(summaryState, onDismiss = { showRecords = false }, onRetry = viewModel::retry,
        onAdd = { editingId = null; viewModel.clearEditError(); editorOpen = true },
        onEdit = { editingId = it; viewModel.clearEditError(); editorOpen = true },
        busy = busy, onDelete = { deletingId = it; viewModel.clearEditError() }) {
        showRecords = false; onReport(it)
    }
    val summary = (state as? LoadState.Ready)?.value?.current
    val editedRecord = summary?.sessions?.firstOrNull { it.id == editingId }
    summary?.sessions?.firstOrNull { it.id == deletingId }?.let { record ->
        DeleteFocusRecordDialog(record, busy, editError, onDismiss = { deletingId = null },
            onConfirm = { viewModel.deleteRecord(record.id) { deletingId = null } })
    }
    if (editorOpen && (editingId == null || editedRecord != null)) ManualRecordDialog(
        editedRecord, tasks, busy, editError,
        defaultDate = selection.range.start.takeIf { selection.period == StatisticsPeriod.DAY },
        overlapWarning = overlapWarning, onDismissOverlap = viewModel::clearManualOverlap,
        onDismiss = { editorOpen = false; viewModel.clearEditError() },
        onSave = { date, start, end, task, note, allowOverlap ->
            viewModel.saveManual(editingId, date, start, end, task, note, allowOverlap) { editorOpen = false }
        }, onDelete = { editingId?.let { viewModel.deleteManual(it) { editorOpen = false; editingId = null } } })
    if (showDetails && summary != null) FocusDetailsDialog(summary) { showDetails = false }
    if (showRules) AlertDialog(onDismissRequest = { showRules = false }, title = { Text("统计说明") },
        text = { Text("只有严格超过 5 分钟的已结束专注才会生成记录并计入统计。") },
        confirmButton = { TextButton(onClick = { showRules = false }) { Text("知道了") } })
    LazyVerticalGrid(columns = GridCells.Fixed(if (wide) 2 else 1),
        modifier = Modifier.fillMaxSize()
            .background(if (warm) colors.background else colors.secondaryContainer.copy(alpha = .42f))
            .testTag("statistics-list"), state = listState,
        contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        item(key = "header", contentType = "header", span = { GridItemSpan(maxLineSpan) }) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("统计", style = MaterialTheme.typography.headlineMedium)
                Box(Modifier.weight(1f).padding(start = 8.dp), contentAlignment = Alignment.CenterEnd) {
                    if (taskList.isNotEmpty() || selectedTitle != null) {
                        StatisticsTaskFilter(taskList, selectedTitle, viewModel::selectTask)
                    }
                }
                IconButton(onClick = { showRules = true }) { Icon(Icons.Outlined.Info, contentDescription = "统计说明") }
            }
        }
        item(key = "period", contentType = "period", span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val periodColors = if (warm) SegmentedButtonDefaults.colors(
                    activeContainerColor = colors.primaryContainer, activeContentColor = colors.onPrimaryContainer,
                    inactiveContainerColor = colors.surfaceVariant, inactiveContentColor = colors.onSurfaceVariant,
                    activeBorderColor = colors.outlineVariant, inactiveBorderColor = colors.outlineVariant
                ) else SegmentedButtonDefaults.colors(
                    activeContainerColor = colors.primaryContainer, activeContentColor = colors.onPrimaryContainer
                )
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    StatisticsPeriod.entries.forEachIndexed { index, period ->
                        SegmentedButton(selected = selection.period == period,
                            colors = periodColors,
                            shape = SegmentedButtonDefaults.itemShape(index, StatisticsPeriod.entries.size), icon = {},
                            onClick = { viewModel.choose(period) }) { Text(period.label) }
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { viewModel.shift(-1) }) {
                        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, "上一${selection.period.unit}")
                    }
                    val start = selection.range.start
                    val dateLabel = when (selection.period) {
                        StatisticsPeriod.DAY -> start.toString()
                        StatisticsPeriod.MONTH -> "${start.year} 年 ${start.monthValue} 月"
                        StatisticsPeriod.YEAR -> "${start.year} 年"
                        StatisticsPeriod.WEEK -> {
                            val end = selection.range.endExclusive.minusDays(1)
                            "${start.monthValue}/${start.dayOfMonth} - ${end.monthValue}/${end.dayOfMonth}"
                        }
                    }
                    TextButton(onClick = { showDate = true },
                        modifier = Modifier.weight(1f).testTag("statistics-range"),
                        colors = ButtonDefaults.textButtonColors(contentColor = colors.onSurface)) {
                        Text(dateLabel, style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.width(6.dp))
                        Icon(Icons.Outlined.DateRange, "选择${when (selection.period) {
                            StatisticsPeriod.MONTH -> "月份"
                            StatisticsPeriod.YEAR -> "年份"
                            else -> "日期"
                        }}", modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = { viewModel.shift(1) }, enabled = selection.canNext) {
                        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, "下一${selection.period.unit}")
                    }
                }
            }
        }
        when (val value = state) {
            LoadState.Loading -> item(key = "loading", span = { GridItemSpan(maxLineSpan) }) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            is LoadState.Error -> item(key = "error", span = { GridItemSpan(maxLineSpan) }) {
                Column { Text(value.message); TextButton(onClick = viewModel::retry) { Text("重试") } }
            }
            is LoadState.Ready -> {
                item(key = "overview", contentType = "overview", span = { GridItemSpan(maxLineSpan) }) {
                    StudyOverview(value.value.current, value.value.previousFocusSeconds,
                        onRecords = { showRecords = true }, onDetails = { showDetails = true }, period = selection.period)
                }
                if (selection.period == StatisticsPeriod.WEEK || selection.period == StatisticsPeriod.YEAR) {
                    trendItem(value.value.current, selection.period, wide)
                }
                item(key = "distribution", contentType = "distribution") { TaskDistribution(value.value.current) }
                item(key = "rhythm", contentType = "rhythm", span = { GridItemSpan(maxLineSpan) }) {
                    FocusRhythm(value.value.current)
                }
                item(key = "heatmap", contentType = "heatmap", span = { GridItemSpan(maxLineSpan) }) {
                    val calendar = if (selection.period == StatisticsPeriod.MONTH) {
                        if (value.value.current.range == selection.range) LoadState.Ready(value.value.current)
                        else LoadState.Loading
                    } else heatmap
                    when (calendar) {
                        is LoadState.Ready -> FocusHeatmap(
                            summary = calendar.value,
                            selectedDate = selection.range.start.takeIf { selection.period == StatisticsPeriod.DAY },
                            wide = wide,
                            onSelectDay = viewModel::viewDay)
                        is LoadState.Error -> TextButton(onClick = viewModel::retry) { Text("热力图加载失败，点击重试") }
                        LoadState.Loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
                item(key = "records", contentType = "records") {
                    RecentRecordsSection(value.value.current,
                        onAdd = { editingId = null; viewModel.clearEditError(); editorOpen = true },
                        onAll = { showRecords = true },
                        onEdit = { editingId = it; viewModel.clearEditError(); editorOpen = true },
                        onReport = onReport)
                }
                item(key = "current", contentType = "current", span = { GridItemSpan(maxLineSpan) }) {
                    TextButton(onClick = viewModel::current, modifier = Modifier.fillMaxWidth()) { Text("回到当前${selection.period.unit}") }
                }
            }
        }
    }
}

private fun LazyGridScope.trendItem(summary: StatisticsSummary, period: StatisticsPeriod, wide: Boolean) {
    item(key = "chart", contentType = "chart", span = { GridItemSpan(maxLineSpan) }) {
        StudyTrend(summary, period, wide)
    }
}

@Composable
private fun StatisticsTaskFilter(tasks: List<com.focustrace.data.local.entity.TaskEntity>, selectedTitle: String?,
    onSelect: (String?) -> Unit) {
    val filters = remember(tasks) { tasks.distinctBy { it.title.trim() } }
    var open by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { open = true }, modifier = Modifier.widthIn(max = 176.dp).testTag("statistics-filter-menu")) {
        Text(selectedTitle ?: "全部待办", Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Icon(Icons.Outlined.ArrowDropDown, "筛选待办", modifier = Modifier.size(20.dp))
    }
    if (open) AlertDialog(onDismissRequest = { open = false }, title = { Text("筛选待办") }, text = {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 340.dp)) {
            item(key = "all") {
                FilterChoice("全部待办", selectedTitle == null, "statistics-filter-all") { onSelect(null); open = false }
            }
            items(filters, key = { it.id }) { task ->
                val title = task.title.trim()
                FilterChoice(title, selectedTitle == title, "statistics-filter-${task.id}") { onSelect(title); open = false }
            }
        }
    }, confirmButton = { TextButton(onClick = { open = false }) { Text("关闭") } })
}

@Composable
private fun FilterChoice(label: String, isSelected: Boolean, tag: String, onSelect: () -> Unit) {
    TextButton(onClick = onSelect, modifier = Modifier.fillMaxWidth().testTag(tag).semantics { selected = isSelected }) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        RadioButton(selected = isSelected, onClick = null)
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun PeriodDateDialog(selection: StatisticsSelection, onDismiss: () -> Unit, onConfirm: (LocalDate) -> Unit) {
    val month = selection.period == StatisticsPeriod.MONTH
    val year = selection.period == StatisticsPeriod.YEAR
    var manual by rememberSaveable { mutableStateOf(false) }
    val configuration = LocalConfiguration.current
    // The calendar has a minimum width; use the existing text form on compact displays.
    val compact = configuration.screenWidthDp < 360 || configuration.screenHeightDp < 600 || configuration.fontScale > 1.2f
    if (!month && !year && !manual && !compact) {
        val today = LocalDate.now()
        val picker = rememberDatePickerState(
            initialSelectedDateMillis = selection.range.start.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            selectableDates = remember(today) { object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) =
                    Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate() <= today
                override fun isSelectableYear(year: Int) = year <= today.year
            } })
        DatePickerDialog(onDismissRequest = onDismiss,
            confirmButton = { Button(enabled = picker.selectedDateMillis != null, onClick = {
                picker.selectedDateMillis?.let { onConfirm(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
            }) { Text("查看") } },
            dismissButton = {
                Row {
                    TextButton(onClick = { manual = true }) { Text("输入日期") }
                    TextButton(onClick = onDismiss) { Text("取消") }
                }
            }) {
            DatePicker(state = picker, modifier = Modifier.weight(1f, fill = false),
                title = { Text("选择日期", Modifier.padding(start = 24.dp, top = 16.dp)) })
        }
        return
    }
    var input by rememberSaveable { mutableStateOf(when {
        year -> selection.range.start.year.toString()
        month -> YearMonth.from(selection.range.start).toString()
        else -> selection.range.start.toString()
    }) }
    val date = runCatching { when {
        year -> LocalDate.of(input.trim().toInt(), 1, 1)
        month -> YearMonth.parse(input.trim()).atDay(1)
        else -> LocalDate.parse(input.trim())
    } }.getOrNull()
    val valid = date != null && date <= LocalDate.now()
    AlertDialog(onDismissRequest = onDismiss, title = { Text(when { year -> "选择年份"; month -> "选择月份"; else -> "选择日期" }) },
        text = {
            OutlinedTextField(value = input, onValueChange = { input = it.take(10) }, singleLine = true,
                label = { Text(when { year -> "年份（yyyy）"; month -> "月份（yyyy-MM）"; else -> "日期（yyyy-MM-dd）" }) },
                isError = !valid, supportingText = { Text(when {
                    year -> "例如 2026，不可选择未来年份"
                    month -> "例如 2026-09，不可选择未来月份"
                    else -> "例如 2026-09-15，不可选择未来日期"
                }) })
        },
        confirmButton = { TextButton(enabled = valid, onClick = { date?.let(onConfirm) }) { Text("查看") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
}
