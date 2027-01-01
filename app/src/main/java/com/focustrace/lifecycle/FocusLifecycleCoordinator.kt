package com.focustrace.lifecycle

import com.focustrace.data.repository.SettingsRepository
import com.focustrace.focus.PomodoroEngine
import com.focustrace.focus.TimerClock
import com.focustrace.focus.TimerInstant
import com.focustrace.focus.snapshot
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*

internal class FocusLifecyclePendingException : IllegalStateException("分心记录尚未保存，正在恢复，请稍后重试。")

internal data class LifecycleTransition(val foreground: Boolean, val exempt: Boolean, val at: TimerInstant,
    var thresholdSeconds: Int? = null, val checkApps: Boolean = false)

/** Application-owned ordered queue; survives page changes and ViewModel cancellation. */
class FocusLifecycleCoordinator internal constructor(
    private val clock: TimerClock,
    scope: CoroutineScope,
    private val applyTransition: suspend (LifecycleTransition) -> Unit,
    private val applyPhoneStudy: suspend (String, Boolean) -> Unit,
    private val waitBeforeRetry: suspend (Long) -> Unit = { delay(it) }
) {
    internal constructor(engine: PomodoroEngine, settings: SettingsRepository, clock: TimerClock,
        tracker: StudyAppTracker) : this(
        clock, CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
        { event ->
            suspend fun leave(at: TimerInstant, phone: String?) {
                val seconds = event.thresholdSeconds ?: settings.settings.first().distractionThreshold
                    .also { event.thresholdSeconds = it }
                engine.onBackground(seconds, at, phone)
            }
            if (event.checkApps || event.foreground || event.exempt) {
                tracker.advance(event.at) { allowed, at ->
                    if (allowed) engine.onScreenExempt(at) else leave(at, null)
                }
                if (!event.checkApps) {
                    tracker.reset()
                    if (event.exempt) engine.onScreenExempt(event.at) else engine.onForeground(event.at)
                }
            } else {
                tracker.reset()
                val phone = settings.phoneStudySession.first()
                val apps = settings.studyApps.first()
                val key = if (apps.isEmpty()) null else engine.focusingKey()
                if (key != null && key != phone && tracker.start(event.at, apps)) {
                    engine.onScreenExempt(event.at)
                } else leave(event.at, phone)
            }
        },
        { key, enabled -> settings.setPhoneStudy(key, enabled) }
    )

    private sealed interface Event {
        data class Transition(val value: LifecycleTransition) : Event
        data class PhoneStudy(val sessionKey: String, val enabled: Boolean, val done: CompletableDeferred<Unit>) : Event
        data class Barrier(val done: CompletableDeferred<Unit>) : Event
        data object Retry : Event
    }
    private val events = Channel<Event>(Channel.UNLIMITED)
    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()

    init {
        scope.launch {
            val pending = ArrayDeque<LifecycleTransition>()
            var retryScheduled = false
            var retryDelay = 1_000L

            // Keep every transition with its original timestamp. On failure the head
            // stays pending, but later requests receive a clear error instead of hanging.
            suspend fun drain() {
                while (pending.isNotEmpty()) {
                    try {
                        applyTransition(pending.first())
                        pending.removeFirst()
                        retryDelay = 1_000L
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        _error.value = FocusLifecyclePendingException().message
                        if (!retryScheduled) {
                            retryScheduled = true
                            val delayMillis = retryDelay
                            retryDelay = (retryDelay * 2).coerceAtMost(30_000L)
                            launch {
                                waitBeforeRetry(delayMillis)
                                events.send(Event.Retry)
                            }
                        }
                        return
                    }
                }
                _error.value = null
            }

            for (event in events) {
                when (event) {
                    is Event.Transition -> {
                        pending.addLast(event.value)
                        if (!retryScheduled) drain()
                    }
                    Event.Retry -> {
                        retryScheduled = false
                        drain()
                    }
                    is Event.Barrier -> {
                        if (pending.isEmpty()) event.done.complete(Unit)
                        else event.done.completeExceptionally(FocusLifecyclePendingException())
                    }
                    is Event.PhoneStudy -> {
                        if (pending.isNotEmpty()) {
                            event.done.completeExceptionally(FocusLifecyclePendingException())
                        } else try {
                            applyPhoneStudy(event.sessionKey, event.enabled)
                            event.done.complete(Unit)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            event.done.completeExceptionally(e)
                        }
                    }
                }
            }
        }
    }

    internal fun checkStudyApps() {
        if (_error.value == null) events.trySend(Event.Transition(
            LifecycleTransition(false, false, clock.snapshot(), checkApps = true)))
    }

    fun transition(foreground: Boolean, exempt: Boolean) {
        events.trySend(Event.Transition(LifecycleTransition(foreground, exempt, clock.snapshot())))
    }

    // Process the switch before a background event that arrives immediately after the tap.
    internal suspend fun setPhoneStudy(sessionKey: String, enabled: Boolean) {
        val done = CompletableDeferred<Unit>()
        events.send(Event.PhoneStudy(sessionKey, enabled, done))
        done.await()
    }

    /** UI actions cannot overtake a transition that has not been saved. */
    suspend fun awaitEvents() {
        val done = CompletableDeferred<Unit>()
        events.send(Event.Barrier(done))
        done.await()
    }
}
