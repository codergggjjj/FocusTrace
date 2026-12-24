package com.focustrace.ui.todo

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.focustrace.data.local.entity.*
import com.focustrace.ui.components.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import java.time.LocalDate
import java.time.ZoneId
import java.io.IOException
import com.focustrace.statistics.*

data class TodoData(val tasks: List<TaskEntity>, val pending: List<TaskEntity>, val activeSession: FocusSessionEntity?, val reportId: Long?,
    val defaultMinutes: Int, val todayFocusSeconds: Long, val todayTaskSessions: Map<Long, Int>)
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class TodoViewModel(private val container: com.focustrace.data.AppContainer) : ViewModel() {
    private val repository = container.taskRepository
    fun start(taskId: Long, onStarted: () -> Unit) {
        if (_busy.value) return
        _busy.value = true
        viewModelScope.launch {
            try {
                container.focusStarter.open(taskId, returnAnyActive = false)
                onStarted()
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: com.focustrace.focus.FocusStartException) { _error.value = e.message }
            catch (e: Exception) { _error.value = "无法开始专注，请重试；当前计时会保留。" }
            finally { _busy.value = false }
        }
    }

    private val todayRange = flow {
        while (currentCoroutineContext().isActive) {
            val zone = ZoneId.systemDefault()
            emit(statisticsRange(LocalDate.now(zone), StatisticsPeriod.DAY, zone))
            delay(60_000)
        }
    }.shareIn(viewModelScope, SharingStarted.WhileSubscribed(replayExpirationMillis = 0), replay = 1)
    private val todayStatistics = todayRange.onEach { repository.refreshRepeats() }.distinctUntilChanged()
        .flatMapLatest { range -> container.statisticsRepository.todoSummary(range).map { range.start to it } }
    private val goalTargets = container.settingsRepository.settings
        .map { it.dailyGoalMinutes to it.weeklyGoalMinutes }.distinctUntilChanged()
    val learningGoals = combine(todayRange.distinctUntilChanged(), goalTargets) { range, targets -> range to targets }
        .flatMapLatest { (range, targets) ->
            container.statisticsRepository.learningGoals(range.start, range.zone, targets.first, targets.second)
        }.asLoadState().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LoadState.Loading)

    fun saveLearningGoals(daily: Int, weekly: Int, done: () -> Unit) = write {
        container.settingsRepository.setLearningGoals(daily, weekly)
        done()
    }

    internal suspend fun claimGoalCelebration(period: StatisticsPeriod, start: LocalDate, targetMinutes: Int): Boolean =
        try {
            container.settingsRepository.claimGoalCelebration(period, start, targetMinutes)
        } catch (_: IOException) {
            false
        }
    val uiState = combine(repository.allTasks, container.database.focusSessionDao().observeLatest(),
        container.database.focusSessionDao().observeLatestValidReportId(), container.settingsRepository.settings,
        todayStatistics) { tasks, session, reportId, settings, statistics ->
        val (date, summary) = statistics
        TodoData(tasks, com.focustrace.data.repository.TaskRepeat.pending(tasks, date), session?.takeIf { it.status in 1..3 }, reportId, settings.pomodoroMinutes,
            summary.focusSeconds, summary.taskSessions)
    }
        .asLoadState().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LoadState.Loading)
    private val _busy = MutableStateFlow(false)
    val busy = _busy.asStateFlow()
    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()
    val manualOverlap = MutableStateFlow(false)
    fun clearManualOverlap() { manualOverlap.value = false }
    fun clearError() { _error.value = null; clearManualOverlap() }
    fun addManual(date: String, start: String, end: String, taskId: Long?, note: String, allowOverlap: Boolean = false, done: () -> Unit) = write {
        container.focusRepository.saveManual(null, date, start, end, taskId, note, allowOverlap)
        done()
    }
    private fun write(action: suspend () -> Unit) {
        if (_busy.value) return
        _busy.value = true
        clearError()
        viewModelScope.launch {
            try { action() } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: com.focustrace.focus.ManualRecordOverlapException) { manualOverlap.value = true }
            catch (e: Exception) { _error.value = "保存失败，请重试。" }
            finally { _busy.value = false }
        }
    }
    fun save(original: TaskEntity?, title: String, minutes: Int, timerType: Int, repeatType: String, studyGoalMinutes: Int, done: () -> Unit) {
        require(title.trim().isNotEmpty() && minutes in 1..1440 && timerType in 0..1)
        write {
            val now = System.currentTimeMillis()
            val task = original?.copy(title = title.trim(), targetMinutes = minutes, repeatType = repeatType, timerType = timerType,
                studyGoalMinutes = studyGoalMinutes, categoryId = null, updatedAt = now)
                ?: TaskEntity(title = title.trim(), targetMinutes = minutes, repeatType = repeatType, timerType = timerType,
                    studyGoalMinutes = studyGoalMinutes, createdAt = now, updatedAt = now)
            if (original == null) repository.insert(task) else repository.update(task)
            done()
        }
    }
    fun toggle(task: TaskEntity) = write { repository.update(task.copy(completed = !task.completed, updatedAt = System.currentTimeMillis())) }
    fun movePending(id: Long, move: com.focustrace.data.repository.TaskMove) = write { repository.movePending(id, move) }
    fun delete(task: TaskEntity, done: () -> Unit) = write { repository.delete(task); done() }
}
