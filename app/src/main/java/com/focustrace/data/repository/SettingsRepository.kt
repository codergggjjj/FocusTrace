package com.focustrace.data.repository
import android.net.Uri
import com.focustrace.data.datastore.SettingsDataStore
import com.focustrace.data.datastore.ThemeMode
import com.focustrace.data.datastore.UserSettings
import kotlinx.coroutines.flow.first
import com.focustrace.statistics.StatisticsPeriod
import java.time.LocalDate
class SettingsRepository(private val store: SettingsDataStore, private val images: FocusBackgroundImageStore) {
    val settings = store.settings
    internal val studyApps = store.studyApps
    internal suspend fun setStudyApp(name: String, enabled: Boolean) = store.setStudyApp(name, enabled)
    internal val widgetDailyGoal = store.widgetDailyGoal
    internal val phoneStudySession = store.phoneStudySession
    internal suspend fun setPhoneStudy(sessionKey: String, enabled: Boolean) = store.setPhoneStudy(sessionKey, enabled)
    suspend fun setTheme(mode: ThemeMode) = store.setTheme(mode)
    suspend fun setDistractionThreshold(seconds: Int) = store.setDistractionThreshold(seconds)
    suspend fun setFocusRateThreshold(percent: Int) = store.setFocusRateThreshold(percent)
    suspend fun setLearningGoals(daily: Int, weekly: Int) = store.setLearningGoals(daily, weekly)
    internal suspend fun claimGoalCelebration(period: StatisticsPeriod, start: LocalDate, targetMinutes: Int) =
        store.claimGoalCelebration(period, start, targetMinutes)
    suspend fun updateTimerDefaults(pomodoro: Int, rest: Int, threshold: Int,
        autoBreak: Boolean, autoFocus: Boolean, sound: Boolean) =
        store.updateTimerDefaults(pomodoro, rest, threshold, autoBreak, autoFocus, sound)

    suspend fun update(settings: UserSettings) {
        val previous = store.settings.first().focusBackgroundCustomPath
        store.update(settings)
        if (previous != settings.focusBackgroundCustomPath) images.deleteOwned(previous)
    }
    suspend fun imageForSession(sessionId: Long) = store.imageForSession(sessionId)
    suspend fun importBackground(uri: Uri) {
        val path = images.import(uri)
        try {
            update(store.settings.first().copy(focusBackgroundCustomPath = path, focusBackgroundEnabled = true))
        } catch (e: Exception) {
            images.deleteOwned(path)
            throw e
        }
    }
}
