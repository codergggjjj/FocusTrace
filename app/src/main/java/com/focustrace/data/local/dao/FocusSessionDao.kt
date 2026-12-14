package com.focustrace.data.local.dao
import androidx.room.*
import com.focustrace.data.local.entity.FocusSessionEntity
import com.focustrace.statistics.MIN_VALID_FOCUS_SECONDS
import kotlinx.coroutines.flow.Flow

private const val VALID_IN_RANGE = " FROM focus_sessions WHERE startTime >= :start AND startTime < :end" +
    " AND endTime IS NOT NULL AND status IN (3, 4) AND focusSeconds > $MIN_VALID_FOCUS_SECONDS"

data class TaskFocusTotal(val taskId: Long?, val seconds: Long, val sessions: Int)
data class GoalFocusTotals(val dailySeconds: Long, val weeklySeconds: Long)

@Dao
interface FocusSessionDao {
    @Query("SELECT * FROM focus_sessions ORDER BY startTime DESC, id DESC")
    fun getAll(): Flow<List<FocusSessionEntity>>
    @Query("SELECT * FROM focus_sessions WHERE source = 'TIMER' ORDER BY id DESC LIMIT 1")
    suspend fun latest(): FocusSessionEntity?
    @Query("SELECT * FROM focus_sessions WHERE source = 'TIMER' ORDER BY id DESC LIMIT 1")
    fun observeLatest(): Flow<FocusSessionEntity?>
    @Query("SELECT id FROM focus_sessions WHERE source = 'TIMER' AND endTime IS NOT NULL AND status IN (3, 4) AND focusSeconds > 300 ORDER BY id DESC LIMIT 1")
    fun observeLatestValidReportId(): Flow<Long?>
    @Query("SELECT title FROM tasks WHERE id = :id")
    suspend fun taskTitle(id: Long): String?
    @Query("UPDATE focus_sessions SET startTime = :start, endTime = :end, focusSeconds = :seconds, elapsedMillis = :millis, taskId = :taskId, taskTitleSnapshot = :title, note = :note WHERE id = :id AND source = 'MANUAL' AND status = 4")
    suspend fun updateManual(id: Long, start: Long, end: Long, seconds: Long, millis: Long, taskId: Long?, title: String?, note: String?): Int
    // Keep the recorded timer interval and distraction history intact.
    @Query("UPDATE focus_sessions SET focusSeconds = :seconds WHERE id = :id AND source = 'TIMER' AND status = 4 AND endTime IS NOT NULL")
    suspend fun updateTimerDuration(id: Long, seconds: Long): Int
    @Query("DELETE FROM focus_sessions WHERE id = :id AND source = 'MANUAL' AND status = 4")
    suspend fun deleteManual(id: Long): Int
    // Guard and delete in one statement, so a live timer cannot be removed by a stale UI.
    @Query("DELETE FROM focus_sessions WHERE id = :id AND endTime IS NOT NULL AND status = 4")
    suspend fun deleteFinished(id: Long): Int
    @Query("SELECT COALESCE(SUM(focusSeconds), 0) FROM focus_sessions WHERE taskId = :taskId AND endTime IS NOT NULL AND status IN (3, 4) AND focusSeconds > 300")
    fun observeTaskFocusSeconds(taskId: Long): Flow<Long>
    @Transaction
    @Query("SELECT * FROM focus_sessions WHERE taskId = :taskId AND endTime IS NOT NULL AND status IN (3, 4) AND focusSeconds > 300 ORDER BY startTime DESC, id DESC")
    fun observeTaskStatistics(taskId: Long): Flow<List<com.focustrace.data.local.entity.StatisticsRecord>>
    @Transaction
    @Query("SELECT * FROM focus_sessions WHERE id = :id")
    fun observeReport(id: Long): Flow<com.focustrace.data.local.entity.SessionWithDistractions?>
    @Transaction
    @Query("SELECT *" + VALID_IN_RANGE + " ORDER BY startTime, id")
    fun observeStatistics(start: Long, end: Long): Flow<List<com.focustrace.data.local.entity.StatisticsRecord>>
    @Query("SELECT COALESCE(SUM(focusSeconds), 0)" + VALID_IN_RANGE + " AND (:taskId IS NULL OR taskId = :taskId)")
    fun observeFocusSeconds(start: Long, end: Long, taskId: Long?): Flow<Long>
    @Query("SELECT taskId, SUM(focusSeconds) AS seconds, COUNT(*) AS sessions" + VALID_IN_RANGE + " GROUP BY taskId")
    fun observeTaskTotals(start: Long, end: Long): Flow<List<TaskFocusTotal>>
    @Query("SELECT COALESCE(SUM(CASE WHEN startTime >= :dayStart AND startTime < :dayEnd THEN focusSeconds ELSE 0 END), 0) AS dailySeconds," +
        " COALESCE(SUM(focusSeconds), 0) AS weeklySeconds" + VALID_IN_RANGE)
    fun observeGoalTotals(start: Long, end: Long, dayStart: Long, dayEnd: Long): Flow<GoalFocusTotals>
    @Query("SELECT * FROM focus_sessions WHERE endTime IS NOT NULL AND status IN (3, 4) AND focusSeconds > 300 ORDER BY startTime")
    fun observeValidSessions(): Flow<List<FocusSessionEntity>>
    @Insert suspend fun insert(value: FocusSessionEntity): Long
    @Update suspend fun update(value: FocusSessionEntity)
    @Delete suspend fun delete(value: FocusSessionEntity)
    @Query("SELECT * FROM focus_sessions WHERE startTime >= :start AND startTime < :end ORDER BY startTime DESC")
    fun getSessionsBetween(start: Long, end: Long): Flow<List<FocusSessionEntity>>
    @Query("SELECT * FROM focus_sessions WHERE id = :id")
    suspend fun getSession(id: Long): FocusSessionEntity?
}
