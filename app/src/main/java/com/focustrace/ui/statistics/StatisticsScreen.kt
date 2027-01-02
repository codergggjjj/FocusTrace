package com.focustrace.ui.statistics

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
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
import com.focustrace.ui.theme.LocalSoftBlue
import com.focustrace.ui.theme.LocalTraceLayout
import java.time.*

@Composable
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
fun StatisticsScreen(viewModel: StatisticsViewModel, wide: Boolean, onReport: (Long) -> Unit) {
    val warm = LocalWarmJournal.current
    val layout = LocalTraceLayout.current
    val colors = MaterialTheme.colorScheme
    val request by viewModel.dashboardRequest.collectAsStateWithLifecycle()
    val frame by viewModel.dashboardFrame.collectAsStateWithLifecycle()
    val selection = request.selection
    val choice by viewModel.chosenTask.collectAsStateWithLifecycle()
    val interactive = frame?.isCurrent(request) == true && request.filter == choice.filter
    val displayed = frame?.displayed?.selection ?: selection
    val cachedDashboard = frame?.value
    val currentDashboard = cachedDashboard.takeIf { interactive }
    val calendarOverride by viewModel.calendarMonthOverride.collectAsStateWithLifecycle()
    val calendarMonth = viewModel.calendarMonth(selection, calendarOverride)
    val heatmapRequest = viewModel.heatmapQuery(request, calendarOverride)
    val heatmapFrame by viewModel.heatmapFrame.collectAsStateWithLifecycle()
    val heatmap = heatmapFrame.state.takeIf { heatmapFrame.request == heatmapRequest } ?: LoadState.Loading
    val queryError = frame?.error.takeIf { frame?.requested == request }
    val loading = !interactive && queryError == null
    var showDate by rememberSaveable { mutableStateOf(false) }
    var showRecords by rememberSaveable { mutableStateOf(false) }
    var recordMode by rememberSaveable { mutableStateOf("ALL") }
    var recordTaskKey by rememberSaveable { mutableStateOf<String?>(null) }
    var recordTaskTitle by rememberSaveable { mutableStateOf("") }
    fun openRecords(scope: StatisticsRecordScope) {
        if (!interactive) return
        viewModel.cancelCsvPreparation()
        viewModel.clearCsvMessage()
        recordMode = when (scope) {
            StatisticsRecordScope.All -> "ALL"
            StatisticsRecordScope.LongSessions -> "LONG"
            is StatisticsRecordScope.Task -> "TASK"
        }
        recordTaskKey = (scope as? StatisticsRecordScope.Task)?.key
        recordTaskTitle = (scope as? StatisticsRecordScope.Task)?.title.orEmpty()
        showRecords = true
    }
    val recordScope = when (recordMode) {
        "LONG" -> StatisticsRecordScope.LongSessions
        "TASK" -> StatisticsRecordScope.Task(recordTaskKey, recordTaskTitle)
        else -> StatisticsRecordScope.All
    }
    var showDetails by rememberSaveable { mutableStateOf(false) }
    var showRules by rememberSaveable { mutableStateOf(false) }
    var editorOpen by rememberSaveable { mutableStateOf(false) }
    var editingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var deletingId by rememberSaveable { mutableStateOf<Long?>(null) }
    val tasks by viewModel.tasks.collectAsStateWithLifecycle()
    val selectedTitle = choice.title
    val busy by viewModel.saving.collectAsStateWithLifecycle()
    val editError by viewModel.editError.collectAsStateWithLifecycle()
    val overlapWarning by viewModel.manualOverlap.collectAsStateWithLifecycle()
    val csvExporting by viewModel.csvExporting.collectAsStateWithLifecycle()
    val csvMessage by viewModel.csvMessage.collectAsStateWithLifecycle()
    val csvTicket by viewModel.csvPickerTicket.collectAsStateWithLifecycle()
    val resolver = LocalContext.current.applicationContext.contentResolver
    val csvCreator = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        viewModel.completeCsvExport(uri) { resolver.openOutputStream(it, "wt") }
    }
    LaunchedEffect(csvTicket) {
        val filename = csvTicket?.let(viewModel::consumeCsvPickerTicket) ?: return@LaunchedEffect
        try { csvCreator.launch(filename) }
        catch (_: android.content.ActivityNotFoundException) { viewModel.csvPickerUnavailable() }
        catch (_: IllegalStateException) { viewModel.csvPickerUnavailable() }
    }
    val taskList = (tasks as? LoadState.Ready)?.value.orEmpty()
    val listState = rememberLazyGridState()
    if (showDate) PeriodDateDialog(selection, onDismiss = { showDate = false }) {
        viewModel.selectDate(it); showDate = false
    }
    val summaryState: LoadState<StatisticsSummary> = when {
        currentDashboard != null -> LoadState.Ready(currentDashboard.current)
        queryError != null -> LoadState.Error(queryError)
        else -> LoadState.Loading
    }
    if (showRecords) StudyRecordsDialog(summaryState, onDismiss = {
        viewModel.cancelCsvPreparation()
        showRecords = false
    }, onRetry = viewModel::retry,
        onAdd = { editingId = null; viewModel.clearEditError(); editorOpen = true },
        onEdit = { editingId = it; viewModel.clearEditError(); editorOpen = true },
        busy = busy, onDelete = { deletingId = it; viewModel.clearEditError() },
        scope = recordScope, onClearScope = { openRecords(StatisticsRecordScope.All) },
        exporting = csvExporting, exportMessage = csvMessage,
        onExport = { summary -> viewModel.prepareCsvExport(summary, recordScope) }) {
        viewModel.cancelCsvPreparation()
        showRecords = false; onReport(it)
    }
    val dashboard = currentDashboard
    val summary = dashboard?.current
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
        onSave = { date, start, end, task, note, allowOverlap, clearAssociation ->
            viewModel.saveManual(editingId, date, start, end, task, note, allowOverlap, clearAssociation) { editorOpen = false }
        }, onDelete = { editingId?.let { viewModel.deleteManual(it) { editorOpen = false; editingId = null } } })
    if (showDetails && dashboard != null) FocusDetailsDialog(dashboard.current, dashboard.insights,
        onLongRecords = { showDetails = false; openRecords(StatisticsRecordScope.LongSessions) }) { showDetails = false }
    if (showRules) AlertDialog(onDismissRequest = { showRules = false }, title = { Text("统计说明") },
        text = { Text("只有严格超过 5 分钟的已结束专注才会生成记录并计入统计。") },
        confirmButton = { TextButton(onClick = { showRules = false }) { Text("知道了") } })
    LazyVerticalGrid(columns = GridCells.Fixed(if (wide) 2 else 1),
        modifier = Modifier.fillMaxSize()
            .background(when {
                LocalSoftBlue.current -> Color.Transparent
                warm -> colors.background
                else -> colors.background
            })
            .testTag("statistics-list"), state = listState,
        contentPadding = PaddingValues(start = layout.pagePadding, top = 8.dp, end = layout.pagePadding, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(layout.sectionGap.coerceAtMost(12.dp)), horizontalArrangement = Arrangement.spacedBy(layout.sectionGap)) {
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
                            modifier = Modifier.testTag("statistics-period-${period.name}"),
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
        if (loading || queryError != null) item(key = "switch-status", span = { GridItemSpan(maxLineSpan) }) {
            if (queryError != null) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(if (cachedDashboard != null) "读取失败 · 下方为上一范围数据" else "读取失败 · $queryError", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                    color = colors.error)
                TextButton(onClick = viewModel::retry) { Text("重试") }
            } else Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp).testTag("statistics-switch-progress"))
                if (cachedDashboard != null) Text("正在切换 · 下方为上一范围数据",
                    style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
        }
        if (cachedDashboard == null && loading) item(key = "overview-placeholder", span = { GridItemSpan(maxLineSpan) }) {
            TraceSurface { Box(Modifier.fillMaxWidth().height(160.dp)) }
        }
        cachedDashboard?.let { value ->
            item(key = "overview", contentType = "overview", span = { GridItemSpan(maxLineSpan) }) {
                StatisticsPane(interactive) {
                    StudyOverview(value.current, value.previousFocusSeconds,
                        onRecords = { openRecords(StatisticsRecordScope.All) }, onDetails = { if (interactive) showDetails = true },
                        period = displayed.period, insights = value.insights)
                }
            }
            if (displayed.period == StatisticsPeriod.WEEK || displayed.period == StatisticsPeriod.YEAR) {
                trendItem(value.current, displayed.period, wide, interactive)
            }
            item(key = "distribution", contentType = "distribution") {
                StatisticsPane(interactive) {
                    TaskDistribution(value.current, frame?.displayed ?: displayed) { item ->
                        openRecords(StatisticsRecordScope.Task(item.statisticsKey, item.title))
                    }
                }
            }
            item(key = "rhythm", contentType = "rhythm", span = { GridItemSpan(maxLineSpan) }) {
                StatisticsPane(interactive) { FocusRhythm(value.current) }
            }
            item(key = "heatmap", contentType = "calendar-timeline", span = { GridItemSpan(maxLineSpan) }) {
                val calendar = if (heatmapRequest == null) currentDashboard?.current?.let { LoadState.Ready(it) } ?: LoadState.Loading else heatmap
                StatisticsPane(interactive) {
                    FocusCalendarTimeline(
                        calendar = calendar, summary = value.current,
                        month = calendarMonth,
                        canNextMonth = calendarMonth < YearMonth.from(selection.today),
                        onShiftMonth = viewModel::shiftCalendarMonth,
                        selectedDate = displayed.range.start.takeIf { displayed.period == StatisticsPeriod.DAY },
                        wide = wide, onSelectDay = { if (interactive) viewModel.viewDay(it) }, onRetry = viewModel::retry,
                        onAdd = { if (interactive) { editingId = null; viewModel.clearEditError(); editorOpen = true } },
                        onAll = { openRecords(StatisticsRecordScope.All) },
                        onEdit = { if (interactive) { editingId = it; viewModel.clearEditError(); editorOpen = true } },
                        onReport = { if (interactive) onReport(it) }
                    )
                }
            }
            item(key = "current", contentType = "current", span = { GridItemSpan(maxLineSpan) }) {
                TextButton(onClick = viewModel::current, modifier = Modifier.fillMaxWidth()) { Text("回到当前${selection.period.unit}") }
            }
        }
    }
}

private fun LazyGridScope.trendItem(summary: StatisticsSummary, period: StatisticsPeriod, wide: Boolean, interactive: Boolean) {
    item(key = "chart", contentType = "chart", span = { GridItemSpan(maxLineSpan) }) {
        StatisticsPane(interactive) { StudyTrend(summary, period, wide) }
    }
}

/** Old-range cards stay laid out, but cannot receive clicks or accessibility actions. */
@Composable
private fun StatisticsPane(interactive: Boolean, content: @Composable () -> Unit) {
    val opacity by animateFloatAsState(if (interactive) 1f else .40f,
        animationSpec = if (interactive) tween(160) else snap(), label = "statistics-frame")
    val pending = if (interactive) Modifier else Modifier.clearAndSetSemantics { }
        .pointerInput(Unit) {
            awaitEachGesture {
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    event.changes.forEach { it.consume() }
                } while (event.changes.any { it.pressed })
            }
        }
    Box(Modifier.fillMaxWidth().then(pending).graphicsLayer { alpha = opacity }) { content() }
}

@Composable
private fun StatisticsTaskFilter(tasks: List<com.focustrace.data.local.entity.TaskEntity>, selectedTitle: String?,
    onSelect: (com.focustrace.data.local.entity.TaskEntity?) -> Unit) {
    val filters = remember(tasks) {
        tasks.groupBy { it.taskGroupId ?: it.title.trim().lowercase(java.util.Locale.ROOT) }
            .values.map { group -> group.minBy { it.id } }
    }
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
                FilterChoice(title, selectedTitle.equals(title, ignoreCase = true), "statistics-filter-${task.id}") { onSelect(task); open = false }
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
