package com.focustrace

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.focustrace.data.datastore.UserSettings
import com.focustrace.data.local.FocusTraceDatabase
import com.focustrace.data.local.entity.DistractionEventEntity
import com.focustrace.data.local.entity.FocusSessionEntity
import com.focustrace.data.local.entity.TaskEntity
import com.focustrace.data.repository.*
import com.focustrace.statistics.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class LongTermTaskIdentityTest {
    @get:Rule val migration = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(), FocusTraceDatabase::class.java, emptyList()
    )

    @Test fun migrationGroupsExistingTasksOccurrencesAndOrphansWithoutRewritingRecords() {
        val name = "task-identity-v10-migration"
        migration.createDatabase(name, 10).apply {
            execSQL("INSERT INTO tasks (id,title,targetMinutes,completed,repeatType,createdAt,updatedAt) VALUES (1,'web',25,0,'DAILY',1,2)")
            execSQL("INSERT INTO tasks (id,title,targetMinutes,completed,repeatType,createdAt,updatedAt,repeatParentId,repeatDate) VALUES (2,'Web',25,1,'NONE',1,2,1,'2026-01-01')")
            execSQL("INSERT INTO tasks (id,title,targetMinutes,completed,repeatType,createdAt,updatedAt) VALUES (3,'other',25,0,'NONE',1,2)")
            execSQL("INSERT INTO focus_sessions (id,taskId,type,startTime,endTime,plannedSeconds,focusSeconds,distractionCount,distractionSeconds,status,taskTitleSnapshot) VALUES (1,1,1,1000,601000,0,600,0,0,4,'old')")
            execSQL("INSERT INTO focus_sessions (id,taskId,type,startTime,endTime,plannedSeconds,focusSeconds,distractionCount,distractionSeconds,status,taskTitleSnapshot) VALUES (2,NULL,1,1000,901000,0,900,0,0,4,' WEB ')")
            execSQL("INSERT INTO focus_sessions (id,taskId,type,startTime,endTime,plannedSeconds,focusSeconds,distractionCount,distractionSeconds,status,taskTitleSnapshot) VALUES (3,NULL,1,1000,901000,0,900,0,0,4,'自由专注')")
            close()
        }
        migration.runMigrationsAndValidate(name, 11, true, FocusTraceDatabase.Migration10To11).apply {
            val groups = query("SELECT taskGroupId FROM tasks ORDER BY id").use { cursor ->
                buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }
            }
            assertEquals(3, groups.size)
            assertNotNull(groups[0])
            assertEquals(groups[0], groups[1])
            assertNotEquals(groups[0], groups[2])
            query("SELECT id,taskId,focusSeconds,taskTitleSnapshot,taskGroupId FROM focus_sessions ORDER BY id").use {
                assertTrue(it.moveToNext()); assertEquals(1L,it.getLong(0)); assertEquals(1L,it.getLong(1))
                assertEquals(600L,it.getLong(2)); assertEquals("old",it.getString(3)); assertEquals(groups[0],it.getString(4))
                assertTrue(it.moveToNext()); assertTrue(it.isNull(1)); assertEquals(groups[0],it.getString(4))
                assertTrue(it.moveToNext()); assertTrue(it.isNull(4))
            }
            close()
        }
    }

    @Test fun conversionRenamingAndBackupRetainAllHistoryAndStopRepeatGeneration() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), FocusTraceDatabase::class.java).build()
        try {
            val tasks = db.taskDao()
            val repository = TaskRepository(tasks)
            val sessions = db.focusSessionDao()
            val stats = StatisticsRepository(sessions)
            val date = LocalDate.now().minusDays(1)
            val zone = ZoneId.systemDefault()
            val day = statisticsRange(date, StatisticsPeriod.DAY, zone)
            val start = day.startMillis
            val task = TaskEntity(title="web",targetMinutes=25,repeatType="DAILY",createdAt=1,updatedAt=1)
            val root = tasks.insert(task.copy(repeatLastDate=date.minusDays(1).toString()))
            tasks.refreshRepeats(date,2)
            val child = tasks.getAll().first().single { it.repeatParentId == root }
            val other = repository.insert(task.copy(title=" Web ",repeatType="NONE",createdAt=3,updatedAt=3))
            val unrelated = repository.insert(task.copy(title="Android",repeatType="NONE"))
            val base = FocusSessionEntity(type=1,startTime=start,endTime=start+600_000L,
                plannedSeconds=0,focusSeconds=600,status=4)
            val first = sessions.insert(base.copy(taskId=root, taskTitleSnapshot="web"))
            val second = sessions.insert(base.copy(taskId=child.id, taskTitleSnapshot="web",source="MANUAL"))
            val orphan = sessions.insert(base.copy(taskTitleSnapshot=" WEB "))
            val free = sessions.insert(base.copy(taskTitleSnapshot="自由专注"))
            sessions.insert(base.copy(taskId=unrelated, taskTitleSnapshot="Android"))
            db.distractionDao().insert(DistractionEventEntity(sessionId=first,backgroundTime=start,foregroundTime=start+10_000L,durationSeconds=10))

            repository.update(tasks.getTask(child.id)!!.copy(repeatType=TaskRepeat.LONG_TERM,title="Web"))
            val canonical = tasks.getTask(child.id)!!
            assertNotNull(canonical.taskGroupId)
            assertNull(canonical.repeatParentId)
            assertFalse(canonical.completed)
            assertTrue(tasks.getTask(root)!!.archived)
            assertTrue(tasks.getTask(other)!!.archived)
            repeat(3) { tasks.refreshRepeats(date.plusDays(it+1L),10L+it) }
            assertEquals(4,db.backupDao().tasks().size)
            assertEquals(setOf(child.id,unrelated),TaskRepeat.pending(tasks.getAll().first(),date.plusDays(5)).map { it.id }.toSet())
            repository.update(canonical.copy(completed=true))
            assertFalse(tasks.getTask(child.id)!!.completed)
            try {
                repository.insert(task.copy(title="web",repeatType="DAILY"))
                fail("A second active repeat must not shadow the long-term task")
            } catch (_: IllegalArgumentException) { }

            val study = stats.taskStudy(child.id,day).first()
            assertEquals(1800L,study.focusSeconds)
            assertEquals(setOf(first,second,orphan),study.sessions.map { it.id }.toSet())
            assertEquals(setOf("Web"),study.recordTitles.values.toSet())
            assertEquals(1800L,study.trend.totals.focusSeconds)
            assertEquals(3,stats.todoSummary(day).first().taskSessions[child.id])
            assertEquals("web",sessions.getSession(first)!!.taskTitleSnapshot)
            assertNull(sessions.getSession(free)!!.taskGroupId)

            repository.update(tasks.getTask(child.id)!!.copy(title="前端"))
            assertEquals(canonical.taskGroupId,tasks.getTask(child.id)!!.taskGroupId)
            assertEquals(1800L,stats.dashboard(day,StatisticsPeriod.DAY,title="前端").first().current.totals.focusSeconds)
            assertEquals("前端",stats.taskStudy(child.id,day).first().recordTitles[first])
            assertEquals(0L,stats.statistics(day,null,"web").first().totals.focusSeconds)
            assertEquals(1800L,stats.dashboard(day,StatisticsPeriod.DAY,title="obsolete title",groupId=canonical.taskGroupId).first().current.totals.focusSeconds)
            assertEquals(10L,db.backupDao().distractions().single().durationSeconds)
            val data=BackupData(1,db.backupDao().categories(),db.backupDao().tasks(),db.backupDao().sessions(),
                db.backupDao().distractions(),UserSettings(),null)
            assertEquals(data,BackupFormat.decode(BackupFormat.encode(data),null))

            val manual = FocusRepository(sessions,db.distractionDao())
            manual.saveManual(second,date.toString(),"10:00","10:20",unrelated,"",allowOverlap=true)
            assertEquals(1200L,stats.taskStudy(child.id,day).first().focusSeconds)
            assertEquals(tasks.getTask(unrelated)!!.taskGroupId,sessions.getSession(second)!!.taskGroupId)
            repository.update(tasks.getTask(child.id)!!.copy(repeatType="NONE"))
            assertFalse(tasks.getTask(child.id)!!.archived)
            assertTrue(tasks.getTask(root)!!.archived)
        } finally { db.close() }
    }

    @Test fun mergingDifferentGroupsWaitsForActiveTimerAndKeepsIdentityInAutoRounds() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), FocusTraceDatabase::class.java).build()
        try {
            val tasks = db.taskDao()
            val repository = TaskRepository(tasks)
            val sessions = db.focusSessionDao()
            val a = repository.insert(TaskEntity(title="A",targetMinutes=25,repeatType=TaskRepeat.LONG_TERM,createdAt=1,updatedAt=1))
            val b = repository.insert(TaskEntity(title="B",targetMinutes=25,createdAt=1,updatedAt=1))
            val firstGroup = tasks.getTask(a)!!.taskGroupId
            val secondGroup = tasks.getTask(b)!!.taskGroupId
            assertNotEquals(firstGroup,secondGroup)
            val clock = PomodoroTest.Clock()
            val engine = com.focustrace.focus.PomodoroEngine(db,clock)
            engine.start(b,600,10,autoBreak=true,autoFocus=true)
            assertEquals(secondGroup,sessions.latest()!!.taskGroupId)
            try {
                repository.update(tasks.getTask(a)!!.copy(title="B"))
                fail("Merging into a group with a live timer must wait")
            } catch (_: IllegalStateException) { }
            assertEquals("A",tasks.getTask(a)!!.title)
            clock.advance(600_000)
            assertEquals(3,engine.refresh()!!.status)
            clock.advance(10_000)
            val next = engine.refresh()!!
            assertEquals(1,next.status)
            assertEquals(secondGroup,next.taskGroupId)
            engine.finish()

            repository.update(tasks.getTask(a)!!.copy(title="B"))
            assertEquals(firstGroup,tasks.getTask(a)!!.taskGroupId)
            assertEquals(firstGroup,tasks.getTask(b)!!.taskGroupId)
            assertTrue(tasks.getTask(b)!!.archived)
            assertEquals(listOf(a),tasks.getAll().first().map { it.id })
            assertTrue(db.backupDao().sessions().all { it.taskGroupId == firstGroup })
            assertEquals(2,db.backupDao().sessions().size)
        } finally { db.close() }
    }

    @Test fun oldBackupImportsGroupIdentitiesAndExcludesFreeFocus() {
        val task = TaskEntity(id=1,title="Web",targetMinutes=25,repeatType="DAILY",createdAt=1,updatedAt=1)
        val session=FocusSessionEntity(id=1,taskId=1,type=1,startTime=1,endTime=601001,plannedSeconds=0,focusSeconds=600,status=4,taskTitleSnapshot="old")
        val old=JSONObject(BackupFormat.encode(BackupData(1,emptyList(),listOf(task),listOf(session,
            session.copy(id=2,taskId=null,taskTitleSnapshot="web"),
            session.copy(id=3,taskId=null,taskTitleSnapshot="自由专注")),emptyList(),UserSettings(),null))).apply {
            put("version",1)
            getJSONArray("tasks").getJSONObject(0).apply { remove("taskGroupId"); remove("archived") }
            val items=getJSONArray("sessions")
            for(i in 0 until items.length()) items.getJSONObject(i).remove("taskGroupId")
        }
        val restored=BackupFormat.decode(old.toString(),null)
        assertNotNull(restored.tasks.single().taskGroupId)
        assertEquals(restored.tasks.single().taskGroupId,restored.sessions[0].taskGroupId)
        assertEquals(restored.sessions[0].taskGroupId,restored.sessions[1].taskGroupId)
        assertNull(restored.sessions[2].taskGroupId)
        assertEquals("old",restored.sessions[0].taskTitleSnapshot)
    }

    @Test fun orphanManualEditPreservesGroupUnlessExplicitlyUnlinked() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), FocusTraceDatabase::class.java).build()
        try {
            val tasks = db.taskDao()
            val taskId = TaskRepository(tasks).insert(TaskEntity(title = "web", targetMinutes = 25,
                createdAt = 1, updatedAt = 1))
            val group = requireNotNull(tasks.getTask(taskId)?.taskGroupId)
            val sessions = db.focusSessionDao()
            val repo = FocusRepository(sessions, db.distractionDao())
            repo.saveManual(null, "2024-05-01", "10:00", "11:00", taskId, "")
            val record = sessions.getAll().first().single()
            tasks.delete(requireNotNull(tasks.getTask(taskId)))
            assertNull(sessions.getSession(record.id)!!.taskId)
            repo.saveManual(record.id, "2024-05-01", "10:00", "11:00", null, "新备注")
            assertEquals(group, sessions.getSession(record.id)!!.taskGroupId)
            repo.saveManual(record.id, "2024-05-01", "10:00", "11:00", null, "解除关联", clearAssociation = true)
            assertNull(sessions.getSession(record.id)!!.taskGroupId)
            assertNull(sessions.getSession(record.id)!!.taskTitleSnapshot)
            assertEquals(3600L, sessions.getSession(record.id)!!.focusSeconds)
        } finally { db.close() }
    }

    @Test fun completionOfLegacyOccurrenceDoesNotRewriteGroupTitle() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), FocusTraceDatabase::class.java).build()
        try {
            val dao = db.taskDao()
            val first = dao.insert(TaskEntity(title = "Web", targetMinutes = 25, repeatType = "DAILY",
                createdAt = 1, updatedAt = 1, taskGroupId = "legacy-group"))
            val child = dao.insert(TaskEntity(title = "旧名称", targetMinutes = 25, createdAt = 2, updatedAt = 2,
                repeatParentId = first, repeatDate = "2024-01-01", taskGroupId = "legacy-group"))
            val repo = TaskRepository(dao)
            repo.setCompleted(child, true)
            assertEquals("Web", dao.getTask(first)!!.title)
            assertEquals("旧名称", dao.getTask(child)!!.title)
            assertTrue(dao.getTask(child)!!.completed)
            assertEquals("legacy-group", dao.getTask(child)!!.taskGroupId)
        } finally { db.close() }
    }

    @Test fun settingsEditPreservesHistoricalNamesButExplicitRenameUpdatesGroup() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), FocusTraceDatabase::class.java).build()
        try {
            val dao = db.taskDao()
            val root = dao.insert(TaskEntity(title = "编译原理", targetMinutes = 25, repeatType = "DAILY",
                createdAt = 1, updatedAt = 1, taskGroupId = "legacy-group"))
            val child = dao.insert(TaskEntity(title = "编译原理第三章", targetMinutes = 25, createdAt = 2, updatedAt = 2,
                repeatParentId = root, repeatDate = "2024-01-01", taskGroupId = "legacy-group"))
            val repo = TaskRepository(dao)
            val record = db.focusSessionDao().insert(FocusSessionEntity(taskId = child, taskGroupId = "legacy-group",
                taskTitleSnapshot = "旧快照", type = 1, plannedSeconds = 0, startTime = 1, endTime = 601001,
                focusSeconds = 600, status = 4))
            repo.update(dao.getTask(child)!!.copy(targetMinutes = 45))
            assertEquals("编译原理", dao.getTask(root)!!.title)
            assertEquals("编译原理第三章", dao.getTask(child)!!.title)
            assertEquals(45, dao.getTask(child)!!.targetMinutes)
            repo.update(dao.getTask(child)!!.copy(title = "编译"))
            assertEquals("编译", dao.getTask(root)!!.title)
            assertEquals("编译", dao.getTask(child)!!.title)
            assertEquals("旧快照", db.focusSessionDao().getSession(record)!!.taskTitleSnapshot)
            assertEquals("legacy-group", dao.getTask(root)!!.taskGroupId)
        } finally { db.close() }
    }

    @Test fun duplicateLongTermTasksNeverSilentlyReplaceSettingsOrHistory() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), FocusTraceDatabase::class.java).build()
        try {
            val dao = db.taskDao()
            val repo = TaskRepository(dao)
            val task = TaskEntity(title = "Android", targetMinutes = 45, repeatType = TaskRepeat.LONG_TERM,
                studyGoalMinutes = 6000, createdAt = 1, updatedAt = 1)
            val first = repo.insert(task)
            val other = repo.insert(task.copy(title = "Web"))
            val regular = repo.insert(task.copy(title = "Regular", repeatType = "NONE"))
            val before = db.backupDao().tasks()
            assertTrue(runCatching { repo.insert(task.copy(title = " android ", studyGoalMinutes = 0)) }.exceptionOrNull() is IllegalArgumentException)
            assertTrue(runCatching { repo.update(dao.getTask(other)!!.copy(title = "Android")) }.exceptionOrNull() is IllegalArgumentException)
            assertTrue(runCatching { repo.update(dao.getTask(regular)!!.copy(title = "Android", repeatType = TaskRepeat.LONG_TERM)) }.exceptionOrNull() is IllegalArgumentException)
            assertEquals(before, db.backupDao().tasks())
            assertEquals(6000, dao.getTask(first)!!.studyGoalMinutes)
            assertFalse(dao.getTask(first)!!.archived)
            repo.update(dao.getTask(first)!!.copy(studyGoalMinutes = 7200))
            assertEquals(7200, dao.getTask(first)!!.studyGoalMinutes)
        } finally { db.close() }
    }
}
