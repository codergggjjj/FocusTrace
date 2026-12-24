package com.focustrace.lifecycle

import com.focustrace.focus.TimerClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class FocusLifecycleCoordinatorTest {
    @Test fun failedTransitionRejectsWaitingActionsAndRecoversInOriginalOrder() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob())
        val scheduled = Channel<Long>(Channel.UNLIMITED)
        val retry = Channel<Unit>(Channel.UNLIMITED)
        var now = 1000L
        val clock = object : TimerClock {
            override fun wall() = now
            override fun elapsed() = now
            override fun boot() = 1
        }
        var failing = true
        var attempts = 0
        val saved = mutableListOf<Long>()
        var phoneChanges = 0
        val coordinator = FocusLifecycleCoordinator(clock, scope, { event ->
            attempts++
            if (failing) error("injected storage failure")
            saved += event.at.wall
        }, { _, _ -> phoneChanges++ }, { delay ->
            scheduled.send(delay)
            retry.receive()
        })
        try {
            coordinator.transition(foreground = false, exempt = false)
            assertEquals(1000L, withTimeout(1000) { scheduled.receive() })
            now = 2000L
            coordinator.transition(foreground = false, exempt = true)
            now = 3000L
            coordinator.transition(foreground = true, exempt = false)
            repeat(3) {
                assertTrue(withTimeout(1000) { runCatching { coordinator.awaitEvents() }.exceptionOrNull() }
                    is FocusLifecyclePendingException)
            }
            assertTrue(withTimeout(1000) {
                runCatching { coordinator.setPhoneStudy("1:1000", true) }.exceptionOrNull()
            } is FocusLifecyclePendingException)
            assertNotNull(coordinator.error.value)
            assertEquals(1, attempts) // User actions must not cause a new retry storm.
            assertEquals(0, phoneChanges)
            retry.send(Unit)
            assertEquals(2000L, withTimeout(1000) { scheduled.receive() })
            assertEquals(2, attempts)
            failing = false
            retry.send(Unit)
            withTimeout(1000) { coordinator.error.first { it == null } }
            withTimeout(1000) { coordinator.awaitEvents() }
            assertEquals(listOf(1000L, 2000L, 3000L), saved)
            assertEquals(5, attempts)
            withTimeout(1000) { coordinator.setPhoneStudy("1:1000", true) }
            assertEquals(1, phoneChanges)
        } finally {
            scope.cancel()
        }
    }
}
