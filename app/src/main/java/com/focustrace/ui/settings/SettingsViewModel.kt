package com.focustrace.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import android.net.Uri
import com.focustrace.data.repository.SettingsRepository
import com.focustrace.data.repository.BackupRepository
import com.focustrace.data.repository.BackupPreview
import com.focustrace.data.repository.SafetyBackup
import com.focustrace.data.repository.RestoreSelection
import com.focustrace.data.datastore.UserSettings
import com.focustrace.data.datastore.ThemeMode
import com.focustrace.ui.components.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException

class SettingsViewModel(private val repository: SettingsRepository, private val backup: BackupRepository,
    private val savedState: SavedStateHandle = SavedStateHandle()) : ViewModel() {
    val uiState = repository.settings.asLoadState().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LoadState.Loading)
    private val _busy = MutableStateFlow(false)
    val busy = _busy.asStateFlow()
    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()
    private var importUri: Uri? = null
    private var externalRestore: RestoreSelection? = null
    private var safetyRestore: SafetyBackup? = null
    private var selectedSafetyExport: SafetyBackup? = null
    private val _safetyBackups = MutableStateFlow<List<SafetyBackup>>(emptyList())
    val safetyBackups = _safetyBackups.asStateFlow()
    val backupRecovery = backup.recovery
    fun checkBackupRecovery() = backupAction { backup.checkRecovery() }
    fun keepCurrentAfterRecovery(id: String) = backupAction {
        backup.keepCurrentAfterRecovery(id)
        _safetyBackups.value = backup.safetyBackups()
        _backupMessage.value = "已保留当前数据。"
    }
    fun restorePendingCheckpoint(id: String) = backupAction {
        val summary = backup.restorePendingCheckpoint(id)
        _safetyBackups.value = backup.safetyBackups()
        _backupMessage.value = "已恢复 ${summary.sessionCount} 条专注记录。"
    }
    private val _backupPreview = MutableStateFlow<BackupPreview?>(null)
    val backupPreview = _backupPreview.asStateFlow()
    private val _backupMessage = MutableStateFlow<String?>(null)
    val backupMessage = _backupMessage.asStateFlow()

    fun exportBackup(uri: Uri) = backupAction {
        val summary = backup.export(uri)
        _backupMessage.value = "备份已保存：${summary.taskCount} 个待办、${summary.sessionCount} 条专注记录。"
    }

    fun selectSafetyExport(copy: SafetyBackup): Boolean {
        if (_busy.value || copy.digest == null) return false
        selectedSafetyExport = copy
        _backupMessage.value = null
        return true
    }

    /** The ActivityResult callback may arrive after recreation or while refreshing the list. */
    fun completeSafetyExport(uri: Uri?) {
        val copy = selectedSafetyExport
        selectedSafetyExport = null
        if (copy == null || uri == null) return
        viewModelScope.launch {
            busy.first { !it }
            backupAction {
                val summary = backup.exportSafetyBackup(copy, uri)
                _backupMessage.value = "安全备份已导出：${summary.sessionCount} 条专注记录。"
            }
        }
    }

    fun loadSafetyBackups() = backupAction { backup.checkRecovery(); _safetyBackups.value = backup.safetyBackups() }

    fun inspectBackup(uri: Uri) = backupAction {
        val selection = backup.inspectForRestore(uri)
        importUri = uri
        externalRestore = selection
        safetyRestore = null
        _backupPreview.value = selection.preview
    }

    fun inspectSafetyBackup(copy: SafetyBackup) = backupAction {
        val preview = backup.inspectSafetyForRestore(copy)
        importUri = null
        externalRestore = null
        safetyRestore = copy
        _backupPreview.value = preview
    }

    fun restoreBackup() {
        val uri = importUri
        val external = externalRestore
        val safety = safetyRestore
        if (safety == null && (external == null || uri == null)) return
        backupAction {
            val summary = if (safety != null) backup.restoreSafetyBackup(safety)
            else backup.restore(requireNotNull(uri), requireNotNull(external))
            importUri = null
            externalRestore = null
            safetyRestore = null
            _backupPreview.value = null
            _safetyBackups.value = backup.safetyBackups()
            _backupMessage.value = "恢复完成：${summary.taskCount} 个待办、${summary.sessionCount} 条专注记录。恢复前的数据已保存为安全备份。"
        }
    }

    fun cancelBackupImport() {
        if (_busy.value) return
        importUri = null
        externalRestore = null
        safetyRestore = null
        _backupPreview.value = null
    }

    private fun backupAction(action: suspend () -> Unit) {
        if (_busy.value) return
        _busy.value = true
        _backupMessage.value = null
        viewModelScope.launch {
            try { action() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                _backupMessage.value = when (e) {
                    is IllegalArgumentException, is IllegalStateException -> e.message ?: "备份文件无效"
                    else -> "操作失败，请检查文件并重试。"
                }
            } finally { _busy.value = false }
        }
    }
    private val _timerDraft = MutableStateFlow(TimerSettingsDraft.restore(savedState.get<ArrayList<String>>("timer_settings_draft")))
    internal val timerDraft = _timerDraft.asStateFlow()

    private fun setTimerDraft(value: TimerSettingsDraft?) {
        if (value == null) savedState.remove<ArrayList<String>>("timer_settings_draft")
        else savedState["timer_settings_draft"] = value.saved()
        _timerDraft.value = value
    }

    fun openTimerEditor(settings: UserSettings) {
        if (_busy.value || _timerDraft.value != null) return
        clearError()
        setTimerDraft(TimerSettingsDraft.from(settings))
    }

    internal fun updateTimerDraft(value: TimerSettingsDraft) {
        if (!_busy.value && _timerDraft.value != null) setTimerDraft(value)
    }

    fun cancelTimerEditor() {
        if (_busy.value) return
        setTimerDraft(null)
        clearError()
    }

    fun saveTimerDraft() {
        val value = _timerDraft.value?.takeIf { it.valid } ?: return
        changeSettings({ setTimerDraft(null) }) {
            repository.updateTimerDefaults(value.focus.toInt(), value.rest.toInt(), value.threshold.toInt(),
                value.autoBreak, value.autoFocus, value.sound)
        }
    }

    fun save(value: UserSettings, done: () -> Unit) = changeSettings(done) { repository.update(value) }
    fun chooseTheme(mode: ThemeMode) = changeSettings({}) { repository.setTheme(mode) }
    fun saveFocusRateThreshold(percent: Int, done: () -> Unit) =
        changeSettings(done) { repository.setFocusRateThreshold(percent) }
    fun saveLearningGoals(daily: Int, weekly: Int, done: () -> Unit) =
        changeSettings(done) { repository.setLearningGoals(daily, weekly) }
    internal val studyApps = repository.studyApps
    internal fun setStudyApp(name: String, enabled: Boolean) = changeSettings({}) {
        repository.setStudyApp(name, enabled)
    }
    fun clearError() { _error.value = null }
    private fun changeSettings(done: () -> Unit, action: suspend () -> Unit) {
        if (_busy.value) return
        _busy.value = true
        _error.value = null
        viewModelScope.launch {
            try { action(); done() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { _error.value = "保存失败，请重试。" }
            finally { _busy.value = false }
        }
    }
    fun importBackground(uri: Uri) {
        if (_busy.value) return
        _busy.value = true
        _error.value = null
        viewModelScope.launch {
            try { repository.importBackground(uri) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { _error.value = "图片导入失败，请选择其他图片重试。" }
            finally { _busy.value = false }
        }
    }
}
