package com.focustrace

import android.net.Uri
import android.content.Context
import android.content.ContextWrapper
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.flow
import java.io.IOException
import androidx.room.Room
import androidx.room.withTransaction
import com.focustrace.data.datastore.PendingRestore
import com.focustrace.data.repository.BackupRecoveryState
import java.security.MessageDigest
import androidx.test.platform.app.InstrumentationRegistry
import com.focustrace.data.datastore.SettingsDataStore
import com.focustrace.data.datastore.UserSettings
import com.focustrace.data.local.FocusTraceDatabase
import com.focustrace.data.local.entity.DistractionEventEntity
import com.focustrace.data.local.entity.FocusSessionEntity
import com.focustrace.data.local.entity.TaskEntity
import com.focustrace.data.repository.BackupRepository
import com.focustrace.data.repository.BackupData
import com.focustrace.data.repository.BackupFormat
import java.util.zip.ZipOutputStream
import java.util.zip.ZipEntry
import com.focustrace.data.repository.FocusBackgroundImageStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class BackupRepositoryTest {
    @Test fun restoresRelationsAndSettingsAndRefusesActiveTimer() = runBlocking {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val testRoot = File(target.cacheDir, "backup-repository-test-${System.nanoTime()}").apply { mkdirs() }
        val context = object : ContextWrapper(target) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = File(testRoot, "files").apply { mkdirs() }
            override fun getCacheDir(): File = File(testRoot, "cache").apply { mkdirs() }
        }
        val db = Room.inMemoryDatabaseBuilder(context, FocusTraceDatabase::class.java).build()
        val store = SettingsDataStore(context)
        val previousSettings = store.settings.first()
        val repository = BackupRepository(context, db, store, FocusBackgroundImageStore(context))
        val file = File.createTempFile("focustrace-backup-test-", ".zip", context.cacheDir)
        try {
            store.update(UserSettings(pomodoroMinutes = 40, dailyGoalMinutes = 120, weeklyGoalMinutes = 600))
            db.taskDao().insert(TaskEntity(id = 7, title = "操作系统", targetMinutes = 25,
                createdAt = 1, updatedAt = 1, sortOrder = -7))
            db.focusSessionDao().insert(FocusSessionEntity(id = 9, taskId = 7, type = 0,
                startTime = 1000, endTime = 500000, plannedSeconds = 1500,
                focusSeconds = 499, status = 4, taskTitleSnapshot = "操作系统"))
            db.distractionDao().insert(DistractionEventEntity(id = 11, sessionId = 9,
                backgroundTime = 2000, foregroundTime = 5000, durationSeconds = 3))
            val uri = Uri.fromFile(file)
            val exported = repository.export(uri)
            assertEquals(1, exported.taskCount)
            assertEquals(1, repository.inspect(uri).sessionCount)

            db.focusSessionDao().insert(FocusSessionEntity(id = 20, type = 1, startTime = 600000,
                plannedSeconds = 0, status = 1))
            assertTrue(runCatching { repository.restore(uri) }.isFailure)
            assertEquals(20L, db.focusSessionDao().getSession(20)!!.id)
            assertTrue(repository.safetyBackups().isEmpty())
            db.focusSessionDao().delete(db.focusSessionDao().getSession(20)!!)

            db.distractionDao().delete(db.distractionDao().getAll().first().single())
            db.focusSessionDao().delete(db.focusSessionDao().getSession(9)!!)
            db.taskDao().delete(db.taskDao().getTask(7)!!)
            store.update(UserSettings(pomodoroMinutes = 25))
            db.taskDao().insert(TaskEntity(id = 21, title = "恢复前待办", targetMinutes = 30, createdAt = 1, updatedAt = 1))
            db.focusSessionDao().insert(FocusSessionEntity(id = 22, taskId = 21, type = 1,
                startTime = 1000, endTime = 601000, plannedSeconds = 0, focusSeconds = 600, status = 4))
            // Neither slot is safe to overwrite. No existing records may be replaced.
            val blocked = (0..1).map { slot -> File(context.filesDir, "focus_trace_safety_$slot.zip").apply { mkdirs() } }
            val markers = blocked.map { File(it, "blocked").apply { writeText("test") } }
            try {
                assertTrue(runCatching { repository.restore(uri) }.isFailure)
                assertEquals("恢复前待办", db.taskDao().getTask(21)?.title)
                assertEquals(600L, db.focusSessionDao().getSession(22)?.focusSeconds)
                assertEquals(25, store.settings.first().pomodoroMinutes)
            } finally {
                markers.forEach { it.delete() }
                blocked.forEach { it.delete() }
            }
            repository.restore(uri)
            val beforeRestore = repository.safetyBackups().single()
            assertEquals(1, beforeRestore.preview.taskCount)
            assertEquals(1, beforeRestore.preview.sessionCount)

            assertEquals("操作系统", db.taskDao().getTask(7)?.title)
            assertEquals(-7L, db.taskDao().getTask(7)?.sortOrder)
            assertEquals("操作系统", db.focusSessionDao().getSession(9)?.taskTitleSnapshot)
            assertEquals(9L, db.distractionDao().getAll().first().single().sessionId)
            assertEquals(40, store.settings.first().pomodoroMinutes)
            assertEquals(120, store.settings.first().dailyGoalMinutes)
            assertEquals(600, store.settings.first().weeklyGoalMinutes)

            // Reproduce the durable boundary: preferences commit while a SQLite transaction rolls back.
            val checkpointFile = File(context.filesDir, "focus_trace_safety_${beforeRestore.slot}.zip")
            val digest = MessageDigest.getInstance("SHA-256").digest(checkpointFile.readBytes())
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }
            val receipt = PendingRestore("interrupted", beforeRestore.slot, beforeRestore.preview.createdAt, digest)
            val committedSettings = store.settings.first()
            assertTrue(runCatching {
                db.withTransaction {
                    db.backupDao().clearDistractions()
                    db.backupDao().clearSessions()
                    store.applyRestore(committedSettings.copy(pomodoroMinutes = 55), receipt, null)
                    error("injected failure after durable preference update")
                }
            }.isFailure)
            assertEquals(55, store.settings.first().pomodoroMinutes)
            assertEquals("操作系统", db.focusSessionDao().getSession(9)?.taskTitleSnapshot)
            val restarted = BackupRepository(context, db, store, FocusBackgroundImageStore(context))
            restarted.checkRecovery()
            assertEquals(BackupRecoveryState.Pending(receipt.operationId, beforeRestore), restarted.recovery.value)
            assertTrue(runCatching { restarted.restore(uri) }.isFailure)
            assertTrue(runCatching { restarted.keepCurrentAfterRecovery("stale") }.isFailure)
            restarted.keepCurrentAfterRecovery(receipt.operationId)
            assertEquals(BackupRecoveryState.Clear, restarted.recovery.value)
            assertEquals(55, store.settings.first().pomodoroMinutes)
            assertEquals("操作系统", db.taskDao().getTask(7)?.title)

            // Explicit recovery of a legacy unknown-source receipt can use a truly empty second slot.
            val second = receipt.copy(operationId = "another-interruption", sourceKnown = false)
            assertTrue(!org.json.JSONObject(second.encode()).has("sourceSlot"))
            assertEquals(second, PendingRestore.decode(second.encode()))
            store.applyRestore(committedSettings, second, null)
            restarted.checkRecovery()
            assertEquals(BackupRecoveryState.Pending(second.operationId, beforeRestore), restarted.recovery.value)
            restarted.restorePendingCheckpoint(second.operationId)
            assertNull(store.pendingRestore())
            assertEquals(BackupRecoveryState.Clear, restarted.recovery.value)
            assertEquals("恢复前待办", db.taskDao().getTask(21)?.title)
            assertEquals(600L, db.focusSessionDao().getSession(22)?.focusSeconds)
            assertEquals(25, store.settings.first().pomodoroMinutes)
            assertNull(db.taskDao().getTask(7))
            val copies = repository.safetyBackups()
            assertEquals(2, copies.size)
            val replaced = copies.single { it.slot != beforeRestore.slot }
            assertEquals(1, replaced.preview.taskCount)
            repository.restoreSafetyBackup(replaced.slot)
            assertEquals("操作系统", db.taskDao().getTask(7)?.title)
            assertEquals(40, store.settings.first().pomodoroMinutes)
            // A replaced file or mismatching digest must not authorize an automatic restore.
            val bad = receipt.copy(operationId = "invalid-checkpoint", digest = "0".repeat(64))
            store.applyRestore(store.settings.first(), bad, null)
            restarted.checkRecovery()
            assertEquals(BackupRecoveryState.Pending(bad.operationId, null), restarted.recovery.value)
            assertTrue(runCatching { restarted.restorePendingCheckpoint(bad.operationId) }.isFailure)
            restarted.keepCurrentAfterRecovery(bad.operationId)

            // Both protected copies survive interruption while restoring a safety slot.
            val protectedCopy = repository.safetyBackups().single { it.slot == beforeRestore.slot }
            val otherSlot = 1 - protectedCopy.slot
            val bothFiles = (0..1).map { File(context.filesDir, "focus_trace_safety_$it.zip") }
            val originalBytes = bothFiles.map { it.readBytes() }
            val protectedDigest = MessageDigest.getInstance("SHA-256").digest(originalBytes[protectedCopy.slot])
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }
            val protectedReceipt = PendingRestore("safety-source-interruption", protectedCopy.slot,
                protectedCopy.preview.createdAt, protectedDigest, otherSlot)
            store.applyRestore(store.settings.first(), protectedReceipt, null)
            restarted.checkRecovery()
            assertEquals(BackupRecoveryState.Pending(protectedReceipt.operationId, protectedCopy, otherSlot), restarted.recovery.value)
            assertTrue(runCatching { restarted.restorePendingCheckpoint(protectedReceipt.operationId) }.isFailure)
            assertTrue(runCatching { restarted.restoreSafetyBackup(otherSlot) }.isFailure)
            assertTrue(runCatching { restarted.restore(uri) }.isFailure)
            assertEquals(protectedReceipt, store.pendingRestore())
            assertTrue(bothFiles.indices.all { originalBytes[it].contentEquals(bothFiles[it].readBytes()) })

            // Both snapshots can be exported byte-for-byte without modifying the pending receipt,
            // database, settings or files, even while a timer makes fresh snapshots ineligible.
            val exportable = restarted.safetyBackups()
            val beforeExportSettings = store.strictSettings()
            val beforeExportTasks = db.backupDao().tasks()
            val beforeExportSessions = db.backupDao().sessions()
            val activeId = db.focusSessionDao().insert(FocusSessionEntity(type = 1, startTime = 700000,
                plannedSeconds = 0, status = 1))
            try {
                for (copy in exportable) {
                    val output = java.io.ByteArrayOutputStream()
                    assertEquals(copy.preview, restarted.exportSafetyBackup(copy) { output })
                    assertTrue(originalBytes[copy.slot].contentEquals(output.toByteArray()))
                }
                assertNotNull(db.focusSessionDao().getSession(activeId))
            } finally {
                db.focusSessionDao().delete(requireNotNull(db.focusSessionDao().getSession(activeId)))
            }
            assertEquals(beforeExportTasks, db.backupDao().tasks())
            assertEquals(beforeExportSessions, db.backupDao().sessions())
            assertEquals(beforeExportSettings, store.strictSettings())
            assertEquals(protectedReceipt, store.pendingRestore())
            assertEquals(BackupRecoveryState.Pending(protectedReceipt.operationId, protectedCopy, otherSlot), restarted.recovery.value)
            assertTrue(bothFiles.indices.all { originalBytes[it].contentEquals(bothFiles[it].readBytes()) })

            // Export must never run AtomicFile recovery on unfinished sidecars, or open a destination.
            val partial = File(bothFiles[protectedCopy.slot].path + ".new").apply { writeText("unfinished") }
            val destination = java.io.ByteArrayOutputStream()
            var opened = false
            try {
                assertTrue(runCatching { restarted.exportSafetyBackup(protectedCopy) {
                    opened = true
                    destination
                } }.isFailure)
                assertFalse(opened)
                assertEquals("unfinished", partial.readText())
                assertTrue(originalBytes[protectedCopy.slot].contentEquals(bothFiles[protectedCopy.slot].readBytes()))
            } finally { partial.delete() }
            // Reject private-file URIs even if an internal caller tries to use a snapshot as destination.
            assertTrue(runCatching { restarted.exportSafetyBackup(protectedCopy,
                Uri.fromFile(bothFiles[otherSlot])) }.isFailure)
            assertTrue(bothFiles.indices.all { originalBytes[it].contentEquals(bothFiles[it].readBytes()) })
            restarted.keepCurrentAfterRecovery(protectedReceipt.operationId)
            assertTrue(bothFiles.indices.all { originalBytes[it].contentEquals(bothFiles[it].readBytes()) })
            assertNull(store.pendingRestore())

            // Legacy receipt with both slots occupied has an unknown source and must protect both.
            val legacy = PendingRestore.decode(org.json.JSONObject(protectedReceipt.encode())
                .apply { remove("sourceSlot") }.toString())
            assertEquals(protectedReceipt.copy(sourceSlot = null, sourceKnown = false), legacy)
            assertTrue(!org.json.JSONObject(legacy.encode()).has("sourceSlot"))
            store.applyRestore(store.settings.first(), legacy, null)
            restarted.checkRecovery()
            assertEquals(BackupRecoveryState.Pending(legacy.operationId, protectedCopy, otherSlot), restarted.recovery.value)
            assertTrue(runCatching { restarted.restorePendingCheckpoint(legacy.operationId) }.isFailure)
            assertEquals(legacy, store.pendingRestore())
            assertTrue(bothFiles.indices.all { originalBytes[it].contentEquals(bothFiles[it].readBytes()) })
            restarted.keepCurrentAfterRecovery(legacy.operationId)
            assertTrue(bothFiles.indices.all { originalBytes[it].contentEquals(bothFiles[it].readBytes()) })
            // An external file picker may return after this slot rotates. The selected digest
            // must reject the stale identity before its destination stream is opened.
            restarted.restoreSafetyBackup(otherSlot)
            assertNotEquals(protectedCopy.digest, restarted.safetyBackups().single { it.slot == protectedCopy.slot }.digest)
            var staleDestinationOpened = false
            assertTrue(runCatching { restarted.exportSafetyBackup(protectedCopy) {
                staleDestinationOpened = true
                java.io.ByteArrayOutputStream()
            } }.isFailure)
            assertFalse(staleDestinationOpened)

            // A corrupt checkpoint must not be overwritten by a later import.
            val damaged = File(context.filesDir, "focus_trace_safety_0.zip")
            val corrupt = byteArrayOf(19, 41, 97)
            damaged.writeBytes(corrupt)
            val live = db.backupDao().tasks()
            val validCopy = File(context.filesDir, "focus_trace_safety_1.zip").readBytes()
            assertTrue(runCatching { repository.restore(uri) }.isFailure)
            assertTrue(corrupt.contentEquals(damaged.readBytes()))
            assertTrue(validCopy.contentEquals(File(context.filesDir, "focus_trace_safety_1.zip").readBytes()))
            assertEquals(live, db.backupDao().tasks())
            assertEquals(40, store.settings.first().pomodoroMinutes)
        } finally {
            store.pendingRestore()?.let { store.acknowledgeRestore(it.operationId) }
            store.update(previousSettings)
            db.close()
            file.delete()
        }
    }

    @Test fun malformedReceiptRequiresMatchingExplicitConfirmationAndIoFailureCannotClear() = runBlocking {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val testRoot = File(target.cacheDir, "malformed-recovery-${System.nanoTime()}").apply { mkdirs() }
        val context = object : ContextWrapper(target) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = File(testRoot, "files").apply { mkdirs() }
        }
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val raw = PreferenceDataStoreFactory.create(scope = scope) { File(testRoot, "test.preferences_pb") }
        val key = stringPreferencesKey("pending_restore_v1")
        val store = SettingsDataStore(raw)
        val db = Room.inMemoryDatabaseBuilder(context, FocusTraceDatabase::class.java).build()
        val repo = BackupRepository(context, db, store, FocusBackgroundImageStore(context))
        val files = (0..1).map { File(context.filesDir, "focus_trace_safety_$it.zip").apply { writeText("protected-$it") } }
        val original = files.map { it.readBytes() }
        try {
            raw.edit { it[key] = "{broken" }
            repo.checkRecovery()
            val first = repo.recovery.value as BackupRecoveryState.Malformed
            assertEquals("{broken", raw.data.first()[key])
            raw.edit { it[key] = "{changed" }
            assertTrue(runCatching { repo.keepCurrentAfterRecovery(first.token) }.isFailure)
            val changed = repo.recovery.value as BackupRecoveryState.Malformed
            assertTrue(first.token != changed.token)
            assertEquals("{changed", raw.data.first()[key])
            val valid = PendingRestore("valid-new", 0, 1, "0".repeat(64))
            raw.edit { it[key] = valid.encode() }
            assertTrue(runCatching { repo.keepCurrentAfterRecovery(changed.token) }.isFailure)
            assertEquals(valid, store.pendingRestore())
            // JSONObject's numeric/string accessors coerce types; receipt validation must not.
            val invalidFields = listOf("operationId" to 123, "slot" to 0.7,
                "createdAt" to "1", "digest" to 0, "sourceSlot" to "1")
            for ((field, value) in invalidFields) {
                raw.edit { it[key] = org.json.JSONObject(valid.encode()).put(field, value).toString() }
                repo.checkRecovery()
                val malformed = repo.recovery.value as BackupRecoveryState.Malformed
                assertTrue(runCatching { repo.restorePendingCheckpoint(malformed.token) }.isFailure)
                repo.keepCurrentAfterRecovery(malformed.token)
                assertNull(raw.data.first()[key])
            }

            // A real DataStore read/edit failure is not a malformed receipt and cannot be acknowledged.
            var editAttempts = 0
            val failed = object : DataStore<Preferences> {
                override val data = flow<Preferences> { throw IOException("read failed") }
                override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
                    editAttempts++
                    throw IOException("edit failed")
                }
            }
            val failedRepo = BackupRepository(context, db, SettingsDataStore(failed), FocusBackgroundImageStore(context))
            failedRepo.checkRecovery()
            assertEquals(BackupRecoveryState.ReadFailed, failedRepo.recovery.value)
            assertTrue(runCatching { failedRepo.keepCurrentAfterRecovery(changed.token) }.isFailure)
            assertEquals(1, editAttempts)
            assertEquals(BackupRecoveryState.ReadFailed, failedRepo.recovery.value)

            raw.edit { it[key] = "{changed" }
            repo.checkRecovery()
            repo.keepCurrentAfterRecovery(changed.token)
            assertNull(raw.data.first()[key])
            assertEquals(BackupRecoveryState.Clear, repo.recovery.value)
            assertTrue(files.indices.all { original[it].contentEquals(files[it].readBytes()) })
        } finally {
            db.close()
            scope.cancel()
        }
    }

    @Test fun restoreSelectionRejectsChangedFileAndSafetySlotEvenWithIdenticalPreview() = runBlocking {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(target.cacheDir, "restore-selection-${System.nanoTime()}").apply { mkdirs() }
        val context = object : ContextWrapper(target) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = File(root, "files").apply { mkdirs() }
        }
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val store = SettingsDataStore(PreferenceDataStoreFactory.create(scope = scope) {
            File(root, "selection.preferences_pb")
        })
        val db = Room.inMemoryDatabaseBuilder(context, FocusTraceDatabase::class.java).build()
        val repo = BackupRepository(context, db, store, FocusBackgroundImageStore(context))
        val live = TaskEntity(id = 11, title = "当前待办", targetMinutes = 25, createdAt = 1, updatedAt = 1)
        val external = File(root, "external.zip")
        val uri = Uri.fromFile(external)
        val settings = UserSettings(pomodoroMinutes = 45)
        val liveSettings = UserSettings(pomodoroMinutes = 25)
        val archive = BackupData(12345, emptyList(), listOf(live.copy(id = 22, title = "预览待办")),
            emptyList(), emptyList(), settings, null)
        fun write(file: File, data: BackupData) {
            ZipOutputStream(file.outputStream()).use { zip ->
                zip.putNextEntry(ZipEntry(BackupFormat.MANIFEST))
                zip.write(BackupFormat.encode(data).toByteArray(Charsets.UTF_8))
                zip.closeEntry()
                data.customBackground?.let {
                    zip.putNextEntry(ZipEntry(BackupFormat.IMAGE))
                    zip.write(it); zip.closeEntry()
                }
            }
        }
        try {
            db.taskDao().insert(live)
            store.update(liveSettings)
            write(external, archive)
            val selected = repo.inspectForRestore(uri)
            val changed = archive.copy(tasks = listOf(archive.tasks.single().copy(title = "替换后的待办")))
            write(external, changed)
            assertEquals(selected.preview, repo.inspect(uri))
            assertTrue(runCatching { repo.restore(uri, selected) }.isFailure)
            assertEquals(live, db.taskDao().getTask(live.id))
            assertEquals(liveSettings, store.strictSettings())
            assertTrue(repo.safetyBackups().isEmpty())
            assertNull(store.pendingRestore())

            // The preview only records image presence, not bytes. Fingerprint includes the image.
            fun image(color: Int): ByteArray {
                val bitmap = android.graphics.Bitmap.createBitmap(2, 2, android.graphics.Bitmap.Config.ARGB_8888)
                return try {
                    bitmap.eraseColor(color)
                    java.io.ByteArrayOutputStream().use { output ->
                        check(bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 95, output))
                        output.toByteArray()
                    }
                } finally { bitmap.recycle() }
            }
            val image1 = archive.copy(customBackground = image(android.graphics.Color.BLUE))
            write(external, image1)
            val selectedImage = repo.inspectForRestore(uri)
            write(external, image1.copy(customBackground = image(android.graphics.Color.RED)))
            assertEquals(selectedImage.preview, repo.inspect(uri))
            assertTrue(runCatching { repo.restore(uri, selectedImage) }.isFailure)
            assertEquals(live, db.taskDao().getTask(live.id))
            assertTrue(repo.safetyBackups().isEmpty())

            write(external, changed)
            val confirmed = repo.inspectForRestore(uri)
            assertEquals(confirmed.preview, repo.restore(uri, confirmed))
            assertEquals("替换后的待办", db.taskDao().getTask(22)?.title)
            val copy = repo.safetyBackups().single()
            assertEquals(copy.preview, repo.inspectSafetyForRestore(copy))
            val slot = File(context.filesDir, "focus_trace_safety_${copy.slot}.zip")
            write(slot, BackupData(copy.preview.createdAt, emptyList(), listOf(live.copy(title = "同数量的替换安全备份")),
                emptyList(), emptyList(), liveSettings, null))
            val changedBytes = slot.readBytes()
            assertEquals(copy.preview, repo.inspect(Uri.fromFile(slot)))
            assertTrue(runCatching { repo.inspectSafetyForRestore(copy) }.isFailure)
            assertTrue(runCatching { repo.restoreSafetyBackup(copy) }.isFailure)
            assertEquals("替换后的待办", db.taskDao().getTask(22)?.title)
            assertEquals(settings, store.strictSettings())
            assertTrue(changedBytes.contentEquals(slot.readBytes()))
            assertEquals(1, repo.safetyBackups().size)
            assertNull(store.pendingRestore())
            val confirmedSafety = repo.safetyBackups().single()
            assertEquals(confirmedSafety.preview, repo.restoreSafetyBackup(confirmedSafety))
            assertEquals("同数量的替换安全备份", db.taskDao().getTask(live.id)?.title)
            assertEquals(liveSettings, store.strictSettings())
            assertTrue(changedBytes.contentEquals(slot.readBytes()))
            assertEquals(2, repo.safetyBackups().size)
        } finally {
            db.close()
            scope.cancel()
        }
    }
}
