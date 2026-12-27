package com.focustrace

import com.focustrace.statistics.StatisticsPeriod
import com.focustrace.statistics.statisticsRange
import com.focustrace.widget.FocusWidgetModel
import com.focustrace.widget.focusWidgetModels
import com.focustrace.widget.retryWidgetReads
import java.io.IOException
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class FocusWidgetTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val day = LocalDate.of(2026, 1, 5)
    private val range = statisticsRange(day, StatisticsPeriod.DAY, zone)

    @Test fun modelsUseSameDailyGoalAndDoNotLabelYesterdayAsToday() {
        val disabled = FocusWidgetModel(range, 0, 0, null)
        assertEquals("1月5日 · 专注", disabled.dateLabel)
        assertEquals("0m", disabled.duration)
        assertFalse(disabled.goalEnabled)
        assertEquals("未设学习目标", disabled.goalLabel)
        val partial = FocusWidgetModel(range, 4980, 120, 1)
        assertEquals("1h23", partial.duration)
        assertEquals(69, partial.goalPercent)
        assertEquals("目标 2h · 69%", partial.goalLabel)
        assertEquals("专注中 · 打开专迹", partial.statusLabel)
        val reached = partial.copy(completedSeconds = 12000, timerStatus = 2)
        assertEquals(100, reached.goalPercent)
        assertEquals("目标已达成 · 2h", reached.goalLabel)
        assertEquals("已暂停 · 打开专迹", reached.statusLabel)
        assertEquals("休息中 · 打开专迹", reached.copy(timerStatus = 3).statusLabel)
    }

    @Test fun goalAndTimerStatusChangesDoNotResubscribeRoomUntilActualDateOrZoneChange() = runBlocking {
        val ranges = MutableStateFlow(range)
        val goal = MutableStateFlow(0)
        val status = MutableStateFlow<Int?>(null)
        val value = MutableStateFlow(900L)
        var subscriptions = 0
        var cancellations = 0
        val received = Channel<FocusWidgetModel>(Channel.UNLIMITED)
        val job = launch {
            focusWidgetModels(ranges, { flow {
                subscriptions++
                try { emitAll(value) } finally { cancellations++ }
            } }, goal, status).collect { received.send(it) }
        }
        suspend fun next() = withTimeout(2000L) { received.receive() }
        try {
            assertEquals(900L, next().completedSeconds)
            assertEquals(1, subscriptions)
            goal.value = 30
            assertEquals(30, next().targetMinutes)
            status.value = 1
            assertEquals(1, next().timerStatus)
            value.value = 1800
            assertEquals(1800L, next().completedSeconds)
            assertEquals(1, subscriptions)
            ranges.value = range
            assertNull(withTimeoutOrNull(100L) { received.receive() })
            assertEquals(1, subscriptions)

            val nextDay = statisticsRange(day.plusDays(1), StatisticsPeriod.DAY, zone)
            ranges.value = nextDay
            assertEquals(nextDay, next().range)
            assertEquals(2, subscriptions)
            assertEquals(1, cancellations)
            val nextZone = statisticsRange(day.plusDays(1), StatisticsPeriod.DAY, ZoneId.of("UTC"))
            ranges.value = nextZone
            assertEquals(nextZone, next().range)
            assertEquals(3, subscriptions)
        } finally {
            job.cancelAndJoin()
            received.close()
        }
        assertEquals(3, cancellations)
    }

    @Test fun localMidnightRangeIsCalendarBasedOnDstDays() {
        val ny = ZoneId.of("America/New_York")
        val spring = statisticsRange(LocalDate.of(2024, 3, 10), StatisticsPeriod.DAY, ny)
        val fall = statisticsRange(LocalDate.of(2024, 11, 3), StatisticsPeriod.DAY, ny)
        assertEquals(23 * 3600_000L, spring.endMillis - spring.startMillis)
        assertEquals(25 * 3600_000L, fall.endMillis - fall.startMillis)
    }

    @Test fun transientReadRetriesAreFiniteAndUnexpectedFailuresAreNotRetried() = runBlocking {
        var attempts = 0
        var retries = 0
        val recovered = flow {
            attempts++
            if (attempts < 3) throw IOException("temporary")
            emit(42)
        }.retryWidgetReads { retries++ }.single()
        assertEquals(42, recovered)
        assertEquals(3, attempts)
        assertEquals(2, retries)

        attempts = 0
        retries = 0
        val exhausted = runCatching {
            flow<Int> { attempts++; throw IOException("unavailable") }
                .retryWidgetReads { retries++ }.single()
        }.exceptionOrNull()
        assertTrue(exhausted is IOException)
        assertEquals(3, attempts)
        assertEquals(2, retries)

        attempts = 0
        val invalid = runCatching {
            flow<Int> { attempts++; error("bad state") }.retryWidgetReads().single()
        }.exceptionOrNull()
        assertTrue(invalid is IllegalStateException)
        assertEquals(1, attempts)
    }

    @Test fun cancellingWidgetWatchDuringRetryCancelsTheRetry() = runBlocking {
        var attempts = 0
        val retryStarted = CompletableDeferred<Unit>()
        val job = launch {
            flow<Int> { attempts++; throw IOException("temporary") }
                .retryWidgetReads { retryStarted.complete(Unit) }
                .collect {}
        }
        withTimeout(2000L) { retryStarted.await() }
        job.cancelAndJoin()
        assertEquals(1, attempts)
    }
}
