package com.focustrace.data.repository

import com.focustrace.data.local.entity.TaskEntity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

object TaskRepeat {
    private data class Rule(val title: String, val repeat: String, val timer: Int, val minutes: Int, val goal: Int)

    private fun key(task: TaskEntity, repeat: String) = Rule(task.title.trim(), repeat, task.timerType,
        if (task.timerType == 0) task.targetMinutes else 0, task.studyGoalMinutes)

    fun groups(templates: List<TaskEntity>): Collection<List<TaskEntity>> =
        templates.groupBy { key(it, it.repeatType) }.values

    // Retain independent one-off tasks, including those that happen to have the same title.
    fun pending(tasks: List<TaskEntity>, date: LocalDate): List<TaskEntity> {
        val today = date.toString()
        val zone = ZoneId.systemDefault()
        val templates = tasks.filter { it.repeatType != "NONE" && it.repeatParentId == null }.associateBy { it.id }
        val seen = mutableSetOf<Rule>()
        fun todayKey(task: TaskEntity): Rule? {
            if (task.repeatDate != null) {
                if (task.repeatDate != today) return null
                val rule = task.repeatParentId?.let { templates[it]?.repeatType }
                return key(task, rule ?: "orphan:${task.repeatParentId}")
            }
            if (task.repeatType == "NONE" ||
                Instant.ofEpochMilli(task.createdAt).atZone(zone).toLocalDate() != date) return null
            return key(task, task.repeatType)
        }
        // Completing one of several identical copies must not reveal another copy.
        for (task in tasks) if (task.completed) todayKey(task)?.let { seen.add(it) }
        return tasks.filter { task ->
            !task.completed && ((task.repeatType == "NONE" && task.repeatDate == null) ||
                todayKey(task)?.let { seen.add(it) } == true)
        }
    }

    fun valid(rule: String): Boolean = rule in listOf("NONE", "DAILY", "WEEKDAYS") ||
        (rule.startsWith("DAYS:") && rule.removePrefix("DAYS:").let { days ->
            days.isNotEmpty() && days.all { it in '1'..'7' } && days.toSet().size == days.length
        })
    fun due(rule: String, date: LocalDate): Boolean = when (rule) {
        "DAILY" -> true
        "WEEKDAYS" -> date.dayOfWeek.value <= 5
        else -> valid(rule) && rule.startsWith("DAYS:") && date.dayOfWeek.value.toString() in rule.removePrefix("DAYS:")
    }
    fun label(rule: String): String = when (rule) {
        "NONE" -> "不重复"
        "DAILY" -> "每天"
        "WEEKDAYS" -> "工作日（周一至周五）"
        else -> if (valid(rule)) "每周 " + rule.removePrefix("DAYS:").map { "一二三四五六日"[it - '1'] }.joinToString("、") else "不重复"
    }
}
