package com.focustrace.data.datastore
import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.distinctUntilChanged
import org.json.JSONObject
import org.json.JSONException
import java.security.MessageDigest
import java.io.IOException
import java.time.LocalDate
import com.focustrace.statistics.StatisticsPeriod
import com.focustrace.statistics.statisticsRange
import java.time.ZoneId
import kotlin.random.Random
private val Context.settingsStore by preferencesDataStore(name = "settings")
enum class ThemeMode { SYSTEM, LIGHT, DARK, WARM_JOURNAL, SOFT_BLUE, INK_MINIMAL, APRICOT_DAWN, DEEP_SEA, CELADON_MIST, VIOLET_DUSK }
const val DEFAULT_FOCUS_RATE_THRESHOLD = 80
const val MAX_DAILY_GOAL_MINUTES = 1440
const val MAX_WEEKLY_GOAL_MINUTES = 10080
fun validateLearningGoalMinutes(daily: Int, weekly: Int) {
    require(daily in 0..MAX_DAILY_GOAL_MINUTES) { "每日目标必须在 0–1440 分钟之间" }
    require(weekly in 0..MAX_WEEKLY_GOAL_MINUTES) { "每周目标必须在 0–10080 分钟之间" }
}
data class UserSettings(
    val pomodoroMinutes: Int = 25,
    val breakMinutes: Int = 5,
    val distractionThreshold: Int = 3,
    val autoStartBreak: Boolean = true,
    val autoStartFocus: Boolean = false,
    val soundEnabled: Boolean = true,
    val darkMode: ThemeMode = ThemeMode.SYSTEM,
    val focusBackgroundEnabled: Boolean = true,
    val focusBackgroundRandom: Boolean = true,
    val focusBackgroundIds: Set<String> = FocusBackgrounds.ids.toSet(),
    val focusBackgroundSelectedId: String = FocusBackgrounds.LAKE,
    val focusBackgroundCustomPath: String? = null,
    val dailyGoalMinutes: Int = 0,
    val weeklyGoalMinutes: Int = 0,
    val focusRateThreshold: Int = DEFAULT_FOCUS_RATE_THRESHOLD
)
/** A private receipt committed atomically with restored preferences, not part of exported settings. */
internal data class PendingRestore(
    val operationId: String, val slot: Int, val createdAt: Long, val digest: String,
    val sourceSlot: Int? = null, val sourceKnown: Boolean = true
) {
    fun encode() = JSONObject().put("operationId", operationId).put("slot", slot)
        .put("createdAt", createdAt).put("digest", digest).apply {
            if (sourceKnown) put("sourceSlot", sourceSlot ?: JSONObject.NULL)
        }.toString()

    companion object {
        fun decode(raw: String): PendingRestore = JSONObject(raw).let {
            val sourceSlot = if (it.isNull("sourceSlot")) null else {
                val value = it.get("sourceSlot")
                require(value is Int && value in 0..1) { "恢复来源无效" }
                value
            }
            val id = it.get("operationId")
            val slot = it.get("slot")
            val digest = it.get("digest")
            val createdAt = when (val value = it.get("createdAt")) {
                is Int -> value.toLong()
                is Long -> value
                else -> throw IllegalArgumentException("恢复时间无效")
            }
            require(id is String && slot is Int && digest is String) { "恢复状态无效" }
            PendingRestore(id, slot, createdAt, digest, sourceSlot, sourceKnown = it.has("sourceSlot"))
                .also { receipt ->
                    require(receipt.operationId.isNotBlank() && !receipt.operationId.startsWith("malformed:") &&
                        receipt.slot in 0..1 && receipt.sourceSlot != receipt.slot &&
                        receipt.createdAt > 0 && receipt.digest.matches(Regex("[0-9a-f]{64}"))) { "恢复状态无效" }
                }
        }
    }
}

/** Only malformed raw JSON, not DataStore I/O failure, permits an explicit keep-current token. */
internal class MalformedRestoreReceipt(raw: String) : IllegalStateException("恢复状态凭据损坏") {
    val token = "malformed:" + MessageDigest.getInstance("SHA-256")
        .digest(raw.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 0xff) }
}

private fun decodeReceipt(raw: String): PendingRestore = try {
    PendingRestore.decode(raw)
} catch (_: JSONException) {
    throw MalformedRestoreReceipt(raw)
} catch (_: IllegalArgumentException) {
    throw MalformedRestoreReceipt(raw)
}

class SettingsDataStore internal constructor(private val store: DataStore<Preferences>) {
    constructor(context: Context) : this(context.applicationContext.settingsStore)
    private object Keys {
        val pomodoro = intPreferencesKey("pomodoro_minutes")
        val rest = intPreferencesKey("break_minutes")
        val threshold = intPreferencesKey("distraction_threshold")
        val focusRateThreshold = intPreferencesKey("focus_rate_threshold")
        val focusRateSession = stringPreferencesKey("focus_rate_sample_session")
        val focusRateInterval = longPreferencesKey("focus_rate_sample_interval")
        val focusRatePercent = intPreferencesKey("focus_rate_sample_percent")
        val phoneStudySession = stringPreferencesKey("phone_study_session")
        val autoBreak = booleanPreferencesKey("auto_start_break")
        val autoFocus = booleanPreferencesKey("auto_start_focus")
        val sound = booleanPreferencesKey("sound_enabled")
        val theme = stringPreferencesKey("dark_mode")
        val backgroundEnabled = booleanPreferencesKey("focus_background_enabled")
        val backgroundRandom = booleanPreferencesKey("focus_background_random")
        val backgroundIds = stringSetPreferencesKey("focus_background_ids")
        val backgroundSelectedId = stringPreferencesKey("focus_background_selected_id")
        val backgroundCustomPath = stringPreferencesKey("focus_background_custom_path")
        val backgroundSessionId = longPreferencesKey("focus_background_session_id")
        val backgroundSessionImage = stringPreferencesKey("focus_background_session_image")
        val dailyGoal = intPreferencesKey("daily_goal_minutes")
        val weeklyGoal = intPreferencesKey("weekly_goal_minutes")
        val pendingRestore = stringPreferencesKey("pending_restore_v1")
        val dailyGoalCelebration = longPreferencesKey("daily_goal_celebration_day")
        val weeklyGoalCelebration = longPreferencesKey("weekly_goal_celebration_start")
    }
    private fun decodeSettings(p: Preferences) = UserSettings(p[Keys.pomodoro] ?: 25, p[Keys.rest] ?: 5, p[Keys.threshold] ?: 3,
            p[Keys.autoBreak] ?: true, p[Keys.autoFocus] ?: false, p[Keys.sound] ?: true,
            ThemeMode.entries.firstOrNull { it.name == p[Keys.theme] } ?: ThemeMode.SYSTEM,
            p[Keys.backgroundEnabled] ?: true, p[Keys.backgroundRandom] ?: true,
            (p[Keys.backgroundIds] ?: FocusBackgrounds.ids.toSet()).intersect(FocusBackgrounds.ids.toSet()),
            p[Keys.backgroundSelectedId]?.takeIf { it in FocusBackgrounds.ids } ?: FocusBackgrounds.LAKE,
            p[Keys.backgroundCustomPath],
            (p[Keys.dailyGoal] ?: 0).coerceIn(0, MAX_DAILY_GOAL_MINUTES),
            (p[Keys.weeklyGoal] ?: 0).coerceIn(0, MAX_WEEKLY_GOAL_MINUTES),
            (p[Keys.focusRateThreshold] ?: DEFAULT_FOCUS_RATE_THRESHOLD).coerceIn(0, 100))
    val settings = store.data.catch { if (it is IOException) emit(emptyPreferences()) else throw it }.map(::decodeSettings)
    internal suspend fun strictSettings(): UserSettings = decodeSettings(store.data.first())
    // The launcher widget retries read failures instead of displaying a default as a saved goal.
    internal val widgetDailyGoal = store.data.map { decodeSettings(it).dailyGoalMinutes }.distinctUntilChanged()
    suspend fun setDistractionThreshold(seconds: Int) {
        require(seconds in 0..86400)
        store.edit { it[Keys.threshold] = seconds }
    }
    suspend fun setFocusRateThreshold(percent: Int) {
        require(percent in 0..100)
        store.edit { it[Keys.focusRateThreshold] = percent }
    }

    /** Commit at most one sample for a round/interval before issuing its reminder. */
    internal suspend fun claimFocusRate(sample: com.focustrace.focus.FocusRateSample): com.focustrace.focus.FocusRateClaim {
        var result: com.focustrace.focus.FocusRateClaim? = null
        store.edit { p ->
            val previous = p[Keys.focusRateInterval]
            val percent = p[Keys.focusRatePercent]
            val already = p[Keys.focusRateSession] == sample.sessionKey &&
                previous != null && previous >= sample.interval && percent != null && percent in 0..100
            val reading = if (already) sample.copy(interval = checkNotNull(previous), percent = checkNotNull(percent)) else {
                p[Keys.focusRateSession] = sample.sessionKey
                p[Keys.focusRateInterval] = sample.interval
                p[Keys.focusRatePercent] = sample.percent
                sample
            }
            result = com.focustrace.focus.FocusRateClaim(reading, !already,
                (p[Keys.focusRateThreshold] ?: DEFAULT_FOCUS_RATE_THRESHOLD).coerceIn(0, 100),
                p[Keys.sound] ?: true)
        }
        return checkNotNull(result)
    }
    // Device-local package names. Never import permissions or selections from a backup.
    private val studyAppsKey = stringSetPreferencesKey("study_apps")
    internal val studyApps = store.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it[studyAppsKey].orEmpty() }

    internal suspend fun setStudyApp(name: String, enabled: Boolean) {
        store.edit { p ->
            val current = p[studyAppsKey].orEmpty()
            p[studyAppsKey] = if (enabled) current + name else current - name
        }
    }

    internal val phoneStudySession = store.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { it[Keys.phoneStudySession] }

    internal suspend fun setPhoneStudy(sessionKey: String, enabled: Boolean) {
        store.edit {
            if (enabled) it[Keys.phoneStudySession] = sessionKey
            else if (it[Keys.phoneStudySession] == sessionKey) it.remove(Keys.phoneStudySession)
        }
    }
    suspend fun setTheme(mode: ThemeMode) {
        store.edit { it[Keys.theme] = mode.name }
    }
    private fun validateSettings(value: UserSettings) {
        validateLearningGoalMinutes(value.dailyGoalMinutes, value.weeklyGoalMinutes)
        require(value.pomodoroMinutes in 1..1440 && value.breakMinutes in 1..1440 && value.distractionThreshold in 0..86400)
        require(value.focusRateThreshold in 0..100)
        require(value.focusBackgroundSelectedId in FocusBackgrounds.ids)
        require(value.focusBackgroundIds.all { it in FocusBackgrounds.ids })
    }
    private fun writeSettings(p: MutablePreferences, value: UserSettings) {
        p[Keys.pomodoro] = value.pomodoroMinutes
        p[Keys.rest] = value.breakMinutes
        p[Keys.threshold] = value.distractionThreshold
        p[Keys.focusRateThreshold] = value.focusRateThreshold
        p[Keys.autoBreak] = value.autoStartBreak
        p[Keys.autoFocus] = value.autoStartFocus
        p[Keys.sound] = value.soundEnabled
        p[Keys.theme] = value.darkMode.name
        p[Keys.dailyGoal] = value.dailyGoalMinutes
        p[Keys.weeklyGoal] = value.weeklyGoalMinutes
        p[Keys.backgroundEnabled] = value.focusBackgroundEnabled
        p[Keys.backgroundRandom] = value.focusBackgroundRandom
        p[Keys.backgroundIds] = value.focusBackgroundIds
        p[Keys.backgroundSelectedId] = value.focusBackgroundSelectedId
        if (value.focusBackgroundCustomPath == null) p.remove(Keys.backgroundCustomPath)
        else p[Keys.backgroundCustomPath] = value.focusBackgroundCustomPath
    }

    suspend fun update(value: UserSettings) {
        validateSettings(value)
        store.edit { p -> writeSettings(p, value) }
    }

    // Strict read: a damaged/unreadable receipt must never look like a clear recovery state.
    internal suspend fun pendingRestore(): PendingRestore? =
        store.data.first()[Keys.pendingRestore]?.let(::decodeReceipt)

    // Revalidate the malformed receipt in the same atomic edit; do not clear for I/O failures.
    internal suspend fun acknowledgeMalformedRestore(token: String) {
        store.edit { p ->
            val raw = p[Keys.pendingRestore] ?: error("恢复状态已变化")
            val malformed = try {
                decodeReceipt(raw)
                error("恢复状态已变化")
            } catch (e: MalformedRestoreReceipt) { e }
            check(malformed.token == token) { "恢复状态已变化" }
            p.remove(Keys.pendingRestore)
        }
    }

    internal suspend fun applyRestore(value: UserSettings, receipt: PendingRestore, expectedId: String?) {
        validateSettings(value)
        store.edit { p ->
            check(p[Keys.pendingRestore]?.let { PendingRestore.decode(it) }?.operationId == expectedId) { "恢复状态已变化" }
            writeSettings(p, value)
            p[Keys.pendingRestore] = receipt.encode()
        }
    }

    internal suspend fun acknowledgeRestore(id: String) {
        store.edit { p ->
            check(p[Keys.pendingRestore]?.let { PendingRestore.decode(it) }?.operationId == id) { "恢复状态已变化" }
            p.remove(Keys.pendingRestore)
        }
    }

    internal suspend fun rollbackRestore(id: String, previous: UserSettings, priorReceipt: PendingRestore?) {
        validateSettings(previous)
        store.edit { p ->
            check(p[Keys.pendingRestore]?.let { PendingRestore.decode(it) }?.operationId == id) { "恢复状态已变化" }
            writeSettings(p, previous)
            if (priorReceipt == null) p.remove(Keys.pendingRestore)
            else p[Keys.pendingRestore] = priorReceipt.encode()
        }
    }
    /** Save only the timer editor's fields; an immediate theme pick never gets rolled back by a stale draft. */
    suspend fun updateTimerDefaults(pomodoro: Int, rest: Int, threshold: Int,
        autoBreak: Boolean, autoFocus: Boolean, sound: Boolean) {
        require(pomodoro in 1..1440 && rest in 1..1440 && threshold in 0..86400)
        store.edit { p ->
            p[Keys.pomodoro] = pomodoro
            p[Keys.rest] = rest
            p[Keys.threshold] = threshold
            p[Keys.autoBreak] = autoBreak
            p[Keys.autoFocus] = autoFocus
            p[Keys.sound] = sound
        }
    }

    suspend fun setLearningGoals(daily: Int, weekly: Int) {
        validateLearningGoalMinutes(daily, weekly)
        store.edit { p ->
            p[Keys.dailyGoal] = daily
            p[Keys.weeklyGoal] = weekly
        }
    }
    internal suspend fun claimGoalCelebration(period: StatisticsPeriod, start: LocalDate, targetMinutes: Int): Boolean {
        val (targetKey, celebrationKey) = when (period) {
            StatisticsPeriod.DAY -> Keys.dailyGoal to Keys.dailyGoalCelebration
            StatisticsPeriod.WEEK -> Keys.weeklyGoal to Keys.weeklyGoalCelebration
            else -> return false
        }
        var claimed = false
        store.edit { preferences ->
            val zone = ZoneId.systemDefault()
            val epoch = start.toEpochDay()
            if (targetMinutes > 0 && preferences[targetKey] == targetMinutes &&
                statisticsRange(LocalDate.now(zone), period, zone).start == start &&
                epoch > (preferences[celebrationKey] ?: Long.MIN_VALUE)) {
                preferences[celebrationKey] = epoch
                claimed = true
            }
        }
        return claimed
    }
    suspend fun imageForSession(sessionId: Long): String {
        var image = FocusBackgrounds.LAKE
        store.edit { p ->
            val enabled = (p[Keys.backgroundIds] ?: FocusBackgrounds.ids.toSet()).intersect(FocusBackgrounds.ids.toSet())
            val choices = FocusBackgrounds.ids.filter { it in enabled }.ifEmpty { FocusBackgrounds.ids }
            val stored = p[Keys.backgroundSessionImage]
            image = if (p[Keys.backgroundSessionId] == sessionId && stored in choices) stored!!
                else choices.random(Random.Default)
            p[Keys.backgroundSessionId] = sessionId
            p[Keys.backgroundSessionImage] = image
        }
        return image
    }
}
