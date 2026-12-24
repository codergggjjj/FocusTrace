package com.focustrace.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import android.net.Uri
import com.focustrace.data.repository.SettingsRepository
import com.focustrace.data.repository.BackupRepository
import com.focustrace.data.repository.BackupPreview
import com.focustrace.data.repository.SafetyBackup
import com.focustrace.data.datastore.UserSettings
import com.focustrace.data.datastore.ThemeMode
import com.focustrace.ui.components.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException

class SettingsViewModel(private val repository: SettingsRepository, private val backup: BackupRepository) : ViewModel() {
    val uiState = repository.settings.asLoadState().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LoadState.Loading)
    private val _busy = MutableStateFlow(false)
    val busy = _busy.asStateFlow()
    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()
    private var importUri: Uri? = null
    private var safetySlot: Int? = null
    private val _safetyBackups = MutableStateFlow<List<SafetyBackup>>(emptyList())
    val safetyBackups = _safetyBackups.asStateFlow()
    private val _backupPreview = MutableStateFlow<BackupPreview?>(null)
    val backupPreview = _backupPreview.asStateFlow()
    private val _backupMessage = MutableStateFlow<String?>(null)
    val backupMessage = _backupMessage.asStateFlow()

    fun exportBackup(uri: Uri) = backupAction {
        val summary = backup.export(uri)
        _backupMessage.value = "备份已保存：${summary.taskCount} 个待办、${summary.sessionCount} 条专注记录。"
    }

    fun loadSafetyBackups() = backupAction { _safetyBackups.value = backup.safetyBackups() }

    fun inspectBackup(uri: Uri) = backupAction {
        _backupPreview.value = backup.inspect(uri)
        importUri = uri
        safetySlot = null
    }

    fun inspectSafetyBackup(copy: SafetyBackup) = backupAction {
        val current = backup.safetyBackups().firstOrNull { it.slot == copy.slot }
            ?: error("安全备份已不存在，请重新选择")
        importUri = null
        safetySlot = current.slot
        _backupPreview.value = current.preview
    }

    fun restoreBackup() {
        val uri = importUri
        val slot = safetySlot
        if (uri == null && slot == null) return
        backupAction {
            val summary = if (slot != null) backup.restoreSafetyBackup(slot) else backup.restore(requireNotNull(uri))
            importUri = null
            safetySlot = null
            _backupPreview.value = null
            _safetyBackups.value = backup.safetyBackups()
            _backupMessage.value = "恢复完成：${summary.taskCount} 个待办、${summary.sessionCount} 条专注记录。恢复前的数据已保存为安全备份。"
        }
    }

    fun cancelBackupImport() {
        if (_busy.value) return
        importUri = null
        safetySlot = null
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
    fun save(value: UserSettings, done: () -> Unit) = changeSettings(done) { repository.update(value) }
    fun chooseTheme(mode: ThemeMode) = changeSettings({}) { repository.setTheme(mode) }
    fun saveLearningGoals(daily: Int, weekly: Int, done: () -> Unit) =
        changeSettings(done) { repository.setLearningGoals(daily, weekly) }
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
