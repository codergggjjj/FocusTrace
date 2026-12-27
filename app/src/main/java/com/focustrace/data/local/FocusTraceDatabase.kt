package com.focustrace.data.local
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.focustrace.data.local.dao.*
import com.focustrace.data.local.entity.*
@Database(entities = [CategoryEntity::class, TaskEntity::class, FocusSessionEntity::class, DistractionEventEntity::class], version = 11, exportSchema = true)
abstract class FocusTraceDatabase : RoomDatabase() {
    abstract fun taskDao(): TaskDao
    abstract fun categoryDao(): CategoryDao
    abstract fun focusSessionDao(): FocusSessionDao
    abstract fun distractionDao(): DistractionDao
    abstract fun backupDao(): BackupDao
    companion object {
        val Migration10To11 = object : androidx.room.migration.Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks ADD COLUMN taskGroupId TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE tasks ADD COLUMN archived INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE focus_sessions ADD COLUMN taskGroupId TEXT DEFAULT NULL")
                db.execSQL("CREATE INDEX index_tasks_taskGroupId ON tasks(taskGroupId)")
                db.execSQL("CREATE INDEX index_focus_sessions_taskGroupId ON focus_sessions(taskGroupId)")
                val tasks = db.query("SELECT id, title, repeatParentId FROM tasks").use { cursor ->
                    buildList {
                        while (cursor.moveToNext()) add(com.focustrace.data.repository.TaskIdentity.LegacyTask(
                            cursor.getLong(0), cursor.getString(1), if (cursor.isNull(2)) null else cursor.getLong(2)))
                    }
                }
                val groups = com.focustrace.data.repository.TaskIdentity.legacyGroups(tasks)
                groups.byId.forEach { (id, group) ->
                    db.execSQL("UPDATE tasks SET taskGroupId = ? WHERE id = ?", arrayOf(group, id))
                }
                db.query("SELECT id, taskId, taskTitleSnapshot FROM focus_sessions").use { cursor ->
                    while (cursor.moveToNext()) {
                        val group = groups.session(if (cursor.isNull(1)) null else cursor.getLong(1),
                            if (cursor.isNull(2)) null else cursor.getString(2))
                        if (group != null) db.execSQL("UPDATE focus_sessions SET taskGroupId = ? WHERE id = ?",
                            arrayOf(group, cursor.getLong(0)))
                    }
                }
            }
        }
        val Migration9To10 = object : androidx.room.migration.Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks ADD COLUMN studyGoalMinutes INTEGER NOT NULL DEFAULT 0")
            }
        }
        val Migration8To9 = object : androidx.room.migration.Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks ADD COLUMN sortOrder INTEGER NOT NULL DEFAULT 0")
            }
        }
        val Migration7To8 = object : androidx.room.migration.Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks ADD COLUMN repeatLastDate TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE tasks ADD COLUMN repeatParentId INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE tasks ADD COLUMN repeatDate TEXT DEFAULT NULL")
                db.execSQL("CREATE UNIQUE INDEX index_tasks_repeatParentId_repeatDate ON tasks(repeatParentId, repeatDate)")
            }
        }
        val Migration6To7 = object : androidx.room.migration.Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE focus_sessions ADD COLUMN source TEXT NOT NULL DEFAULT 'TIMER'")
                db.execSQL("ALTER TABLE focus_sessions ADD COLUMN note TEXT DEFAULT NULL")
            }
        }
        val Migration1To2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                mapOf("elapsedMillis" to "0", "anchorWall" to "0", "anchorElapsed" to "0", "bootCount" to "-1", "restSeconds" to "300", "autoBreak" to "1", "autoFocus" to "0").forEach { (name, value) ->
                    db.execSQL("ALTER TABLE focus_sessions ADD COLUMN $name INTEGER NOT NULL DEFAULT $value")
                }
            }
        }
        val Migration2To3 = object : androidx.room.migration.Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE focus_sessions ADD COLUMN backgroundWall INTEGER DEFAULT NULL")
                mapOf("backgroundElapsed" to "0", "backgroundBoot" to "-1", "backgroundThresholdMillis" to "3000").forEach { (name, value) ->
                    db.execSQL("ALTER TABLE focus_sessions ADD COLUMN $name INTEGER NOT NULL DEFAULT $value")
                }
            }
        }
        val Migration3To4 = object : androidx.room.migration.Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE focus_sessions ADD COLUMN taskTitleSnapshot TEXT DEFAULT NULL")
                db.execSQL("UPDATE focus_sessions SET taskTitleSnapshot = (SELECT title FROM tasks WHERE tasks.id = focus_sessions.taskId) WHERE taskId IS NOT NULL")
            }
        }
        val Migration4To5 = object : androidx.room.migration.Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE tasks ADD COLUMN timerType INTEGER NOT NULL DEFAULT 0")
            }
        }
        val Migration5To6 = object : androidx.room.migration.Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("UPDATE tasks SET categoryId = NULL")
                db.execSQL("DELETE FROM categories")
            }
        }
    }
}
