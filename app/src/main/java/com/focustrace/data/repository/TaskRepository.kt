package com.focustrace.data.repository
import com.focustrace.data.local.dao.TaskDao
import com.focustrace.data.local.entity.TaskEntity
enum class TaskMove { UP, DOWN, TOP }
class TaskRepository(private val tasks: TaskDao) {
    val allTasks = tasks.getAll()
    suspend fun insert(task: TaskEntity): Long {
        require(task.studyGoalMinutes >= 0)
        require(TaskRepeat.valid(task.repeatType))
        return tasks.saveTask(task.copy(id = 0))
    }
    suspend fun refreshRepeats(date: java.time.LocalDate = java.time.LocalDate.now()) =
        tasks.refreshRepeats(date, System.currentTimeMillis())
    suspend fun update(task: TaskEntity) {
        require(task.studyGoalMinutes >= 0)
        require(TaskRepeat.valid(task.repeatType))
        tasks.saveTask(task)
    }
    suspend fun setCompleted(id: Long, completed: Boolean) =
        tasks.setCompleted(id, completed, System.currentTimeMillis())
    suspend fun delete(task: TaskEntity) = tasks.archiveTask(task.id)
    suspend fun stopRepeating(id: Long) = tasks.stopRepeating(id, System.currentTimeMillis())
    suspend fun movePending(id: Long, move: TaskMove) = tasks.movePending(id, move)
}
