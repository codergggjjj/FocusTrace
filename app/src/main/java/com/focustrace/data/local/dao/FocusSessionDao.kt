package com.focustrace.data.local.dao
import androidx.room.*
import com.focustrace.data.local.entity.FocusSessionEntity
import com.focustrace.statistics.MIN_VALID_FOCUS_SECONDS
import kotlinx.coroutines.flow.Flow

// Keep the original title snapshot intact for reports. Deleted tasks use their snapshot.
private const val STAT_TITLE = "TRIM(COALESCE((SELECT title FROM tasks WHERE id = focus_sessions.taskId), taskTitleSnapshot))"
private const val TITLE_FILTER = " AND (:title IS NULL OR $STAT_TITLE = :title)"

private const val VALID_IN_RANGE = " FROM focus_sessions WHERE startTime < :end AND (endTime > :start OR startTime >= :start)" +
    " AND endTime IS NOT NULL AND status IN (3, 4) AND focusSeconds > $MIN_VALID_FOCUS_SECONDS"

// Same cumulative rounding as focusSecondsBetween. Keep the indexed startTime upper bound.
// Sessions whose wall clock moved backwards still belong to their start date.
private const val RANGE_SECONDS = """
    (CASE WHEN endTime <= :end THEN focusSeconds
          ELSE CAST(focusSeconds * 1.0 * (:end - startTime) / (endTime - startTime) AS INTEGER) END
     - CASE WHEN startTime >= :start THEN 0
          ELSE CAST(focusSeconds * 1.0 * (:start - startTime) / (endTime - startTime) AS INTEGER) END)
"""
private const val DAY_SECONDS = """
    CASE WHEN startTime >= :dayEnd OR (endTime <= :dayStart AND startTime < :dayStart) THEN 0
         ELSE (CASE WHEN endTime <= :dayEnd THEN focusSeconds
                    ELSE CAST(focusSeconds * 1.0 * (:dayEnd - startTime) / (endTime - startTime) AS INTEGER) END
             - CASE WHEN startTime >= :dayStart THEN 0
                    ELSE CAST(focusSeconds * 1.0 * (:dayStart - startTime) / (endTime - startTime) AS INTEGER) END)
    END
"""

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
    @Query("SELECT EXISTS(SELECT 1 FROM focus_sessions WHERE status IN (3, 4) AND endTime IS NOT NULL AND focusSeconds > " +
        MIN_VALID_FOCUS_SECONDS + " AND startTime < :end AND endTime > :start AND (:excludeId IS NULL OR id != :excludeId))")
    suspend fun hasFinishedOverlap(start: Long, end: Long, excludeId: Long?): Boolean

    @Transaction
    suspend fun saveManualChecked(id: Long?, value: FocusSessionEntity, allowOverlap: Boolean) {
        val end = checkNotNull(value.endTime)
        if (!allowOverlap && hasFinishedOverlap(value.startTime, end, id)) {
            throw com.focustrace.focus.ManualRecordOverlapException()
        }
        if (id == null) insert(value)
        else check(updateManual(id, value.startTime, end, value.focusSeconds, value.elapsedMillis,
            value.taskId, value.taskTitleSnapshot, value.note) == 1) { "记录不存在或不是手动记录" }
    }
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
    @Query("SELECT *, taskTitleSnapshot AS statisticsTitle FROM focus_sessions WHERE taskId = :taskId AND endTime IS NOT NULL AND status IN (3, 4) AND focusSeconds > 300 ORDER BY startTime DESC, id DESC")
    fun observeTaskStatistics(taskId: Long): Flow<List<com.focustrace.data.local.entity.StatisticsRecord>>
    @Transaction
    @Query("SELECT * FROM focus_sessions WHERE id = :id")
    fun observeReport(id: Long): Flow<com.focustrace.data.local.entity.SessionWithDistractions?>
    @Transaction
    @Query("SELECT *, $STAT_TITLE AS statisticsTitle" + VALID_IN_RANGE + TITLE_FILTER + " ORDER BY startTime, id")
    fun observeStatistics(start: Long, end: Long, title: String? = null): Flow<List<com.focustrace.data.local.entity.StatisticsRecord>>
    @Query("SELECT COALESCE(SUM($RANGE_SECONDS), 0)" + VALID_IN_RANGE + " AND (:taskId IS NULL OR taskId = :taskId)" + TITLE_FILTER)
    fun observeFocusSeconds(start: Long, end: Long, taskId: Long?, title: String? = null): Flow<Long>
    @Query("SELECT taskId, SUM($RANGE_SECONDS) AS seconds, COUNT(*) AS sessions" + VALID_IN_RANGE + " AND ($RANGE_SECONDS) > 0 GROUP BY taskId")
    fun observeTaskTotals(start: Long, end: Long): Flow<List<TaskFocusTotal>>
    @Query("SELECT COALESCE(SUM($DAY_SECONDS), 0) AS dailySeconds," +
        " COALESCE(SUM($RANGE_SECONDS), 0) AS weeklySeconds" + VALID_IN_RANGE)
    fun observeGoalTotals(start: Long, end: Long, dayStart: Long, dayEnd: Long): Flow<GoalFocusTotals>
    @Query("SELECT * FROM focus_sessions WHERE endTime IS NOT NULL AND status IN (3, 4) AND focusSeconds > 300" + TITLE_FILTER + " ORDER BY startTime")
    fun observeValidSessions(title: String? = null): Flow<List<FocusSessionEntity>>
    @Insert suspend fun insert(value: FocusSessionEntity): Long
    @Update suspend fun update(value: FocusSessionEntity)
    @Delete suspend fun delete(value: FocusSessionEntity)
    @Query("SELECT * FROM focus_sessions WHERE startTime >= :start AND startTime < :end ORDER BY startTime DESC")
    fun getSessionsBetween(start: Long, end: Long): Flow<List<FocusSessionEntity>>
    @Query("SELECT * FROM focus_sessions WHERE id = :id")
    suspend fun getSession(id: Long): FocusSessionEntity?
}
