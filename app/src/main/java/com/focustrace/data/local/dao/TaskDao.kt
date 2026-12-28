package com.focustrace.data.local.dao
import androidx.room.*
import com.focustrace.data.local.entity.TaskEntity
import kotlinx.coroutines.flow.Flow
import com.focustrace.data.repository.TaskRepeat
import com.focustrace.data.repository.TaskIdentity
import com.focustrace.data.local.entity.FocusSessionEntity
data class UnlinkedSessionIdentity(val id: Long, val taskTitleSnapshot: String?, val taskGroupId: String?)

@Dao
interface TaskDao {
    @Query("SELECT * FROM tasks WHERE archived = 0 ORDER BY completed ASC, CASE WHEN completed = 0 THEN sortOrder ELSE 0 END ASC, createdAt DESC, id DESC")
    fun getAll(): Flow<List<TaskEntity>>
    @Query("SELECT * FROM tasks WHERE archived = 0 ORDER BY sortOrder ASC, createdAt DESC, id DESC")
    suspend fun tasksForOrdering(): List<TaskEntity>
    @Query("SELECT MIN(sortOrder) FROM tasks WHERE archived = 0 AND completed = 0")
    suspend fun minimumPendingOrder(): Long?
    @Query("UPDATE tasks SET sortOrder = :position WHERE id = :id AND archived = 0 AND completed = 0")
    suspend fun setPendingOrder(id: Long, position: Long)
    @Transaction
    suspend fun insertAtTop(value: TaskEntity): Long {
        val position = minimumPendingOrder()?.let { Math.subtractExact(it, 1L) } ?: 0L
        return insert(value.copy(sortOrder = position))
    }
    @Transaction
    suspend fun movePending(id: Long, move: com.focustrace.data.repository.TaskMove) {
        val pending = TaskRepeat.pending(tasksForOrdering(), java.time.LocalDate.now())
        val index = pending.indexOfFirst { it.id == id }
        if (index < 0) return
        val target = when (move) {
            com.focustrace.data.repository.TaskMove.UP -> index - 1
            com.focustrace.data.repository.TaskMove.DOWN -> index + 1
            com.focustrace.data.repository.TaskMove.TOP -> 0
        }
        if (target !in pending.indices || target == index) return
        val current = pending[index]
        val neighbour = pending[target]
        val tiedRanks = pending.asSequence().zipWithNext().any { (first, second) -> first.sortOrder == second.sortOrder }
        if (move == com.focustrace.data.repository.TaskMove.TOP || tiedRanks) {
            // Legacy rows share rank zero. Normalize only when necessary; ordinary moves update two rows.
            val ordered = pending.toMutableList().apply { add(target, removeAt(index)) }
            ordered.forEachIndexed { position, task ->
                if (task.sortOrder != position.toLong()) setPendingOrder(task.id, position.toLong())
            }
        } else {
            setPendingOrder(current.id, neighbour.sortOrder)
            setPendingOrder(neighbour.id, current.sortOrder)
        }
    }
    @Query("SELECT * FROM tasks WHERE id = :id")
    suspend fun getTask(id: Long): TaskEntity?
    @Query("SELECT * FROM tasks WHERE archived = 0 AND repeatType NOT IN ('NONE', 'LONG_TERM') AND repeatParentId IS NULL")
    suspend fun repeatingTasks(): List<TaskEntity>
    @Query("SELECT DISTINCT repeatParentId FROM tasks WHERE repeatDate = :date AND repeatParentId IS NOT NULL")
    suspend fun occurrenceParents(date: String): List<Long>
    @Transaction
    suspend fun refreshRepeats(date: java.time.LocalDate, now: Long) {
        val groups = TaskRepeat.groups(repeatingTasks())
        if (groups.isEmpty()) return
        val dateKey = date.toString()
        // Archived and completed occurrences also prove this date was already generated.
        val existingParents = occurrenceParents(dateKey).toSet()
        for (group in groups) {
            val task = group.minBy { it.id }
            if (!TaskRepeat.due(task.repeatType, date)) continue
            val outdated = group.filter { template ->
                val last = template.repeatLastDate?.let(java.time.LocalDate::parse)
                    ?: java.time.Instant.ofEpochMilli(template.createdAt).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
                date > last
            }
            if (outdated.size == group.size && group.none { it.id in existingParents }) {
                insertAtTop(task.copy(id = 0, completed = false, repeatType = "NONE", reminderTime = null,
                    repeatLastDate = null, repeatParentId = task.id, repeatDate = dateKey, createdAt = now, updatedAt = now))
            }
            // Advance all matching cursors, even if today's copy was completed or removed.
            outdated.forEach { update(it.copy(repeatLastDate = dateKey)) }
        }
    }
    @Query("SELECT * FROM tasks ORDER BY id")
    suspend fun identityTasks(): List<TaskEntity>
    @Query("SELECT id, taskTitleSnapshot, taskGroupId FROM focus_sessions WHERE taskId IS NULL AND" +
        " (taskGroupId IS NOT NULL OR (taskTitleSnapshot IS NOT NULL AND TRIM(taskTitleSnapshot) NOT IN ('', '自由专注')))")
    suspend fun unlinkedSessions(): List<UnlinkedSessionIdentity>
    @Query("SELECT * FROM focus_sessions WHERE source = 'TIMER' AND status IN (1, 2, 3) ORDER BY id DESC LIMIT 1")
    suspend fun activeSession(): FocusSessionEntity?
    @Query("UPDATE focus_sessions SET taskGroupId = :group WHERE taskId IN (SELECT id FROM tasks WHERE taskGroupId = :group)" +
        " AND taskGroupId IS NOT :group")
    suspend fun assignGroupSessions(group: String)
    @Query("UPDATE focus_sessions SET taskGroupId = :group WHERE id = :id AND taskGroupId IS NOT :group")
    suspend fun assignSession(id: Long, group: String)

    /**
     * Save the editable occurrence, not a replacement for its history. Names are used to find
     * legacy and same-name tasks; after that the group survives renames and deletion.
     */
    @Transaction
    suspend fun saveTask(value: TaskEntity): Long {
        val current = value.id.takeIf { it != 0L }?.let { requireNotNull(getTask(it)) }
        require(current?.archived != true) { "该任务已归档" }
        val title = value.title.trim()
        require(title.isNotEmpty())
        val all = identityTasks()
        val byId = all.associateBy { it.id }
        val names = mutableSetOf(TaskIdentity.key(title))
        current?.let { names.add(TaskIdentity.key(it.title)) }
        val related = mutableSetOf<Long>()
        val groups = mutableSetOf<String>()
        current?.let { related.add(it.id); it.taskGroupId?.let(groups::add) }
        // Include repeat parents/children even if old versions allowed them to be renamed separately.
        do {
            val previousSize = related.size
            val parents = related.mapNotNullTo(mutableSetOf()) { byId[it]?.repeatParentId }
            for (task in all) {
                if (task.id in related || TaskIdentity.key(task.title) in names ||
                    task.taskGroupId?.let { it in groups } == true ||
                    task.repeatParentId?.let { it in related } == true ||
                    task.id in parents) {
                    related.add(task.id)
                    names.add(TaskIdentity.key(task.title))
                    task.taskGroupId?.let(groups::add)
                }
            }
        } while (related.size != previousSize)

        val orphaned = unlinkedSessions()
        val representedGroups = all.mapNotNullTo(mutableSetOf()) { it.taskGroupId }
        val candidates = orphaned.filter { it.taskGroupId?.let { group -> group in groups } == true ||
            (it.taskGroupId !in representedGroups && TaskIdentity.orphanKey(it.taskTitleSnapshot)?.let { key -> key in names } == true) }
        val orphanGroups = candidates.mapNotNullTo(mutableSetOf()) { it.taskGroupId }
        val candidateIds = candidates.mapTo(mutableSetOf()) { it.id }
        val matching = orphaned.filter { it.taskGroupId in orphanGroups || it.id in candidateIds }
        matching.mapNotNullTo(groups) { it.taskGroupId }
        val group = current?.taskGroupId ?: all.firstOrNull { it.id in related && it.taskGroupId != null }?.taskGroupId
            ?: matching.firstNotNullOfOrNull { it.taskGroupId } ?: TaskIdentity.newGroup()
        val longTerm = value.repeatType == TaskRepeat.LONG_TERM
        require(all.none { it.id in related && it.id != current?.id &&
            !it.archived && it.repeatType == TaskRepeat.LONG_TERM }) { "已有同名长期任务，请编辑该长期任务" }

        val renameGroup = current != null && current.title.trim() != title
        val identityChanging = current == null || renameGroup || current.repeatType != value.repeatType ||
            all.any { it.id in related && it.taskGroupId != group } ||
            matching.any { it.taskGroupId != group }
        if (identityChanging) {
            val active = activeSession()
            check(active == null || (active.taskId !in related && active.taskGroupId !in groups &&
                matching.none { it.id == active.id })) { "请先结束相关任务的专注计时" }
        }

        val now = java.time.LocalDate.now().toString()
        val keepOccurrence = current?.repeatParentId != null && value.repeatType == "NONE"
        val saved = value.copy(
            title = title, taskGroupId = group, archived = false,
            completed = if (longTerm) false else value.completed,
            repeatLastDate = if (current != null && current.repeatType == value.repeatType) current.repeatLastDate else now,
            repeatParentId = if (keepOccurrence) current?.repeatParentId else null,
            repeatDate = if (keepOccurrence) current?.repeatDate else null,
            sortOrder = current?.sortOrder ?: value.sortOrder
        )
        val id = if (current == null) insertAtTop(saved) else saved.id.also { update(saved) }

        for (task in all) if (task.id in related && task.id != id) {
            val updated = task.copy(title = if (renameGroup) title else task.title, taskGroupId = group,
                archived = task.archived || longTerm)
            if (updated != task) update(updated)
        }
        assignGroupSessions(group)
        matching.forEach { assignSession(it.id, group) }
        return id
    }

    @Transaction
    suspend fun updateKeepingRepeatCursor(value: TaskEntity) { saveTask(value) }

    /** Archiving keeps the stable identity available even when the final task card is removed. */
    @Transaction
    suspend fun archiveTask(id: Long) {
        val current = getTask(id) ?: return
        if (current.archived) return
        val group = current.taskGroupId ?: saveTask(current).let { requireNotNull(getTask(it)?.taskGroupId) }
        assignGroupSessions(group)
        update(requireNotNull(getTask(id)).copy(archived = true))
    }
    /**
     * Stop a recurring rule (including equivalent legacy templates), not merely one day's copy.
     * All unfinished copies are archived, and completed tasks/history retain their IDs and identity.
     * Read and update in this transaction so date refresh cannot insert a new copy after stopping.
     */
    @Transaction
    suspend fun stopRepeating(id: Long, now: Long) {
        val all = identityTasks()
        val selected = all.firstOrNull { it.id == id } ?: return
        val source = if (selected.repeatParentId == null) selected
            else all.firstOrNull { it.id == selected.repeatParentId } ?: return
        if (!TaskRepeat.isRecurring(source.repeatType)) return
        val templates = all.filter { it.repeatParentId == null && TaskRepeat.sameRule(source, it) }
        if (templates.none { !it.archived }) return
        val ids = templates.mapTo(hashSetOf()) { it.id }
        val activeTaskId = activeSession()?.taskId
        check(activeTaskId == null || all.none {
            it.id == activeTaskId && (it.id in ids || it.repeatParentId in ids)
        }) { "请先结束相关任务的专注计时" }
        for (task in all) {
            if (task.archived) continue
            if (task.id in ids) {
                // A completed first occurrence remains in the completed list, but no longer repeats.
                update(if (task.completed) task.copy(repeatType = "NONE", repeatLastDate = null, updatedAt = now)
                    else task.copy(archived = true, updatedAt = now))
            } else if (task.repeatParentId in ids && !task.completed) {
                update(task.copy(archived = true, updatedAt = now))
            }
        }
    }
    @Query("UPDATE tasks SET completed = :completed, updatedAt = :updatedAt WHERE id = :id AND archived = 0 AND repeatType != 'LONG_TERM'")
    suspend fun setCompleted(id: Long, completed: Boolean, updatedAt: Long)

    @Insert suspend fun insert(value: TaskEntity): Long
    @Update suspend fun update(value: TaskEntity)
    @Delete suspend fun delete(value: TaskEntity)
}
