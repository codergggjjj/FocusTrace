package com.focustrace.data.repository

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import androidx.room.withTransaction
import com.focustrace.data.datastore.SettingsDataStore
import com.focustrace.data.datastore.UserSettings
import com.focustrace.data.local.FocusTraceDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.FilterOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class BackupPreview(
    val createdAt: Long,
    val taskCount: Int,
    val sessionCount: Int,
    val distractionCount: Int,
    val hasCustomBackground: Boolean
)

data class SafetyBackup(val slot: Int, val preview: BackupPreview)

/** User-initiated, offline backup. No Room schema changes or raw database files. */
class BackupRepository(
    private val context: Context,
    private val database: FocusTraceDatabase,
    private val settingsStore: SettingsDataStore,
    private val images: FocusBackgroundImageStore
) {
    private val mutex = Mutex()
    private val dao = database.backupDao()

    private fun safetyFile(slot: Int): AtomicFile {
        require(slot in 0..1) { "安全备份不存在" }
        return AtomicFile(File(context.filesDir, "focus_trace_safety_$slot.zip"))
    }

    // The caller holds a Room transaction so the checkpoint and the replacement see the same records.
    private suspend fun snapshot(settings: UserSettings): BackupData {
        val image = images.readForBackup(settings.focusBackgroundCustomPath)
        return BackupData(System.currentTimeMillis(), dao.categories(), dao.tasks(), dao.sessions(),
            dao.distractions(), settings.copy(focusBackgroundCustomPath = null), image)
    }

    private fun manifest(data: BackupData): ByteArray = BackupFormat.encode(data).toByteArray(Charsets.UTF_8).also {
        require(it.size <= 32_000_000) { "记录过多，备份文件超出支持大小" }
    }

    private fun writeArchive(output: OutputStream, data: BackupData, bytes: ByteArray) {
        ZipOutputStream(output.buffered()).use { zip ->
            zip.putNextEntry(ZipEntry(BackupFormat.MANIFEST))
            zip.write(bytes)
            zip.closeEntry()
            data.customBackground?.let {
                zip.putNextEntry(ZipEntry(BackupFormat.IMAGE))
                zip.write(it)
                zip.closeEntry()
            }
        }
    }

    suspend fun export(uri: Uri): BackupPreview = mutex.withLock { withContext(Dispatchers.IO) {
        val data = database.withTransaction {
            check(dao.activeTimerCount() == 0) { "请先结束当前专注或休息，再创建备份" }
            snapshot(settingsStore.settings.first())
        }
        val bytes = manifest(data)
        val output = context.contentResolver.openOutputStream(uri, "wt") ?: error("无法写入选定文件")
        writeArchive(output, data, bytes)
        data.preview()
    } }

    suspend fun inspect(uri: Uri): BackupPreview = mutex.withLock { withContext(Dispatchers.IO) {
        read(uri).preview()
    } }

    private fun readSafety(slot: Int): BackupData? = try {
        readArchive(safetyFile(slot).openRead())
    } catch (_: FileNotFoundException) { null }

    private fun availableSafetyBackups(): List<SafetyBackup> = (0..1).mapNotNull { slot ->
        // A damaged old checkpoint must not prevent a fresh checkpoint or a normal import.
        try { readSafety(slot)?.let { SafetyBackup(slot, it.preview()) } }
        catch (_: Exception) { null }
    }.sortedByDescending { it.preview.createdAt }

    suspend fun safetyBackups(): List<SafetyBackup> = mutex.withLock { withContext(Dispatchers.IO) {
        availableSafetyBackups()
    } }

    private fun writeSafety(slot: Int, data: BackupData) {
        val bytes = manifest(data)
        val file = safetyFile(slot)
        val stream = file.startWrite()
        try {
            // AtomicFile must own the underlying stream so finishWrite can fsync it.
            writeArchive(object : FilterOutputStream(stream) {
                override fun close() { flush() }
            }, data, bytes)
            file.finishWrite(stream)
        } catch (e: Exception) {
            file.failWrite(stream)
            throw e
        }
        // Verify the persisted archive before replacing any existing learning records.
        val saved = readSafety(slot) ?: error("无法创建恢复前的安全备份，未替换任何数据")
        check(saved.copy(customBackground = null) == data.copy(customBackground = null) &&
            (saved.customBackground?.contentEquals(data.customBackground ?: byteArrayOf()) ?: (data.customBackground == null))) {
            "无法校验恢复前的安全备份，未替换任何数据"
        }
    }

    suspend fun restore(uri: Uri): BackupPreview = mutex.withLock { withContext(Dispatchers.IO) {
        replaceWith(read(uri))
    } }

    suspend fun restoreSafetyBackup(slot: Int): BackupPreview = mutex.withLock { withContext(Dispatchers.IO) {
        val data = readSafety(slot) ?: error("安全备份已不存在，请重新选择")
        replaceWith(data, sourceSlot = slot)
    } }

    private suspend fun replaceWith(data: BackupData, sourceSlot: Int? = null): BackupPreview = withContext(NonCancellable) {
        val previousSettings = settingsStore.settings.first()
        val previousImage = previousSettings.focusBackgroundCustomPath
        val restoredImage = data.customBackground?.let { images.restoreFromBackup(it) }
        // Never overwrite the snapshot the user is restoring. Two rotating slots retain the previous recovery point.
        val currentSlot = sourceSlot ?: availableSafetyBackups().firstOrNull()?.slot
        val targetSlot = if (currentSlot == 0) 1 else 0
        var settingsApplied = false
        try {
            database.withTransaction {
                check(dao.activeTimerCount() == 0) { "请先结束当前专注或休息，再恢复备份" }
                val checkpoint = snapshot(previousSettings)
                writeSafety(targetSlot, checkpoint)
                dao.clearDistractions()
                dao.clearSessions()
                dao.clearTasks()
                dao.clearCategories()
                dao.insertCategories(data.categories)
                dao.insertTasks(data.tasks)
                dao.insertSessions(data.sessions)
                dao.insertDistractions(data.distractions)
                settingsStore.update(data.settings.copy(focusBackgroundCustomPath = restoredImage))
                settingsApplied = true
            }
        } catch (e: Exception) {
            withContext(NonCancellable) {
                if (settingsApplied) try { settingsStore.update(previousSettings) }
                catch (rollback: Exception) { e.addSuppressed(rollback) }
                try { images.deleteOwned(restoredImage) }
                catch (cleanup: Exception) { e.addSuppressed(cleanup) }
            }
            throw e
        }
        if (previousImage != restoredImage) images.deleteOwned(previousImage)
        data.preview()
    }

    private fun read(uri: Uri): BackupData = readArchive(
        context.contentResolver.openInputStream(uri) ?: error("无法读取选定文件"))

    private fun readArchive(input: InputStream): BackupData {
        var manifest: ByteArray? = null
        var image: ByteArray? = null
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                require(!entry.isDirectory) { "备份文件包含无效目录" }
                when (entry.name) {
                    BackupFormat.MANIFEST -> {
                        require(manifest == null) { "备份清单重复" }
                        manifest = zip.readLimited(32_000_000)
                    }
                    BackupFormat.IMAGE -> {
                        require(image == null) { "备份图片重复" }
                        image = zip.readLimited(8_000_000)
                    }
                    else -> throw IllegalArgumentException("备份包含未知文件")
                }
                zip.closeEntry()
            }
        }
        val json = manifest?.toString(Charsets.UTF_8) ?: throw IllegalArgumentException("未找到备份清单")
        return BackupFormat.decode(json, image)
    }

    private fun InputStream.readLimited(maxBytes: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = read(buffer)
            if (count < 0) break
            require(output.size() + count <= maxBytes) { "备份文件过大" }
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private fun BackupData.preview() = BackupPreview(createdAt, tasks.size, sessions.size,
        distractions.size, customBackground != null)
}
