package com.focustrace.ui.focus

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PauseCircleOutline
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.focustrace.ui.components.*
import kotlinx.coroutines.delay
import com.focustrace.statistics.isValidFocusSession

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FocusHomeScreen(
    viewModel: FocusViewModel,
    onExit: () -> Unit,
    backLabel: String = "返回待办",
    onReport: (Long) -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var showDistractions by rememberSaveable { mutableStateOf(false) }
    var showThreshold by rememberSaveable { mutableStateOf(false) }
    var confirmEnd by rememberSaveable { mutableStateOf(false) }
    var dismissedPauseAt by rememberSaveable { mutableStateOf<Long?>(null) }
    var runningSessionId by rememberSaveable { mutableStateOf<Long?>(null) }
    val s = state.session
    LaunchedEffect(s?.id, s?.endTime) {
        if (s != null && s.endTime == null && s.status in listOf(1, 2)) runningSessionId = s.id
        else if (s?.endTime != null && runningSessionId == s.id) {
            runningSessionId = null
            if (isValidFocusSession(s)) onReport(s.id) else onExit()
        }
    }
    BackHandler(onBack = onExit)
    val active = state.ready && s?.status in listOf(1, 2, 3)
    if (active && s != null) {
        val immersive = state.backgroundId != null
        val foreground = if (immersive) Color.White else MaterialTheme.colorScheme.onSurface
        Box(Modifier.fillMaxSize()) {
            state.backgroundId?.let { FocusBackground(it, Modifier.fillMaxSize()) }
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                TextButton(onClick = onExit, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = null,
                        tint = if (immersive) Color.White else MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text(backLabel, color = if (immersive) Color.White else MaterialTheme.colorScheme.primary)
                }
                listOfNotNull(state.lifecycleError, state.error,
                    state.notificationError.takeIf { state.session?.status in listOf(1, 2, 3) }).distinct().forEach { message ->
                    Surface(color = MaterialTheme.colorScheme.errorContainer, shape = MaterialTheme.shapes.medium) {
                        Text(message, Modifier.fillMaxWidth().padding(12.dp), color = MaterialTheme.colorScheme.onErrorContainer)
                    }
                }
                LiveTimer(viewModel, s, state.tasks.firstOrNull { it.id == s.taskId }?.title
                    ?: s.taskTitleSnapshot ?: "自由专注", immersive)
                FocusActions(s.status, state.busy, immersive, onPause = viewModel::pause,
                    onResume = viewModel::resume, onEnd = { confirmEnd = true })
                FocusAudioControls(viewModel, immersive, focusing = s.status == 1)
                Surface(shape = MaterialTheme.shapes.large,
                    color = if (immersive) Color.Black.copy(alpha = 0.42f) else MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        FlowRow(Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("本轮分心", Modifier.padding(end = 12.dp), style = MaterialTheme.typography.titleSmall, color = foreground)
                            Text("${s.distractionCount} 次 · ${com.focustrace.focus.formatDistractionDuration(s.distractionSeconds)}",
                                style = MaterialTheme.typography.bodyMedium, color = foreground)
                        }
                        HorizontalDivider(color = if (immersive) Color.White.copy(alpha = .2f) else MaterialTheme.colorScheme.outlineVariant)
                        val links = ButtonDefaults.textButtonColors(contentColor = if (immersive) Color.White else MaterialTheme.colorScheme.primary)
                        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            TextButton(onClick = { showDistractions = true }, colors = links,
                                contentPadding = PaddingValues(end = 12.dp)) { Text("查看记录") }
                            TextButton(onClick = { showThreshold = true }, enabled = !state.busy,
                                colors = links, contentPadding = PaddingValues(0.dp)) {
                                Text("分心判定：${state.settings.distractionThreshold} 秒")
                            }
                        }
                    }
                }
                if (s.status != 3) {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = if (immersive) Color.Black.copy(alpha = .42f) else MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .toggleable(state.phoneStudyEnabled, enabled = !state.busy, role = Role.Switch,
                                    onValueChange = viewModel::setPhoneStudy)
                                .testTag("phone-study-mode")
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("用手机学习", style = MaterialTheme.typography.titleSmall, color = foreground)
                                Text(
                                    if (state.phoneStudyEnabled) "切到其他应用仍计入专注" else "开启后，可切到其他应用学习",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (immersive) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(checked = state.phoneStudyEnabled, onCheckedChange = null, enabled = !state.busy)
                        }
                    }
                }
            }
        }
    } else BasePage("计时", "") {
        TextButton(onClick = onExit) { Text(backLabel) }
        state.lifecycleError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (!state.ready) CircularProgressIndicator()
        else if (s != null && s.endTime != null && isValidFocusSession(s)) {
            InfoCard("本轮已结束", "专注记录已保存")
            Button(onClick = { onReport(s.id) }) { Text("查看专注报告") }
        } else Text("当前没有进行中的计时，可以返回后选择任务。")
    }
    if (showDistractions) DistractionHistoryDialog(state.distractions) { showDistractions = false }
    if (showThreshold) DistractionThresholdDialog(state.settings.distractionThreshold, onDismiss = { showThreshold = false },
        onSave = { viewModel.setThreshold(it); showThreshold = false })
    if (s?.status == 2 && dismissedPauseAt != s.anchorWall) PauseDialog(
        pausedAt = s.anchorWall,
        busy = state.busy,
        onDismiss = { dismissedPauseAt = s.anchorWall },
        onResume = viewModel::resume)
    if (confirmEnd) AlertDialog(onDismissRequest = { confirmEnd = false }, title = { Text("结束本轮？") }, text = { Text("超过 5 分钟的专注会生成记录。") },
        confirmButton = { TextButton(enabled = !state.busy, onClick = { confirmEnd = false; viewModel.finish() }) { Text("确认结束") } },
        dismissButton = { TextButton(onClick = { confirmEnd = false }) { Text("取消") } })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FocusActions(status: Int, busy: Boolean, immersive: Boolean,
    onPause: () -> Unit, onResume: () -> Unit, onEnd: () -> Unit) {
    val foreground = if (immersive) Color.White else MaterialTheme.colorScheme.onSurface
    val padding = PaddingValues(12.dp)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // Allow space for an icon and four scaled Chinese characters in each button.
        val minButtonWidth = 60.dp + with(LocalDensity.current) { 64.sp.toDp() }
        FlowRow(Modifier.fillMaxWidth(), maxItemsInEachRow = if (maxWidth >= minButtonWidth * 2 + 12.dp) 2 else 1,
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val action = Modifier.weight(1f).heightIn(min = 52.dp)
            if (status != 3) {
                val paused = status == 2
                Button(onClick = if (paused) onResume else onPause, enabled = !busy, contentPadding = padding,
                    modifier = action.testTag(if (paused) "focus-resume" else "focus-pause")) {
                    Icon(if (paused) Icons.Outlined.PlayArrow else Icons.Outlined.PauseCircleOutline,
                        contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (paused) "继续专注" else "暂停")
                }
            }
            OutlinedButton(onClick = onEnd, enabled = !busy, modifier = action, contentPadding = padding,
                border = BorderStroke(1.dp, foreground.copy(alpha = if (immersive) .6f else .25f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = foreground)) {
                Text(if (status == 3) "结束休息" else "结束专注")
            }
        }
    }
}

@Composable
private fun PauseDialog(pausedAt: Long, busy: Boolean, onDismiss: () -> Unit, onResume: () -> Unit) {
    val pausedSeconds by produceState(
        initialValue = ((System.currentTimeMillis() - pausedAt) / 1_000).coerceAtLeast(0),
        key1 = pausedAt
    ) {
        while (true) {
            value = ((System.currentTimeMillis() - pausedAt) / 1_000).coerceAtLeast(0)
            delay(1_000)
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnBackPress = true, dismissOnClickOutside = true),
        icon = { Icon(Icons.Outlined.PauseCircleOutline, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text("已暂停", Modifier.fillMaxWidth(), textAlign = TextAlign.Center) },
        text = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(formatPauseDuration(pausedSeconds),
                    style = MaterialTheme.typography.displaySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.testTag("pause-duration").semantics {
                        contentDescription = "已暂停 ${formatPauseDuration(pausedSeconds)}"
                    })
                Text("暂停时长", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            Button(onClick = onResume, enabled = !busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("resume-from-pause")) {
                Icon(Icons.Outlined.PlayArrow, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("继续专注")
            }
        })
}

private fun formatPauseDuration(seconds: Long): String = if (seconds >= 3_600) {
    "%02d:%02d:%02d".format(seconds / 3_600, seconds % 3_600 / 60, seconds % 60)
} else "%02d:%02d".format(seconds / 60, seconds % 60)

@Composable
private fun LiveTimer(viewModel: FocusViewModel, session: com.focustrace.data.local.entity.FocusSessionEntity, title: String, immersive: Boolean) {
    val timer by viewModel.timer.collectAsStateWithLifecycle()
    TimerDisplay(title = title, seconds = if (session.type == 1) timer.elapsedSeconds else timer.remainingSeconds,
        status = when (session.status) { 1 -> "正在专注"; 2 -> "已暂停"; else -> "正在休息" },
        progress = if (session.type == 0) (1f - timer.remainingSeconds.toFloat() /
            (if (session.status == 3) session.restSeconds else session.plannedSeconds).coerceAtLeast(1)).coerceIn(0f, 1f) else null,
        immersive = immersive)
}

@Composable
private fun TimerDisplay(title: String, seconds: Long, status: String, progress: Float?, immersive: Boolean) {
    val foreground = if (immersive) Color.White else MaterialTheme.colorScheme.onSurface
    Surface(shape = MaterialTheme.shapes.extraLarge,
        color = if (immersive) Color.Black.copy(alpha = 0.42f) else MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
                style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold,
                color = foreground, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Box(Modifier.fillMaxWidth().heightIn(min = 218.dp), contentAlignment = Alignment.Center) {
                if (progress != null && LocalDensity.current.fontScale <= 1.3f) CircularProgressIndicator(
                    progress = { progress }, modifier = Modifier.size(210.dp),
                    color = if (immersive) Color.White else MaterialTheme.colorScheme.primary,
                    trackColor = if (immersive) Color.White.copy(alpha = 0.28f) else MaterialTheme.colorScheme.primaryContainer,
                    strokeWidth = 4.dp)
                Column(horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("%02d:%02d".format(seconds / 60, seconds % 60),
                        style = MaterialTheme.typography.displaySmall.copy(fontSize = 42.sp,
                            fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium),
                        color = foreground, maxLines = 1)
                    Text(status, color = if (immersive) Color.White else MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.titleSmall)
                }
            }
        }
    }
}
