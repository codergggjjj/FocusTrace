package com.focustrace

import com.focustrace.ui.statistics.switchStatistics
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.junit.Assert.*
import org.junit.Test

class StatisticsQueryFrameTest {
    @Test fun oldResultCannotOverrideNewerSelection() = runBlocking {
        val requests = MutableStateFlow(1)
        val frames = mutableListOf<com.focustrace.ui.statistics.StatisticsQueryFrame<Int, String>>()
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            requests.switchStatistics<Int, String> { key -> flow {
                if (key == 2) delay(150)
                emit("result-$key")
            } }.collect { frames.add(it) }
        }
        try {
            withTimeout(2000) { while (frames.none { it.isCurrent(1) }) yield() }
            requests.value = 2
            withTimeout(2000) { while (frames.none { it.requested == 2 && it.loading }) yield() }
            assertEquals("result-1", frames.last().value)
            assertFalse(frames.last().isCurrent(2))
            requests.value = 3
            withTimeout(2000) { while (frames.none { it.isCurrent(3) }) yield() }
            assertFalse(frames.any { it.isCurrent(2) })
            assertEquals("result-3", frames.last().value)
        } finally { job.cancelAndJoin() }
    }

    @Test fun errorsRetainButDisableOldDataAndRetry() = runBlocking {
        val requests = MutableStateFlow(1)
        val frames = mutableListOf<com.focustrace.ui.statistics.StatisticsQueryFrame<Int, Int>>()
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            requests.switchStatistics<Int, Int> { key -> flow {
                if (key == 2) error("query failed")
                emit(key)
            } }.collect { frames.add(it) }
        }
        try {
            withTimeout(2000) { while (frames.none { it.isCurrent(1) }) yield() }
            requests.value = 2
            withTimeout(2000) { while (frames.none { it.requested == 2 && it.error != null }) yield() }
            assertEquals(1, frames.last().value)
            assertFalse(frames.last().isCurrent(2))
            requests.value = 3
            withTimeout(2000) { while (frames.none { it.isCurrent(3) }) yield() }
            assertEquals(3, frames.last().value)
        } finally { job.cancelAndJoin() }
    }
    @Test fun observedResultExpiresAfterLeavingScreen() = runBlocking {
        var storedValue = 1
        val requests = MutableStateFlow(1)
        val observed = requests.switchStatistics<Int, Int> { flow { emit(storedValue); awaitCancellation() } }
            .stateIn(this, SharingStarted.WhileSubscribed(20, 0), null)
        try {
            withTimeout(2000) { observed.first { it?.isCurrent(1) == true } }
            withTimeout(2000) { while (observed.value != null) delay(5) }
            storedValue = 2
            assertNull(observed.value)
            val fresh = withTimeout(2000) { observed.first { it?.isCurrent(1) == true } }
            assertEquals(2, fresh?.value)
        } finally { coroutineContext.cancelChildren() }
    }
}
