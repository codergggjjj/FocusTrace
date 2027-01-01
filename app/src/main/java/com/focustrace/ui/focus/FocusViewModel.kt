package com.focustrace.ui.focus

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.focustrace.data.AppContainer
import com.focustrace.data.datastore.UserSettings
import com.focustrace.data.local.entity.*
import com.focustrace.focus.MusicSource
import com.focustrace.focus.phoneStudyKey
import com.focustrace.lifecycle.FocusLifecyclePendingException
import com.focustrace.notification.FocusTimerService
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

data class FocusUiState(val ready: Boolean = false, val session: FocusSessionEntity? = null,
    val tasks: List<TaskEntity> = emptyList(), val settings: UserSettings = UserSettings(),
    val distractions: List<DistractionEventEntity> = emptyList(), val lifecycleError: String? = null,
    val busy: Boolean = false, val error: String? = null, val backgroundId: String? = null,
    val phoneStudySession: String? = null, val notificationError: String? = null) {
    val phoneStudyEnabled: Boolean get() = session?.phoneStudyKey?.let { it == phoneStudySession } == true
}
data class TimerUiState(val remainingSeconds: Long = 0, val elapsedSeconds: Long = 0)
class FocusViewModel(private val container: AppContainer) : ViewModel() {
    private val engine = container.pomodoro
    internal val studyApps = container.settingsRepository.studyApps
    internal fun setStudyApp(name: String, enabled: Boolean) = action {
        container.settingsRepository.setStudyApp(name, enabled)
    }
    private val _state = MutableStateFlow(FocusUiState())
    val uiState = _state.asStateFlow()
    private val _timer = MutableStateFlow(TimerUiState())
    val timer = _timer.asStateFlow()
    internal val focusRate = container.focusRate.sample
    val audioState = combine(container.focusAudioRepository.library, container.focusAudioPlayer.state) { library, playback ->
        FocusAudioUiState(library, playback)
    }.catch { emit(FocusAudioUiState(message = "无法读取音乐列表，请重试")) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), FocusAudioUiState())
    private val externalMusic = container.externalMusic
    val externalAudioState = externalMusic.state

    fun refreshExternalAudio() = externalMusic.refresh()

    fun playLocalTrack(id: String) = container.focusAudioPlayer.playTrack(id)

    fun selectExternalTrack(id: Long) = externalMusic.selectQueueItem(id)

    fun selectMusicSource(source: MusicSource) = externalMusic.select(source, pauseCurrentPlayback = true)

    fun toggleAudio() {
        if (externalAudioState.value.source == MusicSource.LOCAL) container.focusAudioPlayer.toggle()
        else externalMusic.toggle()
    }

    fun previousAudio() {
        if (externalAudioState.value.source == MusicSource.LOCAL) container.focusAudioPlayer.previous()
        else externalMusic.previous()
    }

    fun nextAudio() {
        if (externalAudioState.value.source == MusicSource.LOCAL) container.focusAudioPlayer.next()
        else externalMusic.next()
    }
    init {
        viewModelScope.launch {
            uiState.map { state ->
                Triple(state.session?.id, state.session?.status in listOf(1, 2, 3), state.settings)
            }.distinctUntilChanged().collectLatest { (id, active, settings) ->
                val background = try {
                    when {
                        !active || id == null || !settings.focusBackgroundEnabled -> null
                        settings.focusBackgroundCustomPath != null -> settings.focusBackgroundCustomPath
                        settings.focusBackgroundRandom && settings.focusBackgroundIds.isNotEmpty() ->
                            container.settingsRepository.imageForSession(id)
                        !settings.focusBackgroundRandom -> settings.focusBackgroundSelectedId
                        else -> null
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    _state.update { it.copy(error = "无法加载专注背景") }
                    null
                }
                _state.update { it.copy(backgroundId = background) }
            }
        }
        viewModelScope.launch {
            container.lifecycle.error.collect { message -> _state.update { it.copy(lifecycleError = message) } }
        }
        viewModelScope.launch {
            FocusTimerService.startError.collect { message -> _state.update { it.copy(notificationError = message) } }
        }
        viewModelScope.launch {
            container.settingsRepository.phoneStudySession.collect { key ->
                _state.update { it.copy(phoneStudySession = key) }
            }
        }
        viewModelScope.launch {
            uiState.map { it.session?.id }.distinctUntilChanged().collectLatest { id ->
                if (id == null) _state.update { it.copy(distractions = emptyList()) }
                else container.focusRepository.distractionsFor(id)
                    .catch { _state.update { it.copy(error = "无法读取分心记录") } }
                    .collect { events -> _state.update { it.copy(distractions = events) } }
            }
        }
        viewModelScope.launch {
            combine(container.settingsRepository.settings, container.taskRepository.allTasks) { settings, tasks -> settings to tasks }
                .catch { _state.update { it.copy(error = "无法读取设置或待办") } }
                .collect { (settings, tasks) -> _state.update { it.copy(settings = settings, tasks = tasks) } }
        }
        viewModelScope.launch {
            container.database.focusSessionDao().observeLatest().distinctUntilChanged()
                .retryWhen { cause, _ ->
                    if (cause is CancellationException) throw cause
                    _state.update { it.copy(error = "无法恢复专注记录，请重试") }
                    delay(1000)
                    true
                }.collectLatest { session ->
                publishSession(session)
                // Room changes replace the persisted anchor. Between emissions the UI
                // only computes the display; the service handles deadline transitions.
                do {
                    if (_state.value.session != session) break
                    val elapsed = updateTimer(session)
                    if (!FocusTimerService.isReconciling && _state.value.lifecycleError == null)
                        container.focusRate.check(session)
                    if (session == null || session.status !in listOf(1, 3) || session.backgroundWall != null) break
                    // If the foreground service could not start or has stopped,
                    // the open page still reconciles a due deadline.
                    if (!FocusTimerService.isReconciling && !_state.value.busy &&
                        engine.needsAdvance(session, elapsed) && _state.value.lifecycleError == null) {
                        try { refresh() } catch (e: CancellationException) { throw e }
                        catch (_: FocusLifecyclePendingException) { /* The ordered queue will recover. */ }
                        catch (_: Exception) { _state.update { it.copy(error = "无法恢复专注记录，请重试") } }
                        if (_state.value.session != session) break
                    }
                    delay(1000)
                } while (isActive)
            }
        }
    }
    private suspend fun refresh() {
        container.lifecycle.awaitEvents()
        publishSession(engine.refresh())
    }
    private suspend fun publishSession(s: FocusSessionEntity?) {
        updateTimer(s)
        _state.update { it.copy(ready = true, session = s) }
        container.focusRate.onSessionChanged(s)
    }
    private fun updateTimer(s: FocusSessionEntity?): Long {
        val total = if (s?.status == 3) s.restSeconds else s?.plannedSeconds ?: 0
        val elapsed = s?.let(engine::elapsed) ?: 0
        val remaining = if (s == null || s.status == 4) 0 else ((total * 1000 - elapsed).coerceAtLeast(0) + 999) / 1000
        _timer.value = TimerUiState(remaining, elapsed / 1000)
        return elapsed
    }
    private fun action(
        waitForLifecycle: Boolean = true,
        failureMessage: String = "操作失败，请重试；待办可能已被删除。",
        block: suspend () -> Unit
    ) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true, error = null) }
        viewModelScope.launch {
            try {
                if (waitForLifecycle) container.lifecycle.awaitEvents()
                block()
                refresh()
            } catch (e: CancellationException) { throw e }
            catch (_: FocusLifecyclePendingException) {
                _state.update { it.copy(error = "计时操作未确认，请查看当前状态后重试。") }
            }
            catch (e: Exception) { _state.update { it.copy(error = failureMessage) } }
            finally { _state.update { it.copy(busy = false) } }
        }
    }
    fun start(taskId: Long?, minutes: Int, rest: Int) = action {
        require(minutes in 1..1440 && rest in 1..1440)
        val settings = _state.value.settings
        engine.start(taskId, minutes * 60L, rest * 60L, settings.autoStartBreak, settings.autoStartFocus)
        container.startTimerNotification()
    }
    fun startStopwatch(taskId: Long?) = action { engine.startStopwatch(taskId); container.startTimerNotification() }
    fun setThreshold(seconds: Int) = action { container.settingsRepository.setDistractionThreshold(seconds) }
    fun setFocusRateThreshold(percent: Int) = action { container.settingsRepository.setFocusRateThreshold(percent) }
    fun setPhoneStudy(enabled: Boolean) {
        val sessionKey = _state.value.session?.phoneStudyKey ?: return
        action(waitForLifecycle = false, failureMessage = "无法切换手机学习模式，请重试。") {
            container.lifecycle.setPhoneStudy(sessionKey, enabled)
        }
    }
    fun pause() = action { engine.pause() }
    fun resume() = action { engine.resume() }
    fun finish() = action { engine.finish() }
    fun rest() = action { engine.rest(); container.startTimerNotification() }
}
