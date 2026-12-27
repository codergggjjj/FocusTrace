package com.focustrace

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.focustrace.data.local.FocusTraceDatabase
import com.focustrace.data.local.entity.FocusSessionEntity
import com.focustrace.data.local.entity.TaskEntity
import com.focustrace.data.repository.FocusRepository
import com.focustrace.data.repository.StatisticsRepository
import com.focustrace.statistics.StatisticsRange
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.cancel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.SavedStateHandle
import com.focustrace.ui.todo.TaskStudyViewModel
import com.focustrace.ui.components.LoadState
import com.focustrace.data.repository.TaskRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class TaskStudyRepositoryTest {
    @Test fun taskScopeThresholdLifetimeAndManualChangesStayConsistent() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), FocusTraceDatabase::class.java).build()
        try {
            val task = TaskEntity(title = "任务 A", targetMinutes = 25, createdAt = 1, updatedAt = 1)
            val id = db.taskDao().insert(task)
            val other = db.taskDao().insert(task.copy(title = "任务 B"))
            val today = LocalDate.of(2024, 10, 1)
            val zone = ZoneId.systemDefault()
            val start = today.atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
            val dao = db.focusSessionDao()
            suspend fun insert(seconds: Long, taskId: Long = id, at: Long = start, status: Int = 4, source: String = "TIMER") =
                dao.insert(FocusSessionEntity(taskId = taskId, type = 1, startTime = at, endTime = at + seconds * 1000,
                    plannedSeconds = 0, focusSeconds = seconds, status = status, source = source, taskTitleSnapshot = "旧名称"))
            insert(600)
            val manual = insert(1200, source = "MANUAL")
            insert(1800, at = today.minusDays(40).atTime(10, 0).atZone(zone).toInstant().toEpochMilli())
            insert(300); insert(299); insert(7200, taskId = other); insert(3600, status = 1)
            val repository = StatisticsRepository(dao)
            val range = StatisticsRange(today.minusDays(6), today.plusDays(1), zone)
            val summary = repository.taskStudy(id, range).first()
            assertEquals(3600L, summary.focusSeconds)
            assertEquals(3, summary.sessions.size)
            assertEquals(2, summary.recordsByDay.size)
            assertEquals(7, summary.trend.days.size)
            assertEquals(1800L, summary.trend.totals.focusSeconds)
            assertEquals(6, summary.trend.days.count { it.totals.focusSeconds == 0L })
            assertEquals(dao.observeTaskFocusSeconds(id).first(), summary.focusSeconds)
            db.taskDao().update(task.copy(id = id, title = "新名称"))
            assertEquals("旧名称", repository.taskStudy(id, range).first().sessions.first().taskTitleSnapshot)
            val focus = FocusRepository(dao, db.distractionDao())
            focus.saveManual(manual, today.toString(), "10:00", "11:00", id, "延长学习", allowOverlap = true)
            assertEquals(6000L, repository.taskStudy(id, range).first().focusSeconds)
            focus.saveManual(manual, today.toString(), "10:00", "11:00", other, "改绑待办", allowOverlap = true)
            assertEquals(2400L, repository.taskStudy(id, range).first().focusSeconds)
            focus.deleteManual(manual)
            assertEquals(7200L, repository.taskStudy(other, range).first().focusSeconds)
        } finally { db.close() }
    }
    @Test fun rollingWindowSwitchReusesLifetimeObservationAndUpdatesBothWindows() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), FocusTraceDatabase::class.java).build()
        val real = db.focusSessionDao()
        val realTasks = db.taskDao()
        val recordSubscriptions = java.util.concurrent.atomic.AtomicInteger()
        val taskSubscriptions = java.util.concurrent.atomic.AtomicInteger()
        val dao = object : com.focustrace.data.local.dao.FocusSessionDao by real {
            override fun observeTaskStatistics(taskId: Long) =
                real.observeTaskStatistics(taskId).onStart { recordSubscriptions.incrementAndGet() }
        }
        val taskDao = object : com.focustrace.data.local.dao.TaskDao by realTasks {
            override fun getAll() = realTasks.getAll().onStart { taskSubscriptions.incrementAndGet() }
        }
        val id = realTasks.insert(TaskEntity(title = "滚动窗口", targetMinutes = 25, createdAt = 1, updatedAt = 1))
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        suspend fun add(day: LocalDate, hour: Int, minute: Int, seconds: Long): Long {
            val start = day.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()
            return real.insert(FocusSessionEntity(taskId = id, taskTitleSnapshot = "滚动窗口",
                type = 1, plannedSeconds = 0, startTime = start, endTime = start + seconds * 1000,
                focusSeconds = seconds, status = 4))
        }
        val recent = add(today.minusDays(1), 10, 0, 3600)
        add(today.minusDays(10), 10, 0, 7200)
        add(today.minusDays(40), 10, 0, 600)
        add(today.minusDays(7), 23, 58, 600)
        val vm = TaskStudyViewModel(id, StatisticsRepository(dao), TaskRepository(taskDao),
            FocusRepository(real, db.distractionDao()), SavedStateHandle())
        try {
            suspend fun value(days: Int, lifetime: Long, recentSeconds: Long) = withTimeout(5000) {
                (vm.uiState.first { it is LoadState.Ready && it.value.days == days &&
                    it.value.summary.focusSeconds == lifetime && it.value.recentSeconds == recentSeconds } as LoadState.Ready).value
            }
            val first = value(7, 12000, 4080)
            assertEquals(first.recentSeconds, first.dailySeconds.sum())
            assertEquals(2, first.activeDays)
            repeat(20) { index ->
                val days = if (index % 2 == 0) 30 else 7
                vm.chooseDays(days)
                val current = value(days, 12000, if (days == 30) 11400 else 4080)
                assertEquals(days, current.summary.trend.days.size)
                assertEquals(4, current.summary.sessions.size)
                assertEquals(current.recentSeconds, current.dailySeconds.sum())
            }
            assertEquals(1, recordSubscriptions.get())
            assertEquals(1, taskSubscriptions.get())
            real.update(requireNotNull(real.getSession(recent)).copy(focusSeconds = 3000))
            value(7, 11400, 3480)
            vm.chooseDays(30)
            value(30, 11400, 10800)
            assertEquals(1, recordSubscriptions.get())
            assertEquals(1, taskSubscriptions.get())
        } finally {
            vm.viewModelScope.cancel()
            db.close()
        }
    }
}
