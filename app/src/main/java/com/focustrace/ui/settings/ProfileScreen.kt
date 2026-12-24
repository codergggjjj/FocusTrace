package com.focustrace.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.focustrace.ui.components.*

@Composable
fun ProfileScreen(viewModel: SettingsViewModel, musicViewModel: MusicLibraryViewModel? = null) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var editingMusic by rememberSaveable { mutableStateOf(false) }
    if (editingMusic && musicViewModel != null) MusicLibraryDialog(musicViewModel) { editingMusic = false }
    var editing by rememberSaveable { mutableStateOf(false) }
    var editingTheme by rememberSaveable { mutableStateOf(false) }
    var editingBackground by rememberSaveable { mutableStateOf(false) }
    var showingBackup by rememberSaveable { mutableStateOf(false) }
    var editingGoals by rememberSaveable { mutableStateOf(false) }
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val backupPreview by viewModel.backupPreview.collectAsStateWithLifecycle()
    val backupMessage by viewModel.backupMessage.collectAsStateWithLifecycle()
    val safetyBackups by viewModel.safetyBackups.collectAsStateWithLifecycle()
    LaunchedEffect(showingBackup) { if (showingBackup) viewModel.loadSafetyBackups() }
    val loaded = (state as? LoadState.Ready)?.value
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) viewModel.importBackground(uri)
    }
    val backupCreator = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) viewModel.exportBackup(uri)
    }
    val backupPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.inspectBackup(uri)
    }
    if (editing && loaded != null) SettingsEditor(loaded, busy, error,
        onDismiss = { editing = false }, onThemeChange = viewModel::chooseTheme,
        onSave = { value -> viewModel.save(value) { editing = false } })
    if (editingTheme && loaded != null) ThemePicker(loaded.darkMode, busy, error, viewModel::chooseTheme) {
        editingTheme = false
        viewModel.clearError()
    }
    if (editingGoals && loaded != null) LearningGoalsEditor(loaded.dailyGoalMinutes, loaded.weeklyGoalMinutes, busy, error,
        onDismiss = { editingGoals = false },
        onSave = { daily, weekly -> viewModel.saveLearningGoals(daily, weekly) { editingGoals = false } })
    if (editingBackground && loaded != null) FocusBackgroundEditor(loaded, busy, error,
        onChange = { viewModel.save(it) {} },
        onChooseImage = { imagePicker.launch("image/*") },
        onDismiss = { editingBackground = false })
    if (showingBackup) BackupDialog(backupPreview, busy, backupMessage,
        safetyBackups = safetyBackups, onSafetyBackup = viewModel::inspectSafetyBackup,
        onExport = { backupCreator.launch("FocusTrace-backup.zip") },
        onImport = { backupPicker.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) },
        onRestore = viewModel::restoreBackup,
        onCancelImport = viewModel::cancelBackupImport,
        onDismiss = { showingBackup = false })
    BasePage("我的", "找到适合自己的专注节奏") {
        StateContent(state) { settings ->
            Column {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("专注设置", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = { editing = true }, enabled = !busy) { Text("编辑设置") }
                }
                SettingRow(Icons.Outlined.Timer, "番茄时长", "${settings.pomodoroMinutes} 分钟", !busy) { editing = true }
                SettingsDivider()
                SettingRow(Icons.Outlined.Coffee, "休息时长", "${settings.breakMinutes} 分钟", !busy) { editing = true }
                SettingsDivider()
                SettingRow(Icons.Outlined.NotificationsNone, "分心判定", "${settings.distractionThreshold} 秒", !busy) { editing = true }
            }
            Column {
                SettingsSection("学习计划")
                val daily = if (settings.dailyGoalMinutes > 0) learningGoalDuration(settings.dailyGoalMinutes * 60L) else "未开启"
                val weekly = if (settings.weeklyGoalMinutes > 0) learningGoalDuration(settings.weeklyGoalMinutes * 60L) else "未开启"
                SettingRow(Icons.Outlined.Flag, "学习目标", "每日 $daily · 每周 $weekly", !busy) {
                    viewModel.clearError(); editingGoals = true
                }
            }
            Column {
                SettingsSection("自动化")
                SettingSwitch(Icons.Outlined.PlayArrow, "自动开始休息", settings.autoStartBreak, !busy) {
                    viewModel.save(settings.copy(autoStartBreak = it)) {}
                }
                SettingsDivider()
                SettingSwitch(Icons.Outlined.Replay, "自动开始下一轮", settings.autoStartFocus, !busy) {
                    viewModel.save(settings.copy(autoStartFocus = it)) {}
                }
                SettingsDivider()
                SettingSwitch(Icons.Outlined.NotificationsActive, "完成提示音", settings.soundEnabled, !busy) {
                    viewModel.save(settings.copy(soundEnabled = it)) {}
                }
            }
            Column {
                SettingsSection("外观")
                SettingRow(Icons.Outlined.Palette, "主题", settings.darkMode.label, !busy) {
                    viewModel.clearError()
                    editingTheme = true
                }
                SettingsDivider()
                SettingRow(Icons.Outlined.Image, "专注背景", when {
                    !settings.focusBackgroundEnabled -> "已关闭"
                    settings.focusBackgroundCustomPath != null -> "自定义图片"
                    settings.focusBackgroundRandom -> "随机显示内置图片"
                    else -> "固定内置图片"
                }, !busy) { editingBackground = true }
            }
            if (musicViewModel != null) Column {
                SettingsSection("声音")
                SettingRow(Icons.Outlined.MusicNote, "专注音乐", "本地导入 · 音乐平台", true) { editingMusic = true }
            }
            Column {
                SettingsSection("数据")
                SettingRow(Icons.Outlined.FolderOpen, "备份与恢复", "导出或恢复本机记录", !busy) {
                    showingBackup = true
                }
            }
            if (!editing && !editingTheme) error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
        Column {
            SettingsSection("应用")
            AppUpdateEntry()
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
            Text("FocusTrace · 专迹", style = MaterialTheme.typography.titleMedium)
            Text("记录每一次专注，也看见每一次分心。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("数据保存在此设备，无需登录。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SettingsSection(title: String) {
    Text(title, Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun SettingsDivider() {
    HorizontalDivider(Modifier.padding(start = 48.dp), color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
internal fun SettingRow(icon: ImageVector, title: String, value: String, enabled: Boolean,
    modifier: Modifier = Modifier, onClick: () -> Unit) {
    ListItem(modifier = modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
        headlineContent = { Text(title, style = MaterialTheme.typography.bodyLarge) },
        supportingContent = { Text(value, style = MaterialTheme.typography.bodySmall) },
        leadingContent = { Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
        trailingContent = { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) })
}

@Composable
private fun SettingSwitch(icon: ImageVector, title: String, value: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(modifier = Modifier.testTag("profile-$title")
            .toggleable(value, enabled = enabled, role = Role.Switch, onValueChange = onChange),
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
        headlineContent = { Text(title, style = MaterialTheme.typography.bodyLarge) },
        leadingContent = { Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
        trailingContent = {
            Switch(checked = value, onCheckedChange = null, enabled = enabled)
        })
}
