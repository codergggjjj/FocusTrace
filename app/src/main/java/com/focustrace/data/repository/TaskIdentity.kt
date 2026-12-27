package com.focustrace.data.repository

import java.util.Locale
import java.util.UUID

/** A task's scheduled occurrence and its lifetime statistics identity are independent. */
internal object TaskIdentity {
    fun key(title: String): String = title.trim().lowercase(Locale.ROOT)
    fun orphanKey(title: String?): String? = title?.let(::key)
        ?.takeIf { it.isNotEmpty() && it != "自由专注" }
    fun newGroup(): String = UUID.randomUUID().toString()
    fun legacyGroup(key: String): String = UUID.nameUUIDFromBytes("FocusTrace:$key".toByteArray(Charsets.UTF_8)).toString()

    data class LegacyTask(val id: Long, val title: String, val parentId: Long?)
    data class LegacyGroups(val byId: Map<Long, String>, val byName: Map<String, String>) {
        fun session(taskId: Long?, snapshot: String?): String? =
            taskId?.let(byId::get) ?: TaskIdentity.orphanKey(snapshot)?.let { byName[it] ?: TaskIdentity.legacyGroup(it) }
    }

    /** Never rewrite session IDs, timestamps or snapshots when importing pre-identity data. */
    fun legacyGroups(tasks: List<LegacyTask>): LegacyGroups {
        val parents = tasks.associate { it.id to it.id }.toMutableMap()
        fun root(id: Long): Long {
            var value = id
            while (parents.getValue(value) != value) value = parents.getValue(value)
            var cursor = id
            while (parents.getValue(cursor) != value) {
                val next = parents.getValue(cursor)
                parents[cursor] = value
                cursor = next
            }
            return value
        }
        fun join(a: Long, b: Long) {
            val first = root(a); val second = root(b)
            if (first != second) parents[maxOf(first, second)] = minOf(first, second)
        }
        val byTitle = mutableMapOf<String, Long>()
        for (task in tasks) {
            byTitle.putIfAbsent(key(task.title), task.id)?.let { join(task.id, it) }
            task.parentId?.takeIf { it in parents }?.let { join(task.id, it) }
        }
        val names = tasks.associate { it.id to key(it.title) }
        val byId = tasks.associate { it.id to legacyGroup(names.getValue(root(it.id))) }
        return LegacyGroups(byId, tasks.associate { key(it.title) to byId.getValue(it.id) })
    }
}
