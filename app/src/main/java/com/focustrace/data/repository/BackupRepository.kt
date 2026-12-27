package com.focustrace.data.repository

import android.content.Context
import android.content.ContentResolver
import android.net.Uri
import android.util.AtomicFile
import android.util.Log
import java.io.IOException
import androidx.room.withTransaction
import com.focustrace.data.datastore.SettingsDataStore
import com.focustrace.data.datastore.PendingRestore
import com.focustrace.data.datastore.MalformedRestoreReceipt
import com.focustrace.data.datastore.UserSettings
import com.focustrace.data.local.FocusTraceDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.CancellationException
import java.security.MessageDigest
import java.security.DigestInputStream
import java.io.FilterInputStream
import java.util.UUID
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

data class SafetyBackup(val slot: Int, val preview: BackupPreview, val digest: String? = null)
internal data class RestoreSelection(val preview: BackupPreview, val fingerprint: String)

sealed interface BackupRecoveryState {
    data object Checking : BackupRecoveryState
    data object Clear : BackupRecoveryState
    data object ReadFailed : BackupRecoveryState
    data class Malformed(val token: String) : BackupRecoveryState
    data class Pending(val id: String, val checkpoint: SafetyBackup?, val sourceSlot: Int? = null) : BackupRecoveryState
}

/** User-initiated, offline backup. No Room schema changes or raw database files. */
class BackupRepository(
    private val context: Context,
    private val database: FocusTraceDatabase,
    private val settingsStore: SettingsDataStore,
    private val images: FocusBackgroundImageStore
) {
    private val mutex = Mutex()
    private val dao = database.backupDao()
    private val _recovery = MutableStateFlow<BackupRecoveryState>(BackupRecoveryState.Checking)
    val recovery = _recovery.asStateFlow()

    private fun safetyDigest(slot: Int): String = archiveDigest(safetyFile(slot).openRead())

    private fun archiveDigest(stream: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        stream.use { input ->
            val buffer = ByteArray(8192)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    private fun verifiedCheckpoint(receipt: PendingRestore): BackupData? = try {
        if (safetyDigest(receipt.slot) != receipt.digest) null
        else readSafety(receipt.slot)?.takeIf { it.createdAt == receipt.createdAt }
    } catch (_: Exception) { null }

    private suspend fun refreshRecovery() {
        _recovery.value = try {
            val receipt = settingsStore.pendingRestore()
            if (receipt == null) BackupRecoveryState.Clear
            else BackupRecoveryState.Pending(receipt.operationId,
                verifiedCheckpoint(receipt)?.let { SafetyBackup(receipt.slot, it.preview(), receipt.digest) }, protectedSourceSlot(receipt))
        } catch (e: MalformedRestoreReceipt) { BackupRecoveryState.Malformed(e.token) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { BackupRecoveryState.ReadFailed }
    }

    suspend fun checkRecovery() = mutex.withLock {
        withContext(Dispatchers.IO) { refreshRecovery() }
    }

    /** Acknowledging keeps the current database and both stored safety copies intact. */
    suspend fun keepCurrentAfterRecovery(id: String) = mutex.withLock { withContext(Dispatchers.IO) {
        try {
            if (id.startsWith("malformed:")) settingsStore.acknowledgeMalformedRestore(id)
            else settingsStore.acknowledgeRestore(id)
        } finally {
            refreshRecovery()
        }
    } }

    suspend fun restorePendingCheckpoint(id: String): BackupPreview = mutex.withLock { withContext(Dispatchers.IO) {
        val receipt = settingsStore.pendingRestore()
        check(receipt != null && receipt.operationId == id) { "恢复状态已变化" }
        check(protectedSourceSlot(receipt) == null) { "两份安全备份均受保护，请先检查或导出当前数据并确认恢复状态" }
        val data = verifiedCheckpoint(receipt) ?: error("恢复前的安全备份已损坏，当前数据未被替换")
        // Do not clear the previous receipt until the replacement settings and new receipt commit together.
        replaceWith(data, sourceSlot = receipt.slot, expectedPendingId = id)
    } }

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
            snapshot(settingsStore.strictSettings())
        }
        val bytes = manifest(data)
        val output = context.contentResolver.openOutputStream(uri, "wt") ?: error("无法写入选定文件")
        writeArchive(output, data, bytes)
        data.preview()
    } }

    suspend fun inspect(uri: Uri): BackupPreview = mutex.withLock { withContext(Dispatchers.IO) {
        read(uri).preview()
    } }

    // Fingerprint the validated payload, including image bytes. The actual replacement uses
    // this same parsed object, not a second read of a possibly changed SAF document.
    private fun restoreSelection(data: BackupData): RestoreSelection {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(MessageDigest.getInstance("SHA-256").digest(manifest(data)))
        data.customBackground?.let { digest.update(MessageDigest.getInstance("SHA-256").digest(it)) }
        return RestoreSelection(data.preview(), digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) })
    }

    internal suspend fun inspectForRestore(uri: Uri): RestoreSelection = mutex.withLock { withContext(Dispatchers.IO) {
        restoreSelection(read(uri))
    } }

    private fun readSafety(slot: Int): BackupData? = try {
        readArchive(safetyFile(slot).openRead())
    } catch (_: FileNotFoundException) { null }

    private fun safetySlotOccupied(slot: Int): Boolean {
        val base = safetyFile(slot).baseFile
        return base.exists() || File(base.path + ".bak").exists() || File(base.path + ".new").exists()
    }

    // Old receipts did not identify the source. An occupied second slot might be the original
    // source, including a partial AtomicFile write; protect it without opening either file.
    private fun protectedSourceSlot(receipt: PendingRestore): Int? =
        receipt.sourceSlot ?: (1 - receipt.slot).takeIf { !receipt.sourceKnown && safetySlotOccupied(it) }

    private data class SafetySlot(val slot: Int, val preview: BackupPreview?, val occupied: Boolean)
    private fun safetySlots(): List<SafetySlot> = (0..1).map { slot ->
        val occupied = safetySlotOccupied(slot)
        val preview = try { readSafety(slot)?.preview() } catch (_: Exception) { null }
        SafetySlot(slot, preview, occupied || preview != null)
    }

    private fun committedSafetyFile(slot: Int): File {
        val file = safetyFile(slot).baseFile
        check(file.isFile && !File(file.path + ".bak").exists() && !File(file.path + ".new").exists()) {
            "安全备份未完成或已变化，请重新检查"
        }
        return file
    }

    /** Parse and hash the very same committed safety archive, without triggering AtomicFile side effects. */
    private fun readSelectedSafety(copy: SafetyBackup): BackupData {
        check(copy.digest != null) { "安全备份未完成，请重新检查" }
        val digest = MessageDigest.getInstance("SHA-256")
        val data = DigestInputStream(committedSafetyFile(copy.slot).inputStream(), digest).use { input ->
            val parsed = readArchive(object : FilterInputStream(input) { override fun close() {} })
            // The ZIP parser may finish before the central directory; include the entire file.
            val buffer = ByteArray(8192)
            while (input.read(buffer) != -1) { /* DigestInputStream updates the digest. */ }
            parsed
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
        check(copy.digest == actual && copy.preview == data.preview()) { "安全备份已变化，请重新选择" }
        return data
    }

    internal suspend fun inspectSafetyForRestore(copy: SafetyBackup): BackupPreview =
        mutex.withLock { withContext(Dispatchers.IO) { readSelectedSafety(copy).preview() } }

    private fun availableSafetyBackups(): List<SafetyBackup> = safetySlots()
        .mapNotNull { entry ->
            entry.preview?.let { preview ->
                val digest = try { archiveDigest(committedSafetyFile(entry.slot).inputStream()) }
                catch (_: Exception) { null }
                SafetyBackup(entry.slot, preview, digest)
            }
        }.sortedByDescending { it.preview.createdAt }

    /** Export uses the system document picker only; no private-file URI or restore is accepted. */
    suspend fun exportSafetyBackup(copy: SafetyBackup, uri: Uri): BackupPreview {
        require(uri.scheme == ContentResolver.SCHEME_CONTENT) { "请选择系统文件选择器中的保存位置" }
        return exportSafetyBackup(copy) {
            context.contentResolver.openOutputStream(uri, "wt") ?: error("无法写入选定文件")
        }
    }

    // The stream factory is invoked only after validating the committed file and its selected
    // identity. The repository mutex prevents internal slot rotation until copying is complete.
    internal suspend fun exportSafetyBackup(copy: SafetyBackup, openDestination: () -> OutputStream): BackupPreview =
        mutex.withLock { withContext(Dispatchers.IO) {
            val file = committedSafetyFile(copy.slot)
            val digest = archiveDigest(file.inputStream())
            check(copy.digest != null && digest == copy.digest) { "安全备份已变化，请重新选择" }
            val preview = readArchive(file.inputStream()).preview()
            check(preview == copy.preview) { "安全备份已变化，请重新选择" }
            // Read directly: AtomicFile.openRead may rename or delete sidecars.
            // No snapshot, settings edit, recovery acknowledgement or rewrite belongs to export.
            file.inputStream().use { input -> openDestination().use { output -> input.copyTo(output) } }
            preview
        } }

    private fun checkpointSlot(sourceSlot: Int?): Int {
        val candidates = safetySlots().filter { it.slot != sourceSlot }
        candidates.firstOrNull { !it.occupied }?.let { return it.slot }
        // Never overwrite a file that could not be read; leave both original copies intact.
        check(candidates.all { it.preview != null }) { "安全备份存在无法读取的文件，已保留原数据，暂不能恢复" }
        return candidates.minBy { requireNotNull(it.preview).createdAt }.slot
    }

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

    internal suspend fun restore(uri: Uri, expected: RestoreSelection): BackupPreview =
        mutex.withLock { withContext(Dispatchers.IO) {
            val data = read(uri)
            check(restoreSelection(data) == expected) { "备份文件已变化，请重新选择" }
            replaceWith(data)
        } }

    internal suspend fun restoreSafetyBackup(copy: SafetyBackup): BackupPreview =
        mutex.withLock { withContext(Dispatchers.IO) {
            val data = readSelectedSafety(copy)
            replaceWith(data, sourceSlot = copy.slot)
        } }

    suspend fun restoreSafetyBackup(slot: Int): BackupPreview = mutex.withLock { withContext(Dispatchers.IO) {
        val data = readSafety(slot) ?: error("安全备份已不存在，请重新选择")
        replaceWith(data, sourceSlot = slot)
    } }

    private suspend fun replaceWith(data: BackupData, sourceSlot: Int? = null, expectedPendingId: String? = null): BackupPreview =
        withContext(NonCancellable) {
        val previousReceipt = settingsStore.pendingRestore()
        check(previousReceipt?.operationId == expectedPendingId) { "上次恢复尚未确认，请先检查恢复状态" }
        check(previousReceipt == null || protectedSourceSlot(previousReceipt) == null) { "两份安全备份均受保护，请先确认恢复状态" }
        val targetSlot = checkpointSlot(sourceSlot)
        val previousSettings = settingsStore.strictSettings()
        val previousImage = previousSettings.focusBackgroundCustomPath
        val restoredImage = data.customBackground?.let { images.restoreFromBackup(it) }
        val operationId = UUID.randomUUID().toString()
        try {
            database.withTransaction {
                check(dao.activeTimerCount() == 0) { "请先结束当前专注或休息，再恢复备份" }
                val checkpoint = snapshot(previousSettings)
                writeSafety(targetSlot, checkpoint)
                val receipt = PendingRestore(operationId, targetSlot, checkpoint.createdAt, safetyDigest(targetSlot), sourceSlot)
                dao.clearDistractions()
                dao.clearSessions()
                dao.clearTasks()
                dao.clearCategories()
                dao.insertCategories(data.categories)
                dao.insertTasks(data.tasks)
                dao.insertSessions(data.sessions)
                dao.insertDistractions(data.distractions)
                // Both fields become durable together. A process death before SQLite commit cannot hide the receipt.
                settingsStore.applyRestore(data.settings.copy(focusBackgroundCustomPath = restoredImage),
                    receipt, expectedPendingId)
            }
        } catch (e: Exception) {
            var rolledBack = false
            try {
                val currentReceipt = settingsStore.pendingRestore()
                if (currentReceipt?.operationId == operationId) {
                    settingsStore.rollbackRestore(operationId, previousSettings, previousReceipt)
                    rolledBack = true
                } else if (currentReceipt == previousReceipt) {
                    rolledBack = true // the replacement settings never committed
                }
            } catch (rollback: Exception) { e.addSuppressed(rollback) }
            if (rolledBack && restoredImage != previousImage) {
                try { images.deleteOwned(restoredImage) }
                catch (cleanup: Exception) { e.addSuppressed(cleanup) }
            }
            refreshRecovery()
            throw e
        }
        // The SQLite transaction has returned successfully; acknowledgement failure must not roll it back.
        val acknowledged = try {
            settingsStore.acknowledgeRestore(operationId)
            _recovery.value = BackupRecoveryState.Clear
            true
        } catch (e: Exception) {
            Log.w("FocusTraceBackup", "Restore committed, confirmation pending", e)
            refreshRecovery()
            false
        }
        if (acknowledged && previousImage != restoredImage) {
            try { images.deleteOwned(previousImage) }
            catch (cleanup: IOException) { Log.w("FocusTraceBackup", "Old background cleanup failed", cleanup) }
            catch (cleanup: SecurityException) { Log.w("FocusTraceBackup", "Old background cleanup failed", cleanup) }
        }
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
