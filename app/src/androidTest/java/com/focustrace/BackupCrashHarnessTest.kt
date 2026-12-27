package com.focustrace

import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.os.Process
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.platform.app.InstrumentationRegistry
import com.focustrace.data.datastore.PendingRestore
import com.focustrace.data.datastore.SettingsDataStore
import com.focustrace.data.datastore.UserSettings
import com.focustrace.data.local.FocusTraceDatabase
import com.focustrace.data.local.entity.TaskEntity
import com.focustrace.data.repository.BackupRecoveryState
import com.focustrace.data.repository.BackupRepository
import com.focustrace.data.repository.FocusBackgroundImageStore
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

/**
 * Opt-in two-invocation crash experiment. Default test suites skip it.
 * Run with backupCrashPhase=kill, then backupCrashPhase=verify and the same unique backupCrashRun.
 * The dedicated test application cache/DB is isolated from the normal app's data and preferences.
 */
class BackupCrashHarnessTest {
    @Test fun actualProcessDeathBetweenPreferenceCommitAndRoomCommit() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        val phase = args.getString("backupCrashPhase")
        assumeTrue(phase == "kill" || phase == "verify")
        val runId = requireNotNull(args.getString("backupCrashRun"))
        require(runId.matches(Regex("[A-Za-z0-9_-]{1,40}")))
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(target.cacheDir, "backup-crash-$runId")
        if (phase == "kill") check(root.mkdirs()) { "Choose a fresh crash experiment ID" }
        val context = object : ContextWrapper(target) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = File(root, "files").apply { mkdirs() }
            override fun getCacheDir(): File = File(root, "cache").apply { mkdirs() }
            override fun getDatabasePath(name: String): File = File(root, name)
        }
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val store = SettingsDataStore(PreferenceDataStoreFactory.create(scope = scope) {
            File(root, "crash.preferences_pb")
        })
        val db = Room.databaseBuilder(context, FocusTraceDatabase::class.java, "crash.db").build()
        val repository = BackupRepository(context, db, store, FocusBackgroundImageStore(context))
        try {
            val marker = File(root, "boundary-reached")
            if (phase == "kill") {
                store.update(UserSettings(pomodoroMinutes = 40))
                db.taskDao().insert(TaskEntity(id = 1, title = "exported", targetMinutes = 40, createdAt = 1, updatedAt = 1))
                val uri = Uri.fromFile(File(root, "external.zip"))
                repository.export(uri)
                db.taskDao().delete(requireNotNull(db.taskDao().getTask(1)))
                db.taskDao().insert(TaskEntity(id = 2, title = "before restore", targetMinutes = 25, createdAt = 2, updatedAt = 2))
                store.update(UserSettings(pomodoroMinutes = 25))
                repository.restore(uri)
                val saved = repository.safetyBackups().single()
                val file = File(context.filesDir, "focus_trace_safety_${saved.slot}.zip")
                val digest = MessageDigest.getInstance("SHA-256").digest(file.readBytes())
                    .joinToString("") { "%02x".format(it.toInt() and 0xff) }
                val receipt = PendingRestore("actual-process-death", saved.slot, saved.preview.createdAt, digest)
                db.withTransaction {
                    db.backupDao().clearTasks()
                    store.applyRestore(UserSettings(pomodoroMinutes = 55), receipt, null)
                    FileOutputStream(marker).use { it.write("preferences committed".toByteArray()); it.fd.sync() }
                    // Only this explicitly selected instrumentation process on the test emulator is terminated.
                    Process.killProcess(Process.myPid())
                    error("Expected process termination")
                }
            } else {
                assertTrue(marker.isFile)
                assertEquals("exported", db.taskDao().getTask(1)?.title)
                assertNull(db.taskDao().getTask(2))
                assertEquals(55, store.strictSettings().pomodoroMinutes)
                repository.checkRecovery()
                val pending = repository.recovery.value as BackupRecoveryState.Pending
                assertEquals("actual-process-death", pending.id)
                assertNotNull(pending.checkpoint)
                repository.restorePendingCheckpoint(pending.id)
                assertEquals("before restore", db.taskDao().getTask(2)?.title)
                assertNull(db.taskDao().getTask(1))
                assertEquals(25, store.strictSettings().pomodoroMinutes)
                assertNull(store.pendingRestore())
                assertEquals(BackupRecoveryState.Clear, repository.recovery.value)
            }
        } finally { db.close(); scope.cancel() }
    }
}