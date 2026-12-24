package com.focustrace.ui.statistics

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.focustrace.data.repository.StatisticsRepository
import com.focustrace.statistics.*
import com.focustrace.ui.components.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.time.*

data class StatisticsSelection(val period: StatisticsPeriod, val range: StatisticsRange, val canNext: Boolean)
@OptIn(ExperimentalCoroutinesApi::class)
class StatisticsViewModel(repository: StatisticsRepository,
    private val focusRepository: com.focustrace.data.repository.FocusRepository,
    taskRepository: com.focustrace.data.repository.TaskRepository,
    private val savedState: SavedStateHandle = SavedStateHandle()) : ViewModel() {
    val selectedTitle = savedState.getStateFlow<String?>("statisticsTaskTitle", null)
    val tasks = taskRepository.allTasks
        .onEach { currentTasks ->
            val selected = selectedTitle.value
            if (selected != null && currentTasks.none { it.title.trim() == selected }) selectTask(null)
        }
        .asLoadState()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LoadState.Loading)
    val saving = MutableStateFlow(false)
    val editError = MutableStateFlow<String?>(null)
    val manualOverlap = MutableStateFlow(false)
    fun clearManualOverlap() { manualOverlap.value = false }
    fun clearEditError() { editError.value = null; clearManualOverlap() }
    private fun changeRecord(onSuccess: () -> Unit, action: suspend () -> Unit) {
        if (saving.value) return
        saving.value = true
        clearEditError()
        viewModelScope.launch {
            try { action(); onSuccess() }
            catch (e: CancellationException) { throw e }
            catch (_: com.focustrace.focus.ManualRecordOverlapException) { manualOverlap.value = true }
            catch (e: Exception) { editError.value = e.message ?: "保存失败，请重试" }
            finally { saving.value = false }
        }
    }
    fun saveManual(id: Long?, date: String, start: String, end: String, taskId: Long?, note: String, allowOverlap: Boolean = false, onSuccess: () -> Unit) =
        changeRecord(onSuccess) {
            focusRepository.saveManual(id, date, start, end, taskId, note, allowOverlap)
            viewDay(LocalDate.parse(date.trim()))
        }
    fun deleteManual(id: Long, onSuccess: () -> Unit) = changeRecord(onSuccess) { focusRepository.deleteManual(id) }
    fun deleteRecord(id: Long, onSuccess: () -> Unit) = changeRecord(onSuccess) { focusRepository.deleteRecord(id) }
    private val period = savedState.getStateFlow("statisticsPeriod", StatisticsPeriod.DAY.name)
    private val anchor = savedState.getStateFlow<Long?>("statisticsAnchor", null)
    private val reload = MutableStateFlow(0)
    private val calendar = flow {
        while (currentCoroutineContext().isActive) { val zone = ZoneId.systemDefault(); emit(LocalDate.now(zone) to zone); delay(30000) }
    }.distinctUntilChanged()
    private fun selection(periodName: String, day: Long?, today: LocalDate, zone: ZoneId): StatisticsSelection {
        val selected = StatisticsPeriod.valueOf(periodName)
        val range = statisticsRange(day?.let(LocalDate::ofEpochDay) ?: today, selected, zone)
        return StatisticsSelection(selected, range, range.start < statisticsRange(today, selected, zone).start)
    }
    val selection = combine(period, anchor, calendar) { p, a, c -> selection(p, a, c.first, c.second) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), selection(period.value, anchor.value, LocalDate.now(), ZoneId.systemDefault()))
    val uiState = combine(selection, selectedTitle, reload) { selected, title, _ -> selected to title }
        .flatMapLatest { (selected, title) ->
        repository.dashboard(selected.range, selected.period, title = title).asLoadState()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LoadState.Loading)
    val heatmap = combine(selection, selectedTitle, reload) { selected, title, attempt ->
        val today = LocalDate.now(selected.range.zone)
        val monthAnchor = if (selected.period == StatisticsPeriod.YEAR) {
            if (selected.range.start.year == today.year) today.withDayOfMonth(1)
            else selected.range.endExclusive.minusMonths(1).withDayOfMonth(1)
        } else selected.range.start
        // The screen already has the entire matching month in its current dashboard.
        if (selected.period == StatisticsPeriod.MONTH) null
        else Triple(statisticsRange(monthAnchor, StatisticsPeriod.MONTH, selected.range.zone), title, attempt)
    }.distinctUntilChanged().flatMapLatest { query ->
        if (query == null) flowOf<LoadState<StatisticsSummary>>(LoadState.Loading)
        else repository.statistics(query.first, taskId = null, title = query.second).asLoadState()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LoadState.Loading)
    fun viewDay(date: LocalDate) {
        savedState["statisticsAnchor"] = date.toEpochDay()
        savedState["statisticsPeriod"] = StatisticsPeriod.DAY.name
    }
    fun choose(period: StatisticsPeriod) { savedState["statisticsAnchor"] = null; savedState["statisticsPeriod"] = period.name }
    fun selectTask(title: String?) { savedState["statisticsTaskTitle"] = title }
    fun selectDate(date: LocalDate) {
        if (date <= LocalDate.now()) savedState["statisticsAnchor"] = date.toEpochDay()
    }
    fun current() { savedState["statisticsAnchor"] = null }
    fun shift(direction: Int) {
        if (direction > 0 && !selection.value.canNext) return
        val selected = selection.value
        val next = when (selected.period) {
            StatisticsPeriod.DAY -> selected.range.start.plusDays(direction.toLong())
            StatisticsPeriod.WEEK -> selected.range.start.plusWeeks(direction.toLong())
            StatisticsPeriod.MONTH -> selected.range.start.plusMonths(direction.toLong())
            StatisticsPeriod.YEAR -> selected.range.start.plusYears(direction.toLong())
        }
        savedState["statisticsAnchor"] = next.toEpochDay()
    }
    fun retry() { reload.value += 1 }
}
