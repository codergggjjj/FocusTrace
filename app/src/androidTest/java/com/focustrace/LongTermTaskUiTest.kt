package com.focustrace

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import com.focustrace.data.local.entity.TaskEntity
import com.focustrace.data.repository.TaskRepeat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class LongTermTaskUiTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun convertDailyOccurrenceRenameAndKeepLifetimeRecords() {
        val container = ApplicationProvider.getApplicationContext<FocusTraceApplication>().container
        val db = container.database
        val dao = db.taskDao()
        val suffix = "-长期验证-${System.nanoTime()}"
        val originalTitle = "web$suffix"
        val renamedTitle = "Web$suffix"
        val today = LocalDate.now()
        val yesterday = today.minusDays(1)
        val created = yesterday.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val now = System.currentTimeMillis()
        val parent = runBlocking {
            container.taskRepository.insert(TaskEntity(title = originalTitle, targetMinutes = 25,
                timerType = 1, repeatType = "DAILY", createdAt = created, updatedAt = now))
        }
        val group = runBlocking { requireNotNull(dao.getTask(parent)?.taskGroupId) }
        var firstId: Long? = null
        var secondId: Long? = null
        try {
            val child = runBlocking {
                dao.update(requireNotNull(dao.getTask(parent)).copy(repeatLastDate = yesterday.toString()))
                dao.refreshRepeats(today, now)
                db.backupDao().tasks().single { it.repeatParentId == parent && it.repeatDate == today.toString() }.id
            }
            runBlocking {
                val focus = container.focusRepository
                focus.saveManual(null, "2024-01-02", "08:00", "09:00", parent, suffix)
                focus.saveManual(null, "2024-01-02", "10:00", "11:30", child, suffix)
                val rows = db.focusSessionDao().getAll().first().filter { it.note == suffix }
                firstId = rows.single { it.taskId == parent }.id
                secondId = rows.single { it.taskId == child }.id
            }
            compose.onNodeWithTag("todo-list").performScrollToNode(hasText(originalTitle))
            compose.onNodeWithText(originalTitle).performClick()
            compose.onNodeWithTag("repeat-LONG_TERM").performScrollTo().performClick()
            compose.onNodeWithText("保存").performClick()
            compose.waitUntil(5000) {
                runBlocking { dao.getAll().first().count { it.taskGroupId == group && it.repeatType == TaskRepeat.LONG_TERM } == 1 }
            }
            val longTerm = runBlocking { dao.getAll().first().single { it.taskGroupId == group } }
            assertEquals(child, longTerm.id)
            assertFalse(longTerm.completed)
            compose.onNodeWithTag("todo-list").performScrollToNode(hasText(originalTitle))
            compose.onNodeWithTag("long-term-task-$child").assertIsDisplayed()
            compose.onNodeWithTag("complete-task-$child").assertDoesNotExist()
            compose.onNodeWithText(originalTitle).performClick()
            compose.onNodeWithText("待办名称").performTextReplacement(renamedTitle)
            compose.onNodeWithText("保存").performClick()
            compose.waitUntil(5000) { runBlocking { dao.getTask(child)?.title == renamedTitle } }
            compose.onNodeWithTag("todo-list").performScrollToNode(hasText(renamedTitle))
            compose.onNodeWithText(renamedTitle).performClick()
            compose.onNodeWithText("学习详情").performScrollTo().performClick()
            compose.waitUntil(5000) { compose.onAllNodesWithTag("task-study-total").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("task-study-total").assertTextEquals("2 小时 30 分")
            compose.onNodeWithTag("task-study-count").assertTextEquals("2 次")
            runBlocking {
                val records = db.focusSessionDao().getAll().first().filter { it.note == suffix }
                assertEquals(setOf(firstId, secondId), records.map { it.id }.toSet())
                assertTrue(records.all { it.taskGroupId == group })
                assertEquals(9000L, records.sumOf { it.focusSeconds })
                assertEquals(1, dao.getAll().first().count { it.taskGroupId == group })
            }
        } finally {
            runBlocking {
                db.focusSessionDao().getAll().first().filter { it.note == suffix }.forEach { db.focusSessionDao().delete(it) }
                db.backupDao().tasks().filter { it.taskGroupId == group || it.title.endsWith(suffix) }.forEach { dao.delete(it) }
            }
        }
    }
}
