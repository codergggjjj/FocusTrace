package com.focustrace.ui.todo

import com.focustrace.focus.FocusStatus
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AllInclusive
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.focustrace.data.local.entity.TaskEntity
import com.focustrace.ui.components.*
import com.focustrace.ui.theme.LocalWarmJournal
import com.focustrace.data.repository.TaskRepeat
import com.focustrace.ui.theme.LocalSoftBlue
import com.focustrace.ui.theme.LocalTraceLayout
import com.focustrace.ui.theme.TaskCardStyle
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val WarmTodoCanvas = Color(0xFFFAF7F2)

private enum class TodoFilter { PENDING, COMPLETED }

@Composable
fun TodoScreen(viewModel: TodoViewModel, wide: Boolean, onReport: (Long) -> Unit, onStudy: (Long) -> Unit, onStarted: () -> Unit) {
    val warm = LocalWarmJournal.current
    val layout = LocalTraceLayout.current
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
    // Goals query uses a separate range; never display yesterday's goal as today's.
    val currentGoals = if (learningGoals is LoadState.Ready &&
        (learningGoals as LoadState.Ready).value.today != readyData?.date) LoadState.Loading else learningGoals
    var manageRepeats by rememberSaveable { mutableStateOf(false) }
    val completedTasks = remember(readyData?.tasks) { readyData?.tasks.orEmpty().filter { it.completed && it.repeatType != TaskRepeat.LONG_TERM } }
    val visibleTasks = if (filter == TodoFilter.PENDING) readyData?.pending.orEmpty() else completedTasks
    val repeats = remember(readyData?.tasks, readyData?.pending) {
        val visibleIds = readyData?.pending.orEmpty().mapTo(hashSetOf()) { it.id }
        readyData?.tasks.orEmpty().filter {
            TaskRepeat.isRecurring(it.repeatType) || (it.repeatDate != null && !it.completed && it.id !in visibleIds)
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
            ExtendedFloatingActionButton(onClick = openNewTask, expanded = visibleTasks.isEmpty() && expandedFab,
                containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = if (warm) CircleShape else RoundedCornerShape(layout.fabRadius),
                icon = { Icon(Icons.Outlined.Add, contentDescription = "创建待办") }, text = { Text("新建待办") })
        }) { padding ->
            LazyColumn(state = listState,
                modifier = Modifier.fillMaxSize().padding(padding).testTag("todo-list"),
                contentPadding = PaddingValues(start = layout.pagePadding, end = layout.pagePadding, top = 8.dp, bottom = 88.dp)) {
                item(key = "header", contentType = "header") {
                    Row(Modifier.fillMaxWidth().padding(bottom = 10.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("待办", style = MaterialTheme.typography.headlineMedium)
                            Text((readyData?.date ?: LocalDate.now()).format(DateTimeFormatter.ofPattern("M 月 d 日 · EEEE", Locale.CHINA)),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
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
                            HomeLearningGoals(currentGoals, data.todayFocusSeconds, goalsVisible,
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
                        itemsIndexed(visibleTasks, key = { _, task -> task.id }, contentType = { _, _ -> "task" }) { index, task ->
                            TaskCard(task = task, first = index == 0, last = index == visibleTasks.lastIndex, todaySessions = data.todayTaskSessions[task.id] ?: 0,
                                todaySeconds = data.todayTaskSeconds[task.id] ?: 0L,
                                sessionStatus = data.activeSession?.takeIf { it.taskId == task.id ||
                                    (it.taskGroupId != null && it.taskGroupId == task.taskGroupId) }?.status, busy = busy,
                                onEdit = onEditTask, onToggle = onToggleTask, onStart = onStartTask, onStudy = onStudy)
                        }
                    }
                }
            }
        }

        if (wide && readyData != null) {
            Column(Modifier.weight(.75f).fillMaxHeight().verticalScroll(rememberScrollState())
                .padding(top = 16.dp, end = layout.pagePadding, bottom = layout.pagePadding)) {
                HomeLearningGoals(currentGoals, readyData.todayFocusSeconds, visible = true,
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
                onSave = { date, start, end, selectedTask, note, allowOverlap, clearAssociation ->
                    viewModel.addManual(date, start, end, selectedTask, note, allowOverlap, clearAssociation) { recordTaskId = null }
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
    if (editingGoals) (currentGoals as? LoadState.Ready)?.value?.let { goals ->
        LearningGoalsEditor(goals.daily.targetMinutes, goals.weekly.targetMinutes, busy, error,
            onDismiss = { editingGoals = false; viewModel.clearError() },
            onSave = { daily, weekly -> viewModel.saveLearningGoals(daily, weekly) { editingGoals = false } })
    }
    if (!editingGoals) error?.let { message ->
        AlertDialog(onDismissRequest = viewModel::clearError, title = { Text("操作未完成") }, text = { Text(message) },
            confirmButton = { TextButton(onClick = viewModel::clearError) { Text("知道了") } })
    }
}

@Composable
private fun TodoFilters(selected: TodoFilter, pending: Int, completed: Int, modifier: Modifier = Modifier, onSelect: (TodoFilter) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        TodoFilter.entries.forEach { filter ->
            val active = selected == filter
            val label = if (filter == TodoFilter.PENDING) "待办 $pending" else "已完成 $completed"
            Column(Modifier.heightIn(min = 48.dp)
                .testTag(if (filter == TodoFilter.PENDING) "todo-filter-pending" else "todo-filter-completed")
                .semantics { this.selected = active }
                .clickable(role = Role.Tab) { onSelect(filter) }.padding(horizontal = 6.dp),
                verticalArrangement = Arrangement.Center) {
                Text(label, style = MaterialTheme.typography.labelLarge,
                    color = if (active) colors.primary else colors.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
                Box(Modifier.align(Alignment.CenterHorizontally).width(22.dp).height(2.dp)
                    .background(if (active) colors.primary else Color.Transparent, CircleShape))
            }
        }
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
        if (filter == TodoFilter.PENDING) TextButton(onClick = onAdd) { Text("新建待办") }
    }
}

/** Each lazy item forms one row of a visually continuous, individually keyed task list. */
@Composable
private fun TaskCard(task: TaskEntity, first: Boolean, last: Boolean, todaySessions: Int, todaySeconds: Long,
    sessionStatus: Int?, busy: Boolean, onEdit: (Long) -> Unit, onToggle: (TaskEntity) -> Unit,
    onStart: (Long) -> Unit, onStudy: (Long) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val layout = LocalTraceLayout.current
    val longTerm = task.repeatType == TaskRepeat.LONG_TERM
    val statusLabel = when (sessionStatus) {
        FocusStatus.FOCUSING.code -> "专注中"
        FocusStatus.PAUSED.code -> "已暂停"
        FocusStatus.RESTING.code -> "休息中"
        else -> null
    }
    val radius = layout.cardRadius.coerceAtMost(16.dp)
    val shape = RoundedCornerShape(topStart = if (first) radius else 0.dp,
        topEnd = if (first) radius else 0.dp, bottomStart = if (last) radius else 0.dp,
        bottomEnd = if (last) radius else 0.dp)
    val cardColor = if (statusLabel != null) colors.primaryContainer.copy(alpha = .50f) else colors.surface
    Surface(Modifier.fillMaxWidth().then(if (longTerm) Modifier.testTag("long-term-task-${task.id}") else Modifier),
        shape = shape, color = cardColor) {
        Column {
            Row(Modifier.fillMaxWidth().heightIn(min = 74.dp)
                .clickable(enabled = !busy, onClickLabel = "编辑待办") { onEdit(task.id) }
                .padding(start = 2.dp, end = 4.dp, top = 7.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (longTerm) {
                    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.AllInclusive, contentDescription = "长期任务", tint = colors.primary,
                            modifier = Modifier.size(22.dp))
                    }
                } else Checkbox(modifier = Modifier.testTag("complete-task-${task.id}"), checked = task.completed,
                    onCheckedChange = { onToggle(task) }, enabled = !busy)

                Column(Modifier.weight(1f).padding(end = 2.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(task.title, style = MaterialTheme.typography.titleMedium.copy(lineHeight = 21.sp),
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                        textDecoration = if (task.completed) TextDecoration.LineThrough else null,
                        color = if (task.completed) colors.onSurfaceVariant else colors.onSurface)
                    val kind = when {
                        longTerm -> "长期"
                        TaskRepeat.isRecurring(task.repeatType) -> TaskRepeat.label(task.repeatType)
                        task.repeatDate != null -> "重复"
                        else -> null
                    }
                    val timer = if (task.timerType == 1) "正向计时" else "番茄 ${task.targetMinutes} 分"
                    Text(listOfNotNull(kind, statusLabel ?: timer).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp),
                        color = if (statusLabel != null) colors.primary else colors.onSurfaceVariant)
                    if (todaySessions > 0 || todaySeconds > 0) TaskToday(task.id, todaySeconds, todaySessions)
                }

                TaskDetailButton(task.id, busy, onStudy)
                if (!task.completed) StartTaskButton(task, statusLabel, busy, onStart)
                else Spacer(Modifier.width(48.dp))
            }
            if (!last) HorizontalDivider(Modifier.padding(start = 50.dp, end = 12.dp),
                color = colors.outlineVariant.copy(alpha = .7f))
        }
    }
}

@Composable
private fun TaskToday(id: Long, seconds: Long, sessions: Int) {
    Text("今日 ${learningGoalDuration(seconds)} · $sessions 次",
        modifier = Modifier.testTag("task-today-$id"),
        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp, fontFeatureSettings = "tnum"),
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun TaskDetailButton(id: Long, busy: Boolean, onStudy: (Long) -> Unit) {
    IconButton(onClick = { onStudy(id) }, enabled = !busy,
        modifier = Modifier.size(48.dp).testTag("task-detail-$id")) {
        Icon(Icons.Outlined.BarChart, contentDescription = "学习详情", modifier = Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun StartTaskButton(task: TaskEntity, statusLabel: String?, busy: Boolean, onStart: (Long) -> Unit) {
    val layout = LocalTraceLayout.current
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(layout.actionRadius)
    val foreground = if (layout.cardStyle == TaskCardStyle.COMPACT && statusLabel == null) colors.primary
        else colors.onPrimaryContainer
    IconButton(onClick = { onStart(task.id) }, enabled = !busy,
        modifier = Modifier.size(48.dp).testTag("start-task-${task.id}")) {
        Surface(Modifier.size(34.dp), shape = shape,
            color = if (layout.cardStyle == TaskCardStyle.COMPACT && statusLabel == null) colors.surface
                else colors.primaryContainer,
            border = if (layout.cardStyle == TaskCardStyle.COMPACT && statusLabel == null)
                androidx.compose.foundation.BorderStroke(1.dp, colors.outlineVariant) else null) {
            Box(contentAlignment = Alignment.Center) {
                if (statusLabel != null) Icon(Icons.Outlined.Timer,
                    contentDescription = "返回计时：${task.title}，$statusLabel", tint = foreground, modifier = Modifier.size(22.dp))
                else Icon(Icons.Outlined.PlayArrow, contentDescription = "开始专注：${task.title}", tint = foreground,
                    modifier = Modifier.size(22.dp))
            }
        }
    }
}
