package com.focustrace.ui.todo

import com.focustrace.focus.FocusStatus
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.CheckCircleOutline
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.focustrace.data.local.entity.TaskEntity
import com.focustrace.ui.components.*
import com.focustrace.ui.theme.LocalWarmJournal
import com.focustrace.ui.theme.LocalSoftBlue

private val TodoPagePadding = 20.dp
private val TodoCardSpacing = 10.dp
private val TodoCardRadius = 20.dp
private val WarmTodoCanvas = Color(0xFFFAF7F2)
private val WarmTaskBorder = Color(0xFFE8E2D9)
private val WarmTaskPaper = Brush.linearGradient(listOf(Color.White, Color(0xFFFDFBF7)))
private val WarmTaskPlay = Brush.linearGradient(listOf(Color(0xFFD97706), Color(0xFFB45309)))
private val WarmTaskAccent = listOf(Color(0xFF2D6A4F), Color(0xFF40916C), Color(0xFFD97706))

private enum class TodoFilter { PENDING, COMPLETED }

@Composable
fun TodoScreen(viewModel: TodoViewModel, wide: Boolean, onReport: (Long) -> Unit, onStudy: (Long) -> Unit, onStarted: () -> Unit) {
    val warm = LocalWarmJournal.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val overlapWarning by viewModel.manualOverlap.collectAsStateWithLifecycle()
    val learningGoals by viewModel.learningGoals.collectAsStateWithLifecycle()
    var editingGoals by rememberSaveable { mutableStateOf(false) }
    var editingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var editorOpen by rememberSaveable { mutableStateOf(false) }
    var deletingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var recordTaskId by rememberSaveable { mutableStateOf<Long?>(null) }
    var filter by rememberSaveable { mutableStateOf(TodoFilter.PENDING) }
    var sorting by rememberSaveable { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val goalsVisible by remember { derivedStateOf { listState.layoutInfo.visibleItemsInfo.any { it.key == "learning-goals" } } }
    val expandedFab by remember { derivedStateOf { listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset < 80 } }
    val readyData = (state as? LoadState.Ready)?.value
    var manageRepeats by rememberSaveable { mutableStateOf(false) }
    val completedTasks = remember(readyData?.tasks) { readyData?.tasks.orEmpty().filter { it.completed } }
    val visibleTasks = if (filter == TodoFilter.PENDING) readyData?.pending.orEmpty() else completedTasks
    val repeats = remember(readyData?.tasks, readyData?.pending) {
        val visibleIds = readyData?.pending.orEmpty().mapTo(hashSetOf()) { it.id }
        readyData?.tasks.orEmpty().filter {
            it.repeatType != "NONE" || (it.repeatDate != null && !it.completed && it.id !in visibleIds)
        }.sortedBy { it.repeatParentId != null }
    }
    val openNewTask = remember(busy) { { if (!busy) { editingId = null; editorOpen = true } } }
    val onEditTask = remember { { id: Long -> editingId = id; editorOpen = true } }
    val onToggleTask = remember(viewModel) { { task: TaskEntity -> viewModel.toggle(task) } }
    val onStartTask = remember(viewModel, onStarted) { { id: Long -> viewModel.start(id, onStarted) } }
    val pageColor = when {
        LocalSoftBlue.current -> Color.Transparent
        warm -> WarmTodoCanvas
        else -> MaterialTheme.colorScheme.background
    }
    val onEditGoals: () -> Unit = {
        viewModel.clearError()
        editingGoals = true
    }

    Row(Modifier.fillMaxSize().background(pageColor)) {
        Scaffold(modifier = Modifier.weight(1f), containerColor = pageColor,
            contentColor = MaterialTheme.colorScheme.onBackground,
            contentWindowInsets = WindowInsets(0, 0, 0, 0), floatingActionButton = {
            ExtendedFloatingActionButton(onClick = openNewTask, expanded = expandedFab,
                containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = if (warm) CircleShape else FloatingActionButtonDefaults.extendedFabShape,
                icon = { Icon(Icons.Outlined.Add, contentDescription = "创建待办") }, text = { Text("新建待办") })
        }) { padding ->
            LazyColumn(state = listState,
                modifier = Modifier.fillMaxSize().padding(padding).testTag("todo-list"),
                contentPadding = PaddingValues(start = TodoPagePadding, end = TodoPagePadding, top = 8.dp, bottom = 112.dp),
                verticalArrangement = Arrangement.spacedBy(TodoCardSpacing)) {
                item(key = "header", contentType = "header") {
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("待办", Modifier.weight(1f), style = if (warm) MaterialTheme.typography.headlineLarge
                        else MaterialTheme.typography.headlineMedium)
                        if (repeats.isNotEmpty()) IconButton(onClick = { manageRepeats = true }) {
                            Icon(Icons.Outlined.Repeat, contentDescription = "管理重复待办")
                        }
                        readyData?.reportId?.let { id ->
                            TextButton(onClick = { onReport(id) }) {
                                Icon(Icons.Outlined.BarChart, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("专注报告")
                            }
                        }
                    }
                }
                when (val current = state) {
                    LoadState.Loading -> item(key = "loading") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                    is LoadState.Error -> item(key = "error") { Text(current.message, color = MaterialTheme.colorScheme.error) }
                    is LoadState.Ready -> {
                        val data = current.value
                        val completed = completedTasks.size
                        val pending = data.pending.size
                        if (!wide) item(key = "learning-goals", contentType = "summary") {
                            HomeLearningGoals(learningGoals, data.todayFocusSeconds, goalsVisible,
                                onEdit = onEditGoals, claimCelebration = viewModel::claimGoalCelebration)
                        }
                        data.activeSession?.let { session ->
                            item(key = "active", contentType = "summary") {
                                FilledTonalButton(onClick = onStarted, modifier = Modifier.fillMaxWidth()) {
                                    Icon(Icons.Outlined.Timer, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text("返回计时 · ${session.taskTitleSnapshot ?: "自由专注"}", maxLines = 1,
                                        overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                        item(key = "filters", contentType = "filters") {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                TodoFilters(filter, pending, completed, Modifier.weight(1f)) { filter = it }
                                if (filter == TodoFilter.PENDING && pending > 1) IconButton(
                                    onClick = { sorting = true }, enabled = !busy, modifier = Modifier.testTag("todo-sort")) {
                                    Icon(Icons.Outlined.SwapVert, contentDescription = "调整待办顺序",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        if (visibleTasks.isEmpty()) item(key = "empty-${filter.name}", contentType = "empty") {
                            TodoEmptyState(filter, pending == 0 && completed == 0, openNewTask)
                        }
                        items(visibleTasks, key = { it.id }, contentType = { "task" }) { task ->
                            TaskCard(task = task, todaySessions = data.todayTaskSessions[task.id] ?: 0,
                                sessionStatus = data.activeSession?.takeIf { it.taskId == task.id }?.status, busy = busy,
                                onEdit = onEditTask, onToggle = onToggleTask, onStart = onStartTask)
                        }
                    }
                }
            }
        }

        if (wide && readyData != null) {
            Column(Modifier.weight(.75f).fillMaxHeight().verticalScroll(rememberScrollState())
                .padding(top = 16.dp, end = TodoPagePadding, bottom = TodoPagePadding)) {
                HomeLearningGoals(learningGoals, readyData.todayFocusSeconds, visible = true,
                    onEdit = onEditGoals, claimCelebration = viewModel::claimGoalCelebration)
            }
        }
    }

    val data = readyData
    if (data != null) {
        if (manageRepeats) AlertDialog(
            onDismissRequest = { manageRepeats = false },
            title = { Text("管理重复待办") },
            text = {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(repeats, key = { it.id }) { task ->
                        ListItem(
                            headlineContent = { Text(task.title) },
                            supportingContent = {
                                Text(task.repeatDate?.let { "未完成 · $it" }
                                    ?: "重复规则 · ${com.focustrace.data.repository.TaskRepeat.label(task.repeatType)} · #${task.id}")
                            },
                            modifier = Modifier.clickable(enabled = !busy) {
                                manageRepeats = false
                                onEditTask(task.id)
                            }
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { manageRepeats = false }) { Text("关闭") } }
        )
        if (sorting) TaskOrderDialog(data.pending, busy,
            onMove = viewModel::movePending, onDismiss = { sorting = false })
        if (editorOpen) {
            val original = data.tasks.firstOrNull { it.id == editingId }
            TaskEditScreen(original, busy, data.defaultMinutes,
                onAddRecord = { recordTaskId = original?.id },
                onStudy = { original?.id?.let(onStudy) },
                onDelete = { deletingId = original?.id },
                onDismiss = { editorOpen = false },
                onSave = { title, minutes, timerType, repeatType, goal ->
                    viewModel.save(original, title, minutes, timerType, repeatType, goal) { editorOpen = false }
                })
        }
        recordTaskId?.let { taskId ->
            com.focustrace.ui.statistics.ManualRecordDialog(
                record = null, tasks = LoadState.Ready(data.tasks), busy = busy, error = null,
                defaultTaskId = taskId, overlapWarning = overlapWarning,
                onDismissOverlap = viewModel::clearManualOverlap,
                onDismiss = { recordTaskId = null; viewModel.clearError() },
                onSave = { date, start, end, selectedTask, note, allowOverlap ->
                    viewModel.addManual(date, start, end, selectedTask, note, allowOverlap) { recordTaskId = null }
                }, onDelete = {})
        }
        data.tasks.firstOrNull { it.id == deletingId }?.let { task ->
            AlertDialog(onDismissRequest = { if (!busy) deletingId = null }, title = { Text("删除待办？") },
                text = { Text("将删除“${task.title}”，已有专注记录会保留。") },
                confirmButton = { TextButton(enabled = !busy,
                    onClick = { viewModel.delete(task) { deletingId = null; editorOpen = false; editingId = null } },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("确认删除") } },
                dismissButton = { TextButton(enabled = !busy, onClick = { deletingId = null }) { Text("取消") } })
        }
    }
    if (editingGoals) (learningGoals as? LoadState.Ready)?.value?.let { goals ->
        LearningGoalsEditor(goals.daily.targetMinutes, goals.weekly.targetMinutes, busy, error,
            onDismiss = { editingGoals = false; viewModel.clearError() },
            onSave = { daily, weekly -> viewModel.saveLearningGoals(daily, weekly) { editingGoals = false } })
    }
    if (!editingGoals) error?.let { message ->
        AlertDialog(onDismissRequest = viewModel::clearError, title = { Text("操作未完成") }, text = { Text(message) },
            confirmButton = { TextButton(onClick = viewModel::clearError) { Text("知道了") } })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TodoFilters(selected: TodoFilter, pending: Int, completed: Int, modifier: Modifier = Modifier, onSelect: (TodoFilter) -> Unit) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TraceFilterChip(selected = selected == TodoFilter.PENDING, onClick = { onSelect(TodoFilter.PENDING) },
            modifier = Modifier.testTag("todo-filter-pending")) { Text("待完成 $pending") }
        TraceFilterChip(selected = selected == TodoFilter.COMPLETED, onClick = { onSelect(TodoFilter.COMPLETED) },
            modifier = Modifier.testTag("todo-filter-completed")) { Text("已完成 $completed") }
    }
}

@Composable
private fun TodoEmptyState(filter: TodoFilter, noTasks: Boolean, onAdd: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Outlined.CheckCircleOutline, contentDescription = null,
            tint = MaterialTheme.colorScheme.primary.copy(alpha = .72f), modifier = Modifier.size(32.dp))
        Text(when {
            noTasks -> "今天还没有待办"
            filter == TodoFilter.PENDING -> "今天的待办都完成了"
            else -> "还没有已完成的待办"
        }, style = MaterialTheme.typography.titleMedium)
        Text(if (filter == TodoFilter.COMPLETED) "完成任务后会显示在这里" else "添加一个任务，开始今天的专注吧",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (filter == TodoFilter.PENDING) TextButton(onClick = onAdd) { Text("新建待办") }
    }
}

/** Stable callbacks and lazy keys preserve skipping for unchanged task rows. */
@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun TaskCard(task: TaskEntity, todaySessions: Int, sessionStatus: Int?, busy: Boolean,
    onEdit: (Long) -> Unit, onToggle: (TaskEntity) -> Unit, onStart: (Long) -> Unit) {
    val warm = LocalWarmJournal.current
    val colors = MaterialTheme.colorScheme
    val statusLabel = when (sessionStatus) {
        FocusStatus.FOCUSING.code -> "专注中"
        FocusStatus.PAUSED.code -> "已暂停"
        FocusStatus.RESTING.code -> "休息中"
        else -> null
    }
    val cardColor = when {
        warm -> Color.Transparent
        task.completed -> colors.surface.copy(alpha = .72f)
        else -> colors.surface
    }
    Card(Modifier.fillMaxWidth().clickable(enabled = !busy, onClickLabel = "编辑待办") { onEdit(task.id) },
        shape = RoundedCornerShape(if (warm) 16.dp else TodoCardRadius),
        colors = CardDefaults.cardColors(containerColor = cardColor),
        border = BorderStroke(1.dp, if (warm) WarmTaskBorder else colors.outlineVariant.copy(alpha = .72f)),
        elevation = CardDefaults.cardElevation(defaultElevation = if (warm) 1.dp else 0.dp)) {
        val paper = if (warm) Modifier.warmTaskPaper(task.completed) else Modifier
        Row(paper.padding(horizontal = if (warm) 12.dp else 10.dp, vertical = if (warm) 12.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Checkbox(modifier = Modifier.testTag("complete-task-${task.id}"), checked = task.completed,
                onCheckedChange = { onToggle(task) }, enabled = !busy)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(task.title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    textDecoration = if (task.completed) TextDecoration.LineThrough else null,
                    color = if (task.completed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
                if (task.repeatType != "NONE" || task.repeatDate != null) Text(
                    if (task.repeatType != "NONE") com.focustrace.data.repository.TaskRepeat.label(task.repeatType)
                    else "重复待办 · ${task.repeatDate}", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary)
                val mode = if (task.timerType == 1) "正向计时" else "番茄钟 · ${task.targetMinutes} 分钟"
                val progress = when {
                    task.completed -> "已完成"
                    statusLabel != null -> statusLabel
                    todaySessions > 0 -> "今日专注 $todaySessions 次"
                    else -> "尚未开始"
                }
                if (warm) FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val timer = if (task.timerType == 1) "正向计时" else "番茄钟"
                    TaskMeta(timer, Color(0xFFFFFBEB), colors.onSecondaryContainer, Color(0xFFFDE68A))
                    if (task.timerType == 0) TaskMeta("${task.targetMinutes} 分钟",
                        Color(0xFFF5F1EA), colors.onSurfaceVariant, WarmTaskBorder)
                    TaskMeta(progress, Color(0xFFECFDF5), colors.onTertiaryContainer, Color(0xFFB7E9D2))
                } else Text(if (statusLabel != null && !task.completed) "$progress · $mode" else "$mode · $progress",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (statusLabel != null && !task.completed) colors.primary else colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (!task.completed) {
                if (statusLabel != null) FilledTonalIconButton(onClick = { onStart(task.id) }, enabled = !busy,
                    modifier = Modifier.size(44.dp).testTag("start-task-${task.id}")) {
                    Icon(Icons.Outlined.Timer, contentDescription = "返回计时：${task.title}，$statusLabel")
                } else {
                    val shape = if (warm) RoundedCornerShape(16.dp) else CircleShape
                    val accent = if (warm && !busy) Modifier.clip(shape).background(WarmTaskPlay) else Modifier
                    FilledIconButton(onClick = { onStart(task.id) }, enabled = !busy, shape = shape,
                        colors = if (warm) IconButtonDefaults.filledIconButtonColors(
                            containerColor = Color.Transparent, contentColor = colors.onSecondary)
                        else IconButtonDefaults.filledIconButtonColors(),
                        modifier = Modifier.size(if (warm) 48.dp else 44.dp).then(accent).testTag("start-task-${task.id}")) {
                        Icon(Icons.Outlined.PlayArrow, contentDescription = "开始专注：${task.title}")
                    }
                }
            }
        }
    }
}

@Composable
private fun TaskMeta(value: String, background: Color, ink: Color, border: Color) {
    Surface(shape = RoundedCornerShape(6.dp), color = background, contentColor = ink, border = BorderStroke(1.dp, border)) {
        Text(value, Modifier.padding(horizontal = 7.dp, vertical = 3.dp), style = MaterialTheme.typography.labelSmall)
    }
}

private fun Modifier.warmTaskPaper(completed: Boolean) = drawWithCache {
    val inset = 12.dp.toPx()
    val width = 4.dp.toPx()
    val height = (size.height - inset * 2).coerceAtLeast(0f)
    val accent = Brush.verticalGradient(WarmTaskAccent, startY = inset, endY = inset + height)
    onDrawBehind {
        drawRect(WarmTaskPaper)
        drawRoundRect(accent, topLeft = Offset(0f, inset), size = Size(width, height),
            cornerRadius = CornerRadius(width / 2), alpha = if (completed) .35f else .85f)
    }
}
