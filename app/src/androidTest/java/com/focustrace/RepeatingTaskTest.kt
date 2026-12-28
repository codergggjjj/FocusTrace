package com.focustrace

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.focustrace.data.local.FocusTraceDatabase
import com.focustrace.data.local.entity.TaskEntity
import com.focustrace.data.repository.*
import com.focustrace.data.datastore.UserSettings
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate

class RepeatingTaskTest {
    @get:Rule val migration = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), FocusTraceDatabase::class.java, emptyList())
    @Test fun migrationPreservesOldTasksAndFocusRecords() {
        migration.createDatabase("repeat-migration", 7).apply {
            execSQL("INSERT INTO tasks (id,title,targetMinutes,completed,repeatType,createdAt,updatedAt,timerType) VALUES (1,'旧待办',25,1,'NONE',1,2,1)")
            execSQL("INSERT INTO focus_sessions (id,taskId,type,startTime,endTime,plannedSeconds,focusSeconds,distractionCount,distractionSeconds,status) VALUES (1,1,1,1000,601000,0,600,0,0,4)")
            close()
        }
        migration.runMigrationsAndValidate("repeat-migration", 8, true, FocusTraceDatabase.Migration7To8).apply {
            query("SELECT title,completed,timerType,repeatLastDate,repeatParentId,repeatDate FROM tasks").use {
                assertTrue(it.moveToFirst()); assertEquals("旧待办", it.getString(0)); assertEquals(1,it.getInt(1)); assertEquals(1,it.getInt(2))
                for (i in 3..5) assertTrue(it.isNull(i))
            }
            query("SELECT taskId,focusSeconds FROM focus_sessions").use { assertTrue(it.moveToFirst()); assertEquals(1,it.getLong(0)); assertEquals(600,it.getLong(1)) }
            close()
        }
    }
    @Test fun rulesRespectWeekendsLeapDaysAndValidation() {
        assertTrue(TaskRepeat.due("DAILY", LocalDate.of(2024,2,29)))
        assertFalse(TaskRepeat.due("WEEKDAYS", LocalDate.of(2026,10,4)))
        assertTrue(TaskRepeat.due("WEEKDAYS", LocalDate.of(2026,10,5)))
        assertTrue(TaskRepeat.due("DAYS:17", LocalDate.of(2026,10,4)))
        assertFalse(TaskRepeat.due("DAYS:17", LocalDate.of(2026,10,6)))
        listOf("DAYS:", "DAYS:11", "DAYS:8", "UNKNOWN").forEach { assertFalse(TaskRepeat.valid(it)) }
    }
    @Test fun generationIsAtomicSkipsMissedDaysAndPreservesCompletion() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), FocusTraceDatabase::class.java).build()
        try {
            val dao = db.taskDao()
            val original = TaskEntity(title="阅读", targetMinutes=25, completed=true, repeatType="DAILY",
                repeatLastDate="2026-09-30", createdAt=1, updatedAt=1, timerType=1)
            val id = dao.insert(original)
            val day = LocalDate.of(2026,10,4)
            coroutineScope { repeat(4) { launch { dao.refreshRepeats(day, 10) } } }
            val rows = dao.getAll().first()
            assertEquals(2, rows.size)
            val child = rows.single { it.repeatParentId == id }
            assertEquals("2026-10-04",child.repeatDate); assertEquals(1,child.timerType); assertFalse(child.completed)
            assertTrue(dao.getTask(id)!!.completed)
            // A stale edit must not reset the generation cursor.
            dao.updateKeepingRepeatCursor(original.copy(id=id,title="读书"))
            dao.delete(child)
            dao.refreshRepeats(day, 11)
            assertEquals(1,dao.getAll().first().size)
            dao.refreshRepeats(day.minusDays(1), 12)
            assertEquals(1,dao.getAll().first().size)
            dao.refreshRepeats(day.plusDays(1), 13)
            assertEquals("读书",dao.getAll().first().single { it.repeatParentId == id }.title)
            dao.updateKeepingRepeatCursor(dao.getTask(id)!!.copy(repeatType="NONE"))
            dao.refreshRepeats(day.plusDays(2), 14)
            assertEquals(2,dao.getAll().first().size)
            dao.delete(dao.getTask(id)!!)
            dao.refreshRepeats(day.plusDays(3), 15)
            assertEquals(1,dao.getAll().first().size)
        } finally { db.close() }
    }
    @Test fun pendingHidesOldCopiesAndCollapsesMatchingRulesWithoutDeletingHistory() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), FocusTraceDatabase::class.java).build()
        try {
            val dao = db.taskDao()
            val date = LocalDate.of(2026, 12, 15)
            val root = TaskEntity(title = "编译原理", targetMinutes = 25, repeatType = "DAILY",
                createdAt = 1, updatedAt = 1, repeatLastDate = "2026-12-13")
            val first = dao.insert(root)
            val second = dao.insert(root)
            val plain = dao.insert(root.copy(repeatType = "NONE"))
            val old = root.copy(repeatType = "NONE", repeatParentId = first, repeatDate = "2026-12-14")
            dao.insert(old)
            val copy = old.copy(repeatDate = date.toString())
            dao.insert(copy)
            dao.insert(copy.copy(repeatParentId = second))
            val today = TaskRepeat.pending(dao.getAll().first(), date)
            assertEquals(2, today.size)
            assertTrue(today.any { it.id == plain })
            dao.update(today.single { it.id != plain }.copy(completed = true))
            assertEquals(listOf(plain), TaskRepeat.pending(dao.getAll().first(), date).map { it.id })
            val tomorrow = date.plusDays(1)
            repeat(2) { dao.refreshRepeats(tomorrow, 3) }
            val rows = dao.getAll().first()
            assertEquals(7, rows.size)
            assertEquals(1, rows.count { it.repeatDate == tomorrow.toString() })
            assertEquals(2, TaskRepeat.pending(rows, tomorrow).size)
            assertEquals(2, TaskRepeat.pending(rows + copy.copy(id = 99, timerType = 1), date).size)
        } finally { db.close() }
    }

    @Test fun backupPreservesRepeatCursorAndAcceptsOlderTasks() {
        val task = TaskEntity(id=1,title="阅读",targetMinutes=25,createdAt=1,updatedAt=1,
            repeatType="DAILY",repeatLastDate="2026-10-04")
        val child = task.copy(id=2,repeatType="NONE",repeatLastDate=null,repeatParentId=1,repeatDate="2026-10-04")
        val data = BackupData(1,emptyList(),listOf(task,child),emptyList(),emptyList(),UserSettings(),null)
        assertEquals(data.tasks,BackupFormat.decode(BackupFormat.encode(data),null).tasks)
        val old = org.json.JSONObject(BackupFormat.encode(data.copy(tasks=listOf(task.copy(repeatType="NONE")))))
        old.getJSONArray("tasks").getJSONObject(0).apply { remove("repeatLastDate");remove("repeatParentId");remove("repeatDate") }
        assertNull(BackupFormat.decode(old.toString(),null).tasks.single().repeatLastDate)
    }

    @Test fun rolledBackCursorNeverDuplicatesExistingOccurrenceOrBlocksOtherTemplates() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), FocusTraceDatabase::class.java).build()
        try {
            val dao = db.taskDao()
            val date = LocalDate.of(2026, 12, 26)
            val rule = TaskEntity(title = "Reading", repeatType = "DAILY", targetMinutes = 25,
                createdAt = 1, updatedAt = 1, repeatLastDate = date.minusDays(1).toString())
            val a = dao.insert(rule.copy(title = "Existing"))
            val archived = dao.insert(rule.copy(title = "Archived"))
            val complete = dao.insert(rule.copy(title = "Complete"))
            val independent = dao.insert(rule.copy(title = "Other"))
            val duplicateRoot = dao.insert(rule.copy(title = "Existing"))
            val occurrence = rule.copy(repeatType = "NONE", repeatLastDate = null, repeatDate = date.toString())
            // The existing copy may have belonged to another equivalent template.
            dao.insert(occurrence.copy(title = "Existing", repeatParentId = duplicateRoot))
            dao.insert(occurrence.copy(title = "Archived", repeatParentId = archived, archived = true))
            dao.insert(occurrence.copy(title = "Complete", repeatParentId = complete, completed = true))
            repeat(2) { dao.refreshRepeats(date, 10L + it) }
            val children = db.backupDao().tasks().filter { it.repeatDate == date.toString() }
            assertEquals(4, children.size)
            assertEquals(setOf(duplicateRoot, archived, complete, independent), children.mapNotNull { it.repeatParentId }.toSet())
            for (id in listOf(a, archived, complete, independent, duplicateRoot)) {
                assertEquals(date.toString(), dao.getTask(id)!!.repeatLastDate)
            }
        } finally { db.close() }
    }

    @Test fun stopRepeatArchivesUnfinishedCopiesAndEquivalentRulesWithoutLosingHistory() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), FocusTraceDatabase::class.java).build()
        try {
            val dao = db.taskDao()
            val sessions = db.focusSessionDao()
            val date = LocalDate.of(2026, 12, 28)
            val group = TaskIdentity.newGroup()
            val root = TaskEntity(title = "Read", repeatType = "DAILY", targetMinutes = 25,
                createdAt = 1, updatedAt = 1, repeatLastDate = date.minusDays(1).toString(), taskGroupId = group)
            val first = dao.insert(root)
            val second = dao.insert(root.copy(title = " read ", completed = true))
            val independent = dao.insert(root.copy(repeatType = "WEEKDAYS"))
            val plain = dao.insert(root.copy(repeatType = "NONE"))
            val child = root.copy(repeatType = "NONE", repeatLastDate = null,
                repeatParentId = first, repeatDate = date.toString())
            val current = dao.insert(child)
            val old = dao.insert(child.copy(repeatParentId = second, repeatDate = date.minusDays(1).toString()))
            val completed = dao.insert(child.copy(repeatDate = date.minusDays(2).toString(), completed = true))
            val start = com.focustrace.statistics.statisticsRange(date, com.focustrace.statistics.StatisticsPeriod.DAY,
                java.time.ZoneId.systemDefault()).startMillis
            val recorded = com.focustrace.data.local.entity.FocusSessionEntity(taskId = old,
                taskTitleSnapshot = "read", taskGroupId = group, type = 1, startTime = start,
                endTime = start + 600_000L, plannedSeconds = 0, focusSeconds = 600, status = 4)
            val session = sessions.insert(recorded)
            val distraction = com.focustrace.data.local.entity.DistractionEventEntity(sessionId = session,
                backgroundTime = start, foregroundTime = start + 5000, durationSeconds = 5)
            db.distractionDao().insert(distraction)

            // Deleting just one occurrence must leave both rules running.
            dao.archiveTask(current)
            assertFalse(dao.getTask(first)!!.archived)
            assertEquals("DAILY", dao.getTask(second)!!.repeatType)
            dao.refreshRepeats(date.plusDays(1), 3L)
            assertEquals(1, dao.getAll().first().count { it.repeatDate == date.plusDays(1).toString()
                && it.repeatParentId in setOf(first, second) })
            // Stop from a previously generated copy, alongside a possible automatic refresh.
            coroutineScope {
                launch { dao.stopRepeating(old, 4L) }
                launch { dao.refreshRepeats(date.plusDays(2), 5L) }
            }
            dao.refreshRepeats(date.plusDays(3), 6L)
            dao.stopRepeating(first, 7L) // idempotent
            val all = dao.identityTasks()
            assertTrue(dao.getTask(first)!!.archived)
            assertEquals("NONE", dao.getTask(second)!!.repeatType)
            assertTrue(dao.getTask(second)!!.completed && !dao.getTask(second)!!.archived)
            assertTrue(all.filter { it.repeatParentId in setOf(first, second) && !it.completed }.all { it.archived })
            assertFalse(dao.getTask(completed)!!.archived)
            assertFalse(dao.getTask(plain)!!.archived)
            assertFalse(dao.getTask(independent)!!.archived)
            assertTrue(all.any { it.repeatParentId == independent && it.repeatDate == date.plusDays(3).toString() })
            assertEquals(recorded.copy(id = session), sessions.getSession(session))
            assertEquals(5L, db.backupDao().distractions().single().durationSeconds)
        } finally { db.close() }
    }

    @Test fun stoppingRuleWhileItsOccurrenceIsTimingIsRejected() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), FocusTraceDatabase::class.java).build()
        try {
            val dao = db.taskDao()
            val root = TaskEntity(title = "Running", repeatType = "DAILY", targetMinutes = 25,
                createdAt = 1, updatedAt = 1, repeatLastDate = "2026-12-27")
            val id = dao.insert(root)
            val child = dao.insert(root.copy(repeatType = "NONE", repeatLastDate = null,
                repeatParentId = id, repeatDate = "2026-12-28"))
            val session = db.focusSessionDao().insert(com.focustrace.data.local.entity.FocusSessionEntity(
                taskId = child, taskTitleSnapshot = "Running", type = 1, startTime = 1000,
                plannedSeconds = 0, focusSeconds = 0, status = 1))
            try {
                dao.stopRepeating(id, 5)
                fail("Active timer must be protected")
            } catch (_: IllegalStateException) { }
            assertFalse(dao.getTask(id)!!.archived)
            assertFalse(dao.getTask(child)!!.archived)
            assertEquals(1, db.focusSessionDao().getSession(session)!!.status)
        } finally { db.close() }
    }
}
