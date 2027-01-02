package com.focustrace.ui.statistics

import android.net.Uri
import java.io.OutputStream
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.focustrace.data.repository.StatisticsRepository
import com.focustrace.data.local.entity.TaskEntity
import com.focustrace.statistics.*
import com.focustrace.ui.components.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.time.*

data class StatisticsSelection(val period: StatisticsPeriod, val range: StatisticsRange, val canNext: Boolean, val today: LocalDate)
@OptIn(ExperimentalCoroutinesApi::class)
class StatisticsViewModel(repository: StatisticsRepository,
    private val focusRepository: com.focustrace.data.repository.FocusRepository,
    taskRepository: com.focustrace.data.repository.TaskRepository,
    private val savedState: SavedStateHandle = SavedStateHandle()) : ViewModel() {
    private val taskChoice = MutableStateFlow(TaskChoice(
        savedState.get<String>("statisticsTaskTitle"), savedState.get<String>("statisticsTaskGroupId")))
    internal val chosenTask = taskChoice.asStateFlow()
    val tasks = taskRepository.allTasks
        .onEach { currentTasks ->
            val title = chosenTask.value.title
            val group = chosenTask.value.groupId
            if (title != null || group != null) {
                val selected = if (group != null) currentTasks.filter { it.taskGroupId == group }.minByOrNull { it.id }
                    else currentTasks.firstOrNull { it.title.trim().equals(title, ignoreCase = true) }
                if (selected == null) selectTask(null)
                else if (selected.title.trim() != title || selected.taskGroupId != group) selectTask(selected)
            }
        }
        .asLoadState()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LoadState.Loading)
    private enum class CsvStage { IDLE, PREPARING, PICKER_READY, PICKER_OPEN, WRITING }
    internal data class CsvPickerTicket(val id: Long, val filename: String)
    private var csvStage = CsvStage.IDLE
    private var csvGeneration = 0L
    private var csvPreparation: Job? = null
    private val _csvPickerTicket = MutableStateFlow<CsvPickerTicket?>(null)
    internal val csvPickerTicket = _csvPickerTicket.asStateFlow()
    private val _csvExporting = MutableStateFlow(false)
    val csvExporting = _csvExporting.asStateFlow()
    private val _csvMessage = MutableStateFlow<String?>(null)
    val csvMessage = _csvMessage.asStateFlow()
    private var pendingCsv: FocusCsvExport? = null

    private fun transitionCsvStage(next: CsvStage) {
        csvStage = next
        _csvExporting.value = next != CsvStage.IDLE
    }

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
    fun saveManual(id: Long?, date: String, start: String, end: String, taskId: Long?, note: String, allowOverlap: Boolean = false, clearAssociation: Boolean = false, onSuccess: () -> Unit) =
        changeRecord(onSuccess) {
            focusRepository.saveManual(id, date, start, end, taskId, note, allowOverlap, clearAssociation)
            viewDay(LocalDate.parse(date.trim()))
        }
    fun deleteManual(id: Long, onSuccess: () -> Unit) = changeRecord(onSuccess) { focusRepository.deleteManual(id) }
    fun deleteRecord(id: Long, onSuccess: () -> Unit) = changeRecord(onSuccess) { focusRepository.deleteRecord(id) }
    private val period = savedState.getStateFlow("statisticsPeriod", StatisticsPeriod.DAY.name)
    private val anchor = savedState.getStateFlow<Long?>("statisticsAnchor", null)
    internal val calendarMonthOverride = savedState.getStateFlow<Long?>("statisticsCalendarMonth", null)
    private val reload = MutableStateFlow(0)
    private val calendar = flow {
        while (currentCoroutineContext().isActive) { val zone = ZoneId.systemDefault(); emit(LocalDate.now(zone) to zone); delay(30000) }
    }.distinctUntilChanged()
    private fun selection(periodName: String, day: Long?, today: LocalDate, zone: ZoneId): StatisticsSelection {
        val selected = StatisticsPeriod.valueOf(periodName)
        val range = statisticsRange(day?.let(LocalDate::ofEpochDay) ?: today, selected, zone)
        return StatisticsSelection(selected, range, range.start < statisticsRange(today, selected, zone).start, today)
    }
    val selection = combine(period, anchor, calendar) { p, a, c -> selection(p, a, c.first, c.second) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), selection(period.value, anchor.value, LocalDate.now(), ZoneId.systemDefault()))
    internal data class TaskFilter(val title: String?, val groupId: String?)
    internal data class TaskChoice(val title: String?, val groupId: String?) {
        val filter get() = TaskFilter(title.takeIf { groupId == null }, groupId)
    }
    internal data class DashboardRequest(val selection: StatisticsSelection, val filter: TaskFilter, val revision: Int)
    internal data class HeatmapRequest(val range: StatisticsRange, val filter: TaskFilter, val revision: Int)
    internal data class HeatmapFrame(val request: HeatmapRequest?, val state: LoadState<StatisticsSummary>)

    private val selectedFilter = chosenTask.map { it.filter }.distinctUntilChanged()
    private val resultSharing = SharingStarted.WhileSubscribed(stopTimeoutMillis = 5000, replayExpirationMillis = 0)
    internal val dashboardRequest = combine(selection, selectedFilter, reload) { selected, filter, attempt ->
        DashboardRequest(selected, filter, attempt)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000),
        DashboardRequest(selection.value, chosenTask.value.filter, reload.value))
    internal val dashboardFrame = dashboardRequest.switchStatistics { request ->
        val selected = request.selection
        repository.dashboard(selected.range, selected.period, title = request.filter.title,
            groupId = request.filter.groupId, today = selected.today)
    }.stateIn(viewModelScope, resultSharing, null)

    val uiState = combine(dashboardRequest, dashboardFrame) { request, frame ->
        when {
            frame?.isCurrent(request) == true -> LoadState.Ready(requireNotNull(frame.value))
            frame != null && frame.requested == request && frame.error != null -> LoadState.Error(frame.error)
            else -> LoadState.Loading
        }
    }.stateIn(viewModelScope, resultSharing, LoadState.Loading)

    internal fun calendarMonth(selected: StatisticsSelection, monthOverride: Long?): YearMonth {
        val today = selected.today
        val default = if (selected.period == StatisticsPeriod.YEAR) {
            if (selected.range.start.year == today.year) today
            else selected.range.endExclusive.minusDays(1)
        } else selected.range.start
        return minOf(YearMonth.from(monthOverride?.let(LocalDate::ofEpochDay) ?: default), YearMonth.from(today))
    }
    internal fun heatmapQuery(request: DashboardRequest, monthOverride: Long?): HeatmapRequest? {
        val selected = request.selection
        val range = statisticsRange(calendarMonth(selected, monthOverride).atDay(1), StatisticsPeriod.MONTH, selected.range.zone)
        // Only reuse the dashboard when it represents exactly this calendar month.
        return if (selected.period == StatisticsPeriod.MONTH && selected.range == range) null
        else HeatmapRequest(range, request.filter, request.revision)
    }
    internal val heatmapRequest = combine(dashboardRequest, calendarMonthOverride, ::heatmapQuery).distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000),
            heatmapQuery(dashboardRequest.value, calendarMonthOverride.value))
    fun shiftCalendarMonth(direction: Int) {
        if (direction != -1 && direction != 1) return
        val zone = ZoneId.systemDefault()
        val selected = selection(period.value, anchor.value, LocalDate.now(zone), zone)
        val target = calendarMonth(selected, calendarMonthOverride.value).plusMonths(direction.toLong())
        if (target > YearMonth.from(selected.today)) return
        savedState["statisticsCalendarMonth"] = target.atDay(1).toEpochDay()
    }
    private fun resetCalendarMonth() { savedState.set<Long?>("statisticsCalendarMonth", null) }
    internal val heatmapFrame = heatmapRequest.flatMapLatest { query ->
        if (query == null) flowOf(HeatmapFrame(null, LoadState.Loading))
        else repository.statistics(query.range, taskId = null, title = query.filter.title,
            groupId = query.filter.groupId).asLoadState().map { HeatmapFrame(query, it) }
    }.stateIn(viewModelScope, resultSharing, HeatmapFrame(null, LoadState.Loading))
    // Keep the existing public observation for lifecycle/regression tests.
    val heatmap = combine(heatmapRequest, heatmapFrame) { expected, frame ->
        if (expected != null && frame.request == expected) frame.state else LoadState.Loading
    }.stateIn(viewModelScope, resultSharing, LoadState.Loading)
    fun viewDay(date: LocalDate) {
        if (date > LocalDate.now()) return
        resetCalendarMonth()
        savedState["statisticsAnchor"] = date.toEpochDay()
        savedState["statisticsPeriod"] = StatisticsPeriod.DAY.name
    }
    fun choose(period: StatisticsPeriod) { resetCalendarMonth(); savedState["statisticsAnchor"] = null; savedState["statisticsPeriod"] = period.name }
    fun selectTask(task: TaskEntity?) {
        val choice = TaskChoice(task?.title?.trim(), task?.taskGroupId)
        taskChoice.value = choice
        savedState["statisticsTaskTitle"] = choice.title
        savedState["statisticsTaskGroupId"] = choice.groupId
    }
    fun selectDate(date: LocalDate) {
        if (date <= LocalDate.now()) { resetCalendarMonth(); savedState["statisticsAnchor"] = date.toEpochDay() }
    }
    fun current() { resetCalendarMonth(); savedState["statisticsAnchor"] = null }
    fun shift(direction: Int) {
        val zone = ZoneId.systemDefault()
        val selected = selection(period.value, anchor.value, LocalDate.now(zone), zone)
        if (direction > 0 && !selected.canNext) return
        val next = when (selected.period) {
            StatisticsPeriod.DAY -> selected.range.start.plusDays(direction.toLong())
            StatisticsPeriod.WEEK -> selected.range.start.plusWeeks(direction.toLong())
            StatisticsPeriod.MONTH -> selected.range.start.plusMonths(direction.toLong())
            StatisticsPeriod.YEAR -> selected.range.start.plusYears(direction.toLong())
        }
        resetCalendarMonth()
        savedState["statisticsAnchor"] = next.toEpochDay()
    }
    // Recheck the live request/frame, not just the composable's cached card, at the moment of tapping export.
    internal fun prepareCsvExport(displayed: StatisticsSummary, scope: StatisticsRecordScope) {
        if (csvStage != CsvStage.IDLE || saving.value) return
        val request = dashboardRequest.value
        val zone = ZoneId.systemDefault()
        val latest = selection(period.value, anchor.value, LocalDate.now(zone), zone)
        val frame = dashboardFrame.value
        if (request.selection != latest || request.filter != chosenTask.value.filter ||
            request.revision != reload.value || frame?.isCurrent(request) != true ||
            frame?.value?.current !== displayed) {
            _csvMessage.value = "统计正在更新，请稍后重试。"
            return
        }
        val generation = ++csvGeneration
        _csvMessage.value = null
        transitionCsvStage(CsvStage.PREPARING)
        csvPreparation = viewModelScope.launch {
            val export = try {
                // Capture the exact selected frame before suspension; never substitute a later query result.
                withContext(Dispatchers.Default) { focusCsvExport(displayed, request.selection.period, scope) }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { null }
            if (generation != csvGeneration) return@launch
            if (export == null) {
                _csvMessage.value = "专注记录与统计不一致，请刷新后重试。"
                transitionCsvStage(CsvStage.IDLE)
            } else {
                pendingCsv = export
                transitionCsvStage(CsvStage.PICKER_READY)
                _csvPickerTicket.value = CsvPickerTicket(generation, export.filename)
            }
        }
    }

    /** Consume immediately before the ActivityResult launcher call, in the same main-thread event. */
    internal fun consumeCsvPickerTicket(ticket: CsvPickerTicket): String? {
        if (csvStage != CsvStage.PICKER_READY || _csvPickerTicket.value != ticket) return null
        transitionCsvStage(CsvStage.PICKER_OPEN)
        _csvPickerTicket.value = null
        return ticket.filename
    }

    /** Dismissing the dialog cancels only an unlaunched preparation, not an authorized export write. */
    internal fun cancelCsvPreparation() {
        if (csvStage != CsvStage.PREPARING && csvStage != CsvStage.PICKER_READY) return
        csvGeneration++
        csvPreparation?.cancel()
        pendingCsv = null
        _csvPickerTicket.value = null
        transitionCsvStage(CsvStage.IDLE)
    }

    internal fun clearCsvMessage() { _csvMessage.value = null }

    internal fun csvPickerUnavailable() {
        if (csvStage != CsvStage.PICKER_OPEN) return
        pendingCsv = null
        _csvPickerTicket.value = null
        transitionCsvStage(CsvStage.IDLE)
        _csvMessage.value = "无法打开文件选择器，请重试。"
    }

    internal fun completeCsvExport(uri: Uri?, openOutput: (Uri) -> OutputStream?) {
        if (csvStage != CsvStage.PICKER_OPEN) {
            if (csvStage == CsvStage.IDLE && uri != null) _csvMessage.value = "导出选择已失效，请重新选择专注记录。"
            return
        }
        val export = pendingCsv
        pendingCsv = null
        _csvPickerTicket.value = null
        if (uri == null || export == null) {
            transitionCsvStage(CsvStage.IDLE)
            if (uri != null) _csvMessage.value = "导出选择已失效，请重新选择专注记录。"
            return
        }
        transitionCsvStage(CsvStage.WRITING)
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val output = openOutput(uri) ?: error("无法写入选定文件")
                    output.use { export.write(it) }
                }
                _csvMessage.value = "已导出 ${export.rows.size} 条专注记录。"
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { _csvMessage.value = "CSV 导出失败，请检查保存位置并重试。" }
            finally { transitionCsvStage(CsvStage.IDLE) }
        }
    }

    fun retry() { reload.value += 1 }
}
