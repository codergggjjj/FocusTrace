package com.focustrace.focus

import com.focustrace.data.local.entity.FocusSessionEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import kotlin.math.roundToInt

internal const val FOCUS_RATE_INTERVAL_MS = 9 * 60 * 1000L

internal data class FocusRateSample(val sessionKey: String, val interval: Long, val percent: Int)
internal data class FocusRateClaim(val sample: FocusRateSample, val newlyClaimed: Boolean,
    val threshold: Int, val soundEnabled: Boolean) {
    val shouldRemind: Boolean get() = newlyClaimed && threshold > 0 && sample.percent < threshold
}

/**
 * Match the report's focus/(focus+distraction) formula. Count the current departure
 * using the threshold captured when it began; pause/rest never advance the interval.
 */
internal fun focusRateSample(session: FocusSessionEntity, at: TimerInstant, elapsed: Long,
    allowEarlySettled: Boolean = false): FocusRateSample? {
    if (session.status != FocusStatus.FOCUSING.code &&
        !(allowEarlySettled && session.status == FocusStatus.PAUSED.code)) return null
    if (allowEarlySettled && session.backgroundWall != null) return null
    val pending = session.backgroundWall?.let { background ->
        (if (session.backgroundBoot >= 0 && session.backgroundBoot == at.boot)
            at.elapsed - session.backgroundElapsed else at.wall - background).coerceAtLeast(0)
    } ?: 0L
    val qualifies = session.backgroundWall != null && pending >= session.backgroundThresholdMillis
    val effective = (elapsed + if (qualifies) 0L else pending).coerceAtLeast(0).let {
        if (session.type == 0) it.coerceAtMost(session.plannedSeconds * 1000) else it
    }
    // Persisted distraction is second-rounded. Use the same rounding for a pending
    // qualified absence, so settling it does not trigger an extra checkpoint.
    val distracted = session.distractionSeconds.coerceAtLeast(0) * 1000L +
        if (qualifies) (pending / 1000) * 1000 else 0L
    val total = effective + distracted
    if (total <= 0 || (!allowEarlySettled && total < FOCUS_RATE_INTERVAL_MS)) return null
    return FocusRateSample(session.phoneStudyKey, total / FOCUS_RATE_INTERVAL_MS,
        (100.0 * effective / total).roundToInt().coerceIn(0, 100))
}

/**
 * A single application-level monitor shared by the service and its on-screen
 * fallback. Local snapshots are cheap; persistence occurs only at a 9-minute boundary.
 */
internal class FocusRateMonitor(
    private val clock: TimerClock,
    private val elapsedAt: (FocusSessionEntity, TimerInstant) -> Long,
    private val claim: suspend (FocusRateSample) -> FocusRateClaim,
    private val remind: (FocusRateClaim) -> Unit,
    private val latest: suspend (FocusSessionEntity) -> FocusSessionEntity? = { it }
) {
    private val lock = Mutex()
    private val _sample = MutableStateFlow<FocusRateSample?>(null)
    val sample = _sample.asStateFlow()
    // The display can refresh between checks; keep the reminder checkpoint distinct.
    private var lastPeriodic: FocusRateSample? = null
    private var lastSettled: Pair<String, Int>? = null
    private var retryAfter = 0L
    private var retryKey: String? = null

    /** A Room emission with a new completed distraction refreshes immediately, even before nine minutes. */
    suspend fun onSessionChanged(session: FocusSessionEntity?) = lock.withLock {
        refreshSettled(session)
    }

    private fun refreshSettled(session: FocusSessionEntity?) {
        if (session == null || session.backgroundWall != null || session.distractionCount <= 0 ||
            session.status !in listOf(FocusStatus.FOCUSING.code, FocusStatus.PAUSED.code)) return
        val previous = lastSettled
        val key = session.phoneStudyKey
        if (previous?.first == key && previous.second >= session.distractionCount) return
        val at = clock.snapshot()
        val reading = focusRateSample(session, at, elapsedAt(session, at), allowEarlySettled = true) ?: return
        lastSettled = key to session.distractionCount
        _sample.value = reading
    }

    suspend fun check(session: FocusSessionEntity?) {
        if (session == null) return
        lock.withLock {
            refreshSettled(session)
            if (session.status != FocusStatus.FOCUSING.code) return@withLock
            val at = clock.snapshot()
            val measured = focusRateSample(session, at, elapsedAt(session, at)) ?: return@withLock
            val previous = lastPeriodic
            if (previous?.sessionKey == measured.sessionKey && previous.interval >= measured.interval) return@withLock
            if (retryKey == measured.sessionKey && at.elapsed < retryAfter) return@withLock
            val result = try {
                // Room's observer may trail a completed lifecycle transaction. Confirm
                // the persisted anchor only at a due checkpoint, never on every tick.
                val fresh = latest(session)?.takeIf { it.phoneStudyKey == measured.sessionKey } ?: return@withLock
                val currentAt = clock.snapshot()
                val confirmed = focusRateSample(fresh, currentAt, elapsedAt(fresh, currentAt)) ?: return@withLock
                if (previous?.sessionKey == confirmed.sessionKey && previous.interval >= confirmed.interval) return@withLock
                claim(confirmed)
            } catch (_: IOException) {
                retryKey = measured.sessionKey
                retryAfter = at.elapsed + 5_000
                return@withLock
            }
            retryKey = null
            lastPeriodic = result.sample
            // On restart a previously claimed checkpoint may be older than the
            // settled-distraction reading we just displayed. Do not roll back the UI.
            if (result.newlyClaimed || _sample.value?.sessionKey != result.sample.sessionKey)
                _sample.value = result.sample
            if (result.shouldRemind) remind(result)
        }
    }
}
