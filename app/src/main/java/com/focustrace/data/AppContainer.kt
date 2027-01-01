package com.focustrace.data
import android.content.Context
import com.focustrace.statistics.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.ZoneId
import androidx.room.Room
import com.focustrace.data.local.FocusTraceDatabase
import com.focustrace.data.datastore.SettingsDataStore
import com.focustrace.data.repository.*
class AppContainer(context: Context) {
    val applicationContext: Context = context.applicationContext
    val database = Room.databaseBuilder(applicationContext, FocusTraceDatabase::class.java, "focustrace.db")
        .addMigrations(FocusTraceDatabase.Migration1To2, FocusTraceDatabase.Migration2To3, FocusTraceDatabase.Migration3To4, FocusTraceDatabase.Migration4To5, FocusTraceDatabase.Migration5To6, FocusTraceDatabase.Migration6To7, FocusTraceDatabase.Migration7To8, FocusTraceDatabase.Migration8To9, FocusTraceDatabase.Migration9To10, FocusTraceDatabase.Migration10To11).build()
    private val clock = com.focustrace.focus.AndroidTimerClock(context)
    val pomodoro = com.focustrace.focus.PomodoroEngine(database, clock)
    val taskRepository = TaskRepository(database.taskDao())
    val focusRepository = FocusRepository(database.focusSessionDao(), database.distractionDao())
    val statisticsRepository = StatisticsRepository(database.focusSessionDao())
    private val settingsStore = SettingsDataStore(applicationContext)
    private val backgroundImages = FocusBackgroundImageStore(applicationContext)
    val settingsRepository = SettingsRepository(settingsStore, backgroundImages)
    internal val focusRate = com.focustrace.focus.FocusRateMonitor(clock, pomodoro::elapsedAt,
        settingsStore::claimFocusRate, com.focustrace.notification.FocusRateReminder(applicationContext)::post,
        latest = { database.focusSessionDao().latest() })
    val backupRepository = BackupRepository(applicationContext, database, settingsStore, backgroundImages)
    private val studyApps = com.focustrace.lifecycle.StudyAppTracker(applicationContext)
    val lifecycle = com.focustrace.lifecycle.FocusLifecycleCoordinator(pomodoro, settingsRepository, clock, studyApps)
    internal fun checkStudyApps() {
        if (studyApps.active) lifecycle.checkStudyApps()
    }
    val screenFocusMonitor = com.focustrace.lifecycle.ScreenFocusMonitor(applicationContext, lifecycle::transition)
    val focusAudioRepository = FocusAudioRepository(applicationContext)
    val focusAudioPlayer = com.focustrace.focus.FocusAudioPlayer(applicationContext, focusAudioRepository,
        database.focusSessionDao().observeLatest(), ::startTimerNotification)
    val externalMusic = com.focustrace.focus.ExternalMusicController(applicationContext,
        database.focusSessionDao().observeLatest(), focusAudioPlayer::stop)
    init {
        focusAudioPlayer.localSelected = { externalMusic.state.value.source == com.focustrace.focus.MusicSource.LOCAL }
    }
    internal val focusWidget by lazy {
        com.focustrace.widget.FocusWidgetUpdater(applicationContext, { statisticsRepository.focusSeconds(it) },
            settingsRepository.widgetDailyGoal,
            database.focusSessionDao().observeLatest().map { it?.status?.takeIf { status -> status in 1..3 } }
                .distinctUntilChanged())
    }
    internal val focusStarter = com.focustrace.focus.FocusStarter(this)
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val todayTotals = flow {
        while (true) {
            val zone = ZoneId.systemDefault()
            emit(statisticsRange(LocalDate.now(zone), StatisticsPeriod.DAY, zone))
            delay(60_000)
        }
    }.distinctUntilChanged().flatMapLatest { statisticsRepository.focusSeconds(it) }.distinctUntilChanged()
    internal val studyRoom by lazy { com.focustrace.studyroom.StudyRoomController(
        applicationContext, database.focusSessionDao().observeLatest(), todayTotals, clock, pomodoro::elapsedAt) }
    fun startTimerNotification() = com.focustrace.notification.FocusTimerService.start(applicationContext)
}
