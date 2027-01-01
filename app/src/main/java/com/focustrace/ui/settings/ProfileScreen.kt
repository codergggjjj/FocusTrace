package com.focustrace.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.focustrace.ui.components.*
import com.focustrace.data.repository.BackupRecoveryState
import com.focustrace.data.datastore.UserSettings
import com.focustrace.ui.theme.LocalTraceLayout

@Composable
fun ProfileScreen(viewModel: SettingsViewModel, musicViewModel: MusicLibraryViewModel? = null) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var editingMusic by rememberSaveable { mutableStateOf(false) }
    if (editingMusic && musicViewModel != null) MusicLibraryDialog(musicViewModel) { editingMusic = false }
    val timerDraft by viewModel.timerDraft.collectAsStateWithLifecycle()
    val editing = timerDraft != null
    var editingTheme by rememberSaveable { mutableStateOf(false) }
    var editingBackground by rememberSaveable { mutableStateOf(false) }
    var showingBackup by rememberSaveable { mutableStateOf(false) }
    var showingRecovery by rememberSaveable { mutableStateOf(false) }
    var editingGoals by rememberSaveable { mutableStateOf(false) }
    var editingFocusRate by rememberSaveable { mutableStateOf(false) }
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val backupPreview by viewModel.backupPreview.collectAsStateWithLifecycle()
    val backupMessage by viewModel.backupMessage.collectAsStateWithLifecycle()
    val safetyBackups by viewModel.safetyBackups.collectAsStateWithLifecycle()
    val recovery by viewModel.backupRecovery.collectAsStateWithLifecycle()
    LaunchedEffect(showingBackup) { if (showingBackup) viewModel.loadSafetyBackups() }
    val loaded = (state as? LoadState.Ready)?.value
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) viewModel.importBackground(uri)
    }
    val backupCreator = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) viewModel.exportBackup(uri)
    }
    val safetyBackupCreator = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) {
        viewModel.completeSafetyExport(it)
    }
    val backupPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.inspectBackup(uri)
    }
    if (loaded != null) timerDraft?.let { draft ->
        SettingsEditor(draft, loaded.darkMode, busy, error, viewModel::updateTimerDraft,
            viewModel::cancelTimerEditor, viewModel::chooseTheme, viewModel::saveTimerDraft)
    }
    if (editingTheme && loaded != null) ThemePicker(loaded.darkMode, busy, error, viewModel::chooseTheme) {
        editingTheme = false
        viewModel.clearError()
    }
    if (editingGoals && loaded != null) LearningGoalsEditor(loaded.dailyGoalMinutes, loaded.weeklyGoalMinutes, busy, error,
        onDismiss = { editingGoals = false },
        onSave = { daily, weekly -> viewModel.saveLearningGoals(daily, weekly) { editingGoals = false } })
    if (editingFocusRate && loaded != null) com.focustrace.ui.focus.FocusRateThresholdDialog(
        loaded.focusRateThreshold, busy, onDismiss = { editingFocusRate = false },
        onSave = { viewModel.saveFocusRateThreshold(it) { editingFocusRate = false } })
    if (editingBackground && loaded != null) FocusBackgroundEditor(loaded, busy, error,
        onChange = { viewModel.save(it) {} },
        onChooseImage = { imagePicker.launch("image/*") },
        onDismiss = { editingBackground = false })
    LaunchedEffect(recovery) { if (recovery == BackupRecoveryState.Clear) showingRecovery = false }
    if (showingRecovery) BackupRecoveryDialog(recovery, busy, backupMessage,
        onKeep = viewModel::keepCurrentAfterRecovery, onRestore = viewModel::restorePendingCheckpoint,
        onRetry = viewModel::checkBackupRecovery, onDismiss = { showingRecovery = false })
    if (showingBackup && !showingRecovery) BackupDialog(backupPreview, busy, backupMessage,
        safetyBackups = safetyBackups, onSafetyBackup = viewModel::inspectSafetyBackup,
        onExport = { backupCreator.launch("FocusTrace-backup.zip") },
        onExportSafety = { copy ->
            if (viewModel.selectSafetyExport(copy)) {
                val date = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.ROOT)
                    .format(java.util.Date(copy.preview.createdAt))
                safetyBackupCreator.launch("FocusTrace-safety-$date.zip")
            }
        },
        onImport = { backupPicker.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) },
        onRestore = viewModel::restoreBackup,
        onCancelImport = viewModel::cancelBackupImport,
        onDismiss = { showingBackup = false },
        recoveryPending = recovery != BackupRecoveryState.Clear && recovery != BackupRecoveryState.Checking,
        onCheckRecovery = { showingRecovery = true })
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
        .padding(horizontal = LocalTraceLayout.current.pagePadding, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("我的", Modifier.testTag("page-title"), style = MaterialTheme.typography.headlineLarge)
        StateContent(state) { settings ->
            ProfileSettingsGroups(settings, busy, musicViewModel != null,
                onEdit = { viewModel.openTimerEditor(settings) },
                onGoals = { viewModel.clearError(); editingGoals = true },
                onTheme = { viewModel.clearError(); editingTheme = true },
                onBackground = { editingBackground = true },
                onMusic = { editingMusic = true },
                onSettingsChange = { viewModel.save(it) {} },
                onRate = { viewModel.clearError(); editingFocusRate = true },
                studyApps = { StudyAppsRow(viewModel.studyApps, busy, error, viewModel::setStudyApp) })
            if (!editing && !editingTheme) error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
        SettingsGroup("数据与应用") {
            if (loaded != null) {
                SettingRow(Icons.Outlined.FolderOpen, "备份与恢复", "本机记录", !busy,
                    Modifier.testTag("profile-backup")) { showingBackup = true }
                SettingsDivider()
            }
            AppUpdateEntry()
        }
        Column(Modifier.padding(horizontal = 4.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("FocusTrace · 专迹", style = MaterialTheme.typography.titleSmall)
            Text("数据保存在此设备，无需登录。", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun ProfileSettingsGroups(settings: UserSettings, busy: Boolean, hasMusic: Boolean,
    onEdit: () -> Unit, onGoals: () -> Unit, onTheme: () -> Unit, onBackground: () -> Unit,
    onMusic: () -> Unit, onSettingsChange: (UserSettings) -> Unit, onRate: () -> Unit = {},
    studyApps: (@Composable () -> Unit)? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth().padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("专注设置", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = onEdit, enabled = !busy) { Text("编辑设置") }
            }
            TraceSurface(shape = MaterialTheme.shapes.medium) {
                Column {
                    TimerSettingsSummary(settings, busy, onEdit)
                    SettingsDivider()
                    val daily = if (settings.dailyGoalMinutes > 0) learningGoalDuration(settings.dailyGoalMinutes * 60L) else "未开启"
                    val weekly = if (settings.weeklyGoalMinutes > 0) learningGoalDuration(settings.weeklyGoalMinutes * 60L) else "未开启"
                    SettingRow(Icons.Outlined.Flag, "学习目标", "每日 $daily · 每周 $weekly", !busy,
                        Modifier.testTag("profile-goals"), onGoals)
                    SettingsDivider()
                    SettingRow(Icons.Outlined.NotificationsActive, "专注率提醒",
                        if (settings.focusRateThreshold == 0) "已关闭" else "低于 ${settings.focusRateThreshold}%",
                        !busy, Modifier.testTag("profile-focus-rate"), onRate)
                    SettingsDivider()
                    if (studyApps != null) {
                        studyApps()
                        SettingsDivider()
                    }
                    Text("自动化", Modifier.padding(start = 12.dp, top = 10.dp, bottom = 2.dp),
                        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    SettingSwitch(Icons.Outlined.PlayArrow, "自动开始休息", settings.autoStartBreak, !busy) {
                        onSettingsChange(settings.copy(autoStartBreak = it))
                    }
                    SettingsDivider()
                    SettingSwitch(Icons.Outlined.Replay, "自动开始下一轮", settings.autoStartFocus, !busy) {
                        onSettingsChange(settings.copy(autoStartFocus = it))
                    }
                    SettingsDivider()
                    SettingSwitch(Icons.Outlined.NotificationsActive, "完成提示音", settings.soundEnabled, !busy) {
                        onSettingsChange(settings.copy(soundEnabled = it))
                    }
                }
            }
        }
        SettingsGroup(if (hasMusic) "外观与声音" else "外观") {
            SettingRow(Icons.Outlined.Palette, "主题", settings.darkMode.label, !busy,
                Modifier.testTag("profile-theme"), onTheme)
            SettingsDivider()
            SettingRow(Icons.Outlined.Image, "专注背景", when {
                !settings.focusBackgroundEnabled -> "已关闭"
                settings.focusBackgroundCustomPath != null -> "自定义图片"
                settings.focusBackgroundRandom -> "随机显示内置图片"
                else -> "固定内置图片"
            }, !busy, Modifier.testTag("profile-background"), onBackground)
            if (hasMusic) {
                SettingsDivider()
                SettingRow(Icons.Outlined.MusicNote, "专注音乐", "本地导入 · 音乐平台", true,
                    Modifier.testTag("profile-music"), onMusic)
            }
        }
    }
}

@Composable
private fun TimerSettingsSummary(settings: UserSettings, busy: Boolean, onEdit: () -> Unit) {
    val metrics = listOf(
        "番茄时长" to (settings.pomodoroMinutes.toString() + " 分钟"),
        "休息时长" to (settings.breakMinutes.toString() + " 分钟"),
        "分心判定" to (settings.distractionThreshold.toString() + " 秒")
    )
    BoxWithConstraints(Modifier.fillMaxWidth().testTag("profile-timer-summary")) {
        val horizontal = maxWidth >= 300.dp && LocalDensity.current.fontScale <= 1.15f
        if (horizontal) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            metrics.forEach { (label, value) ->
                Column(Modifier.weight(1f).heightIn(min = 72.dp)
                    .clickable(enabled = !busy, role = Role.Button, onClick = onEdit)
                    .testTag("profile-$label").padding(horizontal = 8.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center)
                    Text(value, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary,
                        textAlign = TextAlign.Center)
                }
            }
        } else Column {
            metrics.forEachIndexed { index, (label, value) ->
                if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .clickable(enabled = !busy, role = Role.Button, onClick = onEdit)
                    .testTag("profile-$label").padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Text(value, Modifier.weight(1f), textAlign = TextAlign.End,
                        style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@Composable
private fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, Modifier.padding(start = 4.dp), style = MaterialTheme.typography.titleMedium)
        TraceSurface(shape = MaterialTheme.shapes.medium) { Column(content = content) }
    }
}

@Composable
private fun SettingsDivider() {
    HorizontalDivider(Modifier.padding(start = 44.dp, end = 12.dp), color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
internal fun SettingRow(icon: ImageVector, title: String, value: String, enabled: Boolean,
    modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(value, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun SettingSwitch(icon: ImageVector, title: String, value: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("profile-$title")
        .toggleable(value, enabled = enabled, role = Role.Switch, onValueChange = onChange)
        .padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked = value, onCheckedChange = null, enabled = enabled)
    }
}
