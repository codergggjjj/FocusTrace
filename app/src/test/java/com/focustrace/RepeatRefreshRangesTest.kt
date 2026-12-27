package com.focustrace

import com.focustrace.data.local.entity.TaskEntity
import com.focustrace.statistics.*
import com.focustrace.ui.todo.repeatRefreshRanges
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class RepeatRefreshRangesTest {
    @Test fun duplicateDateTicksAndOrdinaryTasksDoNotRefreshRepeatTemplates() = runBlocking {
        val zone = ZoneId.of("Asia/Shanghai")
        val day = LocalDate.of(2026, 12, 27)
        val first = statisticsRange(day, StatisticsPeriod.DAY, zone)
        val next = statisticsRange(day.plusDays(1), StatisticsPeriod.DAY, zone)
        val dates = MutableSharedFlow<StatisticsRange>(replay = 1)
        val tasks = MutableStateFlow<List<TaskEntity>>(emptyList())
        val seen = Channel<StatisticsRange>(Channel.UNLIMITED)
        val job = launch { repeatRefreshRanges(dates, tasks).collect { seen.send(it) } }
        try {
            dates.emit(first)
            assertEquals(first, withTimeout(2000) { seen.receive() })
            repeat(4) { dates.emit(first) }
            val ordinary = TaskEntity(id = 1, title = "ordinary", targetMinutes = 25, createdAt = 1, updatedAt = 1)
            tasks.value = listOf(ordinary)
            assertNull(withTimeoutOrNull(120) { seen.receive() })
            val daily = ordinary.copy(id = 2, title = "daily", repeatType = "DAILY")
            tasks.value = listOf(ordinary, daily)
            assertEquals(first, withTimeout(2000) { seen.receive() })
            tasks.value = listOf(ordinary.copy(completed = true), daily)
            assertNull(withTimeoutOrNull(120) { seen.receive() })
            tasks.value = listOf(daily.copy(sortOrder = 999, updatedAt = 42, completed = true), ordinary)
            assertNull(withTimeoutOrNull(120) { seen.receive() })
            dates.emit(next)
            assertEquals(next, withTimeout(2000) { seen.receive() })
            // A restored or updated repeat template is a meaningful change even on the same day.
            tasks.value = listOf(daily.copy(repeatLastDate = day.minusDays(2).toString()))
            assertEquals(next, withTimeout(2000) { seen.receive() })
        } finally {
            job.cancelAndJoin()
            seen.close()
        }
    }
}
