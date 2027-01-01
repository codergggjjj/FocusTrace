package com.focustrace.ui.focus

import android.os.SystemClock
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.focustrace.ui.components.*
import kotlinx.coroutines.delay
import com.focustrace.statistics.isValidFocusSession
import com.focustrace.focus.AndroidTimerClock
import com.focustrace.focus.TimerInstant
import com.focustrace.focus.phoneStudyKey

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
    var showRateThreshold by rememberSaveable { mutableStateOf(false) }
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
                if (s.status != 3) {
                    val rate by viewModel.focusRate.collectAsStateWithLifecycle()
                    FocusRateCard(rate?.takeIf { it.sessionKey == s.phoneStudyKey },
                        state.settings.focusRateThreshold, immersive, !state.busy,
                        onEdit = { showRateThreshold = true })
                }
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
                        Column {
                            CompositionLocalProvider(LocalContentColor provides foreground) {
                                StudyAppsRow(viewModel.studyApps, state.busy, state.error, viewModel::setStudyApp)
                            }
                            HorizontalDivider(color = foreground.copy(alpha = .15f))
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
                                        if (state.phoneStudyEnabled) "本轮所有应用均计入专注" else "开启后，本轮允许使用所有应用",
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
        }
    } else BasePage("计时") {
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
    if (showRateThreshold) FocusRateThresholdDialog(state.settings.focusRateThreshold, state.busy,
        onDismiss = { showRateThreshold = false },
        onSave = { viewModel.setFocusRateThreshold(it); showRateThreshold = false })
    if (s?.status == 2 && dismissedPauseAt != s.anchorWall) PauseDialog(
        pausedAt = s.anchorWall,
        pausedElapsed = s.anchorElapsed,
        pausedBoot = s.bootCount,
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
    val padding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
    val shape = MaterialTheme.shapes.large
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // Allow space for an icon and four scaled Chinese characters in each button.
        val minButtonWidth = 64.dp + with(LocalDensity.current) { 64.sp.toDp() }
        FlowRow(Modifier.fillMaxWidth(), maxItemsInEachRow = if (maxWidth >= minButtonWidth * 2 + 12.dp) 2 else 1,
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val action = Modifier.weight(1f).heightIn(min = 54.dp)
            if (status != 3) {
                val paused = status == 2
                Button(onClick = if (paused) onResume else onPause, enabled = !busy, contentPadding = padding, shape = shape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (immersive) Color.White else MaterialTheme.colorScheme.primary,
                        contentColor = if (immersive) Color(0xFF20242A) else MaterialTheme.colorScheme.onPrimary),
                    modifier = action.testTag(if (paused) "focus-resume" else "focus-pause")) {
                    Icon(if (paused) Icons.Outlined.PlayArrow else Icons.Outlined.PauseCircleOutline,
                        contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (paused) "继续专注" else "暂停")
                }
            }
            OutlinedButton(onClick = onEnd, enabled = !busy, modifier = action, contentPadding = padding, shape = shape,
                border = BorderStroke(1.dp, foreground.copy(alpha = if (immersive) .65f else .25f)),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = if (immersive) Color.Black.copy(alpha = .48f) else Color.Transparent,
                    contentColor = foreground)) {
                Text(if (status == 3) "结束休息" else "结束专注")
            }
        }
    }
}

@Composable
private fun PauseDialog(pausedAt: Long, pausedElapsed: Long, pausedBoot: Int, busy: Boolean,
    onDismiss: () -> Unit, onResume: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val clock = remember(context) { AndroidTimerClock(context) }
    val currentBoot = remember(clock) { runCatching { clock.boot() }.getOrDefault(-1) }
    val anchor = remember(pausedAt, pausedElapsed, pausedBoot) { TimerInstant(pausedAt, pausedElapsed, pausedBoot) }
    fun elapsed() = pauseDisplayMillis(anchor, TimerInstant(System.currentTimeMillis(), SystemClock.elapsedRealtime(), currentBoot))
    val pausedSeconds by produceState(initialValue = elapsed() / 1000, key1 = anchor, key2 = currentBoot) {
        while (true) {
            val millis = elapsed()
            value = millis / 1000
            delay(1000 - millis % 1000)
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
                val pauseText = focusTimerText(pausedSeconds)
                AdaptiveFocusClock(pauseText, MaterialTheme.colorScheme.onSurface, maximumSize = 42,
                    modifier = Modifier.testTag("pause-duration").semantics {
                        contentDescription = "已暂停 $pauseText"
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

@Composable
private fun LiveTimer(viewModel: FocusViewModel, session: com.focustrace.data.local.entity.FocusSessionEntity,
    title: String, immersive: Boolean) {
    val timer by viewModel.timer.collectAsStateWithLifecycle()
    val resting = session.status == 3
    val countUp = session.type == 1 && !resting
    val seconds = if (countUp) timer.elapsedSeconds else timer.remainingSeconds
    val totalSeconds = when {
        resting -> session.restSeconds
        session.type == 0 -> session.plannedSeconds
        else -> 0L
    }
    val progress = if (!countUp && totalSeconds > 0 && timer.remainingSeconds in 0L..totalSeconds)
        (1.0 - timer.remainingSeconds.toDouble() / totalSeconds).toFloat().coerceIn(0f, 1f) else null
    TimerDisplay(title, seconds, if (resting) "休息倒计时" else if (countUp) "正向计时" else "番茄钟",
        session.status, progress, immersive)
}

/** One fitted layout per digit pattern/width; seconds still recompose only LiveTimer. */
@Composable
private fun AdaptiveFocusClock(text: String, color: Color, modifier: Modifier = Modifier, maximumSize: Int = 72) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val baseStyle = MaterialTheme.typography.displaySmall.copy(
        fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium, letterSpacing = 0.sp)
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val availableWidth = (constraints.maxWidth - 8).coerceAtLeast(1)
        val availableHeight = constraints.maxHeight
        val pattern = text.map { if (it == ':') ':' else '8' }.joinToString("")
        val fitted = remember(availableWidth, availableHeight, pattern, maximumSize, density, baseStyle, measurer) {
            val sample = AnnotatedString(pattern)
            var low = 1
            var high = maximumSize
            var best = 1
            while (low <= high) {
                val middle = (low + high) / 2
                val measured = measurer.measure(sample,
                    style = baseStyle.copy(fontSize = middle.sp, lineHeight = (middle * 1.18f).sp),
                    maxLines = 1, softWrap = false,
                    constraints = Constraints(maxWidth = availableWidth, maxHeight = availableHeight))
                if (!measured.hasVisualOverflow) { best = middle; low = middle + 1 }
                else high = middle - 1
            }
            best.sp
        }
        Text(text, Modifier.fillMaxWidth().then(modifier), style = baseStyle.copy(fontSize = fitted, lineHeight = fitted * 1.18f),
            color = color, maxLines = 1, softWrap = false, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun TimerDisplay(title: String, seconds: Long, mode: String, statusCode: Int, progress: Float?, immersive: Boolean) {
    val colors = MaterialTheme.colorScheme
    val foreground = if (immersive) Color.White else colors.onSurface
    val secondary = if (immersive) Color.White.copy(alpha = .88f) else colors.onSurfaceVariant
    val accent = when {
        immersive -> Color.White
        statusCode == 2 -> colors.secondary
        statusCode == 3 -> colors.tertiary
        else -> colors.primary
    }
    val status = when (statusCode) { 1 -> "正在专注"; 2 -> "已暂停"; else -> "正在休息" }
    val time = focusTimerText(seconds)
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge,
        color = if (immersive) Color.Black.copy(alpha = .56f) else Color.Transparent) {
        Column(Modifier.fillMaxWidth().padding(horizontal = if (immersive) 14.dp else 4.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, Modifier.fillMaxWidth().testTag("focus-task-title"), textAlign = TextAlign.Center,
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
                color = foreground, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(mode, style = MaterialTheme.typography.bodySmall, color = secondary)

            // Preserve the product's real countdown ring on regular screens.
            // Provide a real progress line instead when the ring would compromise large/long digits.
            BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                val showRing = progress != null && LocalDensity.current.fontScale <= 1.15f && maxWidth >= 218.dp && time.length <= 8
                if (showRing) {
                    val diameter = 204.dp
                    Box(Modifier.size(diameter), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(progress = { requireNotNull(progress) },
                            modifier = Modifier.fillMaxSize().testTag("focus-timer-progress"),
                            color = accent, trackColor = if (immersive) Color.White.copy(alpha = .24f) else colors.surfaceVariant,
                            strokeWidth = 4.dp)
                        Box(Modifier.width(diameter - 30.dp)) {
                            AdaptiveFocusClock(time, foreground, Modifier.testTag("focus-timer-value"),
                                maximumSize = if (seconds >= 3600L) 42 else 56)
                        }
                    }
                } else Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.fillMaxWidth().heightIn(min = 80.dp), contentAlignment = Alignment.Center) {
                        AdaptiveFocusClock(time, foreground, Modifier.testTag("focus-timer-value"),
                            maximumSize = if (seconds >= 3600L) 58 else 72)
                    }
                    if (progress != null) LinearProgressIndicator(progress = { progress },
                        modifier = Modifier.fillMaxWidth(.88f).height(5.dp).testTag("focus-timer-progress"),
                        color = accent, trackColor = if (immersive) Color.White.copy(alpha = .24f) else colors.surfaceVariant)
                }
            }
            Surface(shape = MaterialTheme.shapes.small,
                color = if (immersive) Color.White.copy(alpha = .16f) else accent.copy(alpha = .12f)) {
                Text(status, Modifier.testTag("focus-timer-status").padding(horizontal = 12.dp, vertical = 5.dp),
                    style = MaterialTheme.typography.labelLarge, color = accent)
            }
        }
    }
}
