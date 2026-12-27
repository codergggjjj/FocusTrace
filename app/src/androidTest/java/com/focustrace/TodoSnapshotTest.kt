package com.focustrace

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.focustrace.data.local.FocusTraceDatabase
import com.focustrace.data.local.dao.FocusSessionDao
import com.focustrace.data.local.entity.FocusSessionEntity
import com.focustrace.data.local.entity.TaskEntity
import com.focustrace.data.repository.StatisticsRepository
import com.focustrace.statistics.StatisticsPeriod
import com.focustrace.statistics.statisticsRange
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicInteger

class TodoSnapshotTest {
    @Test fun sharedVisibleTasksUpdateWithOneAggregateSubscription() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), FocusTraceDatabase::class.java).build()
        try {
            val actual = db.focusSessionDao()
            val totals = AtomicInteger()
            val visible = AtomicInteger()
            val tasks = AtomicInteger()
            val dao = object : FocusSessionDao by actual {
                override fun observeVisibleTasks() = actual.observeVisibleTasks().onStart { visible.incrementAndGet() }
                override fun observeTaskTotals(start: Long, end: Long) =
                    actual.observeTaskTotals(start, end).onStart { totals.incrementAndGet() }
            }
            val taskDao = db.taskDao()
            val repository = StatisticsRepository(dao)
            val day = LocalDate.of(2026, 12, 26)
            val range = statisticsRange(day, StatisticsPeriod.DAY, ZoneId.of("Asia/Shanghai"))
            val a = taskDao.insert(TaskEntity(title = "Web", targetMinutes = 25, createdAt = 1, updatedAt = 1))
            val b = taskDao.insert(TaskEntity(title = "web", targetMinutes = 25, createdAt = 2, updatedAt = 2))
            val start = range.startMillis + 3600000
            actual.insert(FocusSessionEntity(taskId = a, taskTitleSnapshot = "Web", type = 1, plannedSeconds = 0,
                startTime = start, endTime = start + 600000, focusSeconds = 600, status = 4))
            val output = Channel<com.focustrace.data.repository.TodoDaySnapshot>(Channel.UNLIMITED)
            val job = launch {
                repository.todoDaySnapshot(range, taskDao.getAll().onStart { tasks.incrementAndGet() })
                    .collect { output.send(it) }
            }
            try {
                val initial = withTimeout(5000) { output.receive() }
                assertEquals(day, initial.date)
                assertEquals(setOf(a, b), initial.tasks.map { it.id }.toSet())
                assertEquals(mapOf(a to 600L, b to 600L), initial.summary.taskSeconds)
                assertEquals(600L, initial.summary.focusSeconds)
                assertEquals(repository.todoSummary(range).first(), initial.summary)
                // Compatibility entry above intentionally starts a separate subscription.
                assertEquals(1, visible.get())
                assertEquals(2, totals.get())
                taskDao.update(initial.tasks.single { it.id == b }.copy(completed = true))
                val changed = withTimeout(5000) {
                    var item = output.receive()
                    while (item.pending.any { it.id == b }) item = output.receive()
                    item
                }
                assertEquals(mapOf(a to 600L, b to 600L), changed.summary.taskSeconds)
                actual.insert(FocusSessionEntity(taskId = null, type = 1, plannedSeconds = 0,
                    startTime = start + 900000, endTime = start + 1800000, focusSeconds = 900, status = 4))
                val updated = withTimeout(5000) {
                    var item = output.receive()
                    while (item.summary.focusSeconds != 1500L) item = output.receive()
                    item
                }
                assertEquals(mapOf(a to 600L, b to 600L), updated.summary.taskSeconds)
                assertEquals(1, tasks.get())
                assertEquals(1, visible.get())
                assertEquals(2, totals.get())
            } finally { job.cancelAndJoin(); output.cancel() }
        } finally { db.close() }
    }
}