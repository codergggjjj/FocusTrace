package com.focustrace

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class RepeatingTaskUiTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    @Test fun customDaysPersistAcrossRecreationAndCanBeDisabled() {
        val dao = ApplicationProvider.getApplicationContext<FocusTraceApplication>().container.database.taskDao()
        val title = "重复设置验证-${System.nanoTime()}"
        try {
            compose.onNodeWithContentDescription("创建待办").performClick()
            compose.onNodeWithText("待办名称").performTextInput(title)
            compose.onNodeWithTag("repeat-DAYS:").performScrollTo().performClick()
            compose.onNodeWithText("保存").assertIsNotEnabled()
            compose.onNodeWithTag("repeat-day-1").performScrollTo().performClick()
            compose.onNodeWithTag("repeat-day-5").performScrollTo().performClick()
            compose.activityRule.scenario.recreate()
            compose.onNodeWithTag("repeat-day-5").performScrollTo().assertIsSelected()
            compose.onNodeWithText("保存").performClick()
            compose.waitUntil(5000) { runBlocking { dao.getAll().first().any { it.title == title } } }
            val task = runBlocking { dao.getAll().first().single { it.title == title } }
            assertEquals("DAYS:15",task.repeatType)
            compose.onNodeWithTag("todo-list").performScrollToNode(hasText(title))
            compose.onNodeWithText(title).performClick()
            compose.onNodeWithTag("repeat-NONE").performScrollTo().performClick()
            compose.onNodeWithText("保存").performClick()
            compose.waitUntil(5000) { runBlocking { dao.getTask(task.id)?.repeatType == "NONE" } }
        } finally { runBlocking { dao.getAll().first().filter { it.title == title }.forEach { dao.delete(it) } } }
    }

    @Test fun taskManagementStopsRuleAndOffersDeleteOnlyThisOccurrence() {
        val app = ApplicationProvider.getApplicationContext<FocusTraceApplication>()
        val dao = app.container.database.taskDao()
        val title = "重复任务管理-${System.nanoTime()}"
        val date = java.time.LocalDate.now()
        val yesterday = date.minusDays(1)
        val at = yesterday.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val root = runBlocking {
            val id = app.container.taskRepository.insert(com.focustrace.data.local.entity.TaskEntity(
                title = title, targetMinutes = 25, repeatType = "DAILY", createdAt = at, updatedAt = at))
            dao.update(dao.getTask(id)!!.copy(repeatLastDate = yesterday.toString()))
            dao.refreshRepeats(date, at)
            id
        }
        try {
            val child = runBlocking { dao.getAll().first().single { it.repeatParentId == root } }
            compose.waitUntil(5000) { compose.onAllNodesWithTag("manage-tasks").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("manage-tasks").performClick()
            compose.onNodeWithTag("manage-task-list").performScrollToNode(hasTestTag("manage-delete-${child.id}"))
            compose.onNodeWithTag("manage-delete-${child.id}").performClick()
            compose.onNodeWithTag("delete-occurrence").assertIsDisplayed().performClick()
            compose.waitUntil(5000) { runBlocking { dao.getTask(child.id)?.archived == true } }
            assertEquals("DAILY", runBlocking { dao.getTask(root)!!.repeatType })
            compose.onNodeWithTag("manage-task-list").performScrollToNode(hasTestTag("manage-stop-repeat-$root"))
            compose.onNodeWithTag("manage-stop-repeat-$root").performClick()
            compose.onNodeWithText("取消").performClick()
            assertEquals(false, runBlocking { dao.getTask(root)!!.archived })
            compose.onNodeWithTag("manage-stop-repeat-$root").performClick()
            compose.onNodeWithTag("stop-repeat-confirm").performClick()
            compose.waitUntil(5000) { runBlocking { dao.getTask(root)?.archived == true } }
            runBlocking { dao.refreshRepeats(date.plusDays(1), at + 1000) }
            assertEquals(0, runBlocking { dao.getAll().first().count { it.repeatParentId == root || it.id == root } })
        } finally {
            runBlocking { dao.identityTasks().filter { it.title == title }.forEach { dao.delete(it) } }
        }
    }
}
