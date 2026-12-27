package com.focustrace.ui.focus

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.CheckCircleOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.focustrace.focus.FocusReport
import com.focustrace.focus.formatDuration
import com.focustrace.focus.formatDistractionDuration
import com.focustrace.ui.components.*

@Composable
fun FocusResultScreen(viewModel: FocusResultViewModel, backLabel: String = "返回待办", onBack: () -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val actionError by viewModel.actionError.collectAsStateWithLifecycle()
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var editingDuration by rememberSaveable { mutableStateOf(false) }
    val record = (state as? LoadState.Ready)?.value?.session
    if (record != null && confirmDelete) {
        DeleteFocusRecordDialog(record, busy, actionError, onDismiss = { confirmDelete = false },
            onConfirm = { viewModel.deleteRecord(onBack) })
    }
    if (record != null && editingDuration) {
        EditFocusDurationDialog(record.focusSeconds, busy, actionError, onDismiss = { editingDuration = false },
            onSave = { seconds -> viewModel.updateDuration(seconds) { editingDuration = false } })
    }
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("专注报告", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            TextButton(onClick = onBack) { Text(backLabel) }
        }
        when (val current = state) {
            LoadState.Loading -> CircularProgressIndicator(Modifier.padding(24.dp))
            is LoadState.Error -> Column(Modifier.padding(24.dp)) {
                Text(current.message)
                Button(onClick = viewModel::retry) { Text("重试") }
            }
            is LoadState.Ready -> {
                val report = current.value
                when {
                    report == null -> Text("找不到这条专注记录。", Modifier.padding(24.dp))
                    !report.available -> Text("本轮尚未结束，结束后即可查看完整报告。", Modifier.padding(24.dp))
                    else -> ReportContent(report, Modifier.weight(1f), busy,
                        onEditDuration = { viewModel.clearActionError(); editingDuration = true },
                        onDelete = { viewModel.clearActionError(); confirmDelete = true })
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReportContent(report: FocusReport, modifier: Modifier, busy: Boolean,
    onEditDuration: () -> Unit, onDelete: () -> Unit) {
    val s = report.session
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    var showDistractions by rememberSaveable(s.id) { mutableStateOf(false) }
    val formatter = rememberFocusTimeFormatter()
    LazyColumn(modifier.fillMaxWidth().testTag("report-list"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item("report-heading") {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(report.title, style = type.headlineSmall, fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(Icons.Outlined.CheckCircleOutline, null, Modifier.size(17.dp), tint = colors.primary)
                        Text(if (report.completedPomodoro) "本轮专注完成" else "本轮已结束",
                            style = type.bodySmall, color = colors.primary)
                    }
                    Text(if (s.type == 0) "番茄钟" else "正向计时", style = type.bodySmall, color = colors.onSurfaceVariant)
                }
            }
        }
        item("report-duration") {
            Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
                color = colors.primaryContainer, contentColor = colors.onPrimaryContainer) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("专注时长", style = type.labelLarge)
                    Text(formatDuration(s.focusSeconds), Modifier.testTag("report-duration"),
                        style = type.headlineMedium, fontWeight = FontWeight.Bold)
                    if (s.type == 0 || (s.source == "TIMER" && s.status == 4)) {
                        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                            verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            if (s.type == 0) Text("计划 ${formatDuration(s.plannedSeconds)}",
                                Modifier.align(Alignment.CenterVertically), style = type.bodySmall)
                            if (s.source == "TIMER" && s.status == 4) TextButton(onClick = onEditDuration, enabled = !busy,
                                modifier = Modifier.testTag("report-edit-duration"),
                                colors = ButtonDefaults.textButtonColors(contentColor = colors.onPrimaryContainer)) {
                                Icon(Icons.Outlined.Edit, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("修改时长")
                            }
                        }
                    }
                }
            }
        }
        item("report-analysis") {
            TraceSurface {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("专注率", Modifier.weight(1f), style = type.titleMedium)
                        Text(report.focusPercent?.let { "$it%" } ?: "—", Modifier.testTag("report-focus-percent"),
                            style = type.headlineSmall, fontWeight = FontWeight.SemiBold, color = colors.primary)
                    }
                    report.focusPercent?.let { percent ->
                        LinearProgressIndicator(progress = { (percent / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(6.dp).testTag("report-focus-progress"),
                            color = colors.primary, trackColor = colors.surfaceVariant)
                    }
                    HorizontalDivider(color = colors.outlineVariant)
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(26.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ReportMetric("分心", "${report.events.size} 次")
                        ReportMetric("分心时长", formatDistractionDuration(report.distractionSeconds))
                    }
                    if (report.events.isNotEmpty()) TextButton(onClick = { showDistractions = true },
                        modifier = Modifier.align(Alignment.End).testTag("report-distraction-history")) {
                        Text("查看分心记录")
                        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(19.dp))
                    }
                }
            }
        }
        item("report-timeline") {
            TraceSurface {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("起止时间", style = type.titleMedium)
                    FocusTimeRange(s.startTime, s.endTime, formatter, "开始", "结束")
                }
            }
        }
        item("report-actions") {
            TextButton(onClick = onDelete, enabled = !busy && s.status == 4,
                modifier = Modifier.fillMaxWidth().testTag("report-delete-record"),
                colors = ButtonDefaults.textButtonColors(contentColor = colors.error)) {
                Text(if (s.status == 3) "正在休息，结束后可删除" else "删除专注记录")
            }
        }
    }
    if (showDistractions) DistractionHistoryDialog(report.events) { showDistractions = false }
}

@Composable
private fun ReportMetric(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    }
}
