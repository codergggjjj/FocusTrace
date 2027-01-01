package com.focustrace.lifecycle

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process
import com.focustrace.focus.TimerInstant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Suppress("DEPRECATION")
internal fun hasStudyAppAccess(context: Context): Boolean = try {
    context.getSystemService(AppOpsManager::class.java).checkOpNoThrow(
        AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName
    ) == AppOpsManager.MODE_ALLOWED
} catch (_: RuntimeException) { false }

internal data class AppSwitch(val time: Long, val name: String)

/** Only the ordered lifecycle queue reads and advances the cursor. No package history is saved. */
internal class StudyAppTracker(
    private val ownPackage: String,
    private val read: suspend (Long, Long) -> List<AppSwitch>?
) {
    @Suppress("DEPRECATION")
    constructor(context: Context) : this(context.packageName, { from, until ->
        withContext(Dispatchers.IO) {
            if (!hasStudyAppAccess(context)) return@withContext null
            try {
                val events = context.getSystemService(UsageStatsManager::class.java)
                    .queryEvents(from, until) ?: return@withContext null
                val event = UsageEvents.Event()
                buildList {
                    while (events.hasNextEvent()) {
                        events.getNextEvent(event)
                        // MOVE_TO_FOREGROUND is ACTIVITY_RESUMED on API 29+.
                        if (event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) {
                            add(AppSwitch(event.timeStamp, event.packageName))
                        }
                    }
                }
            } catch (_: RuntimeException) { null }
        }
    })

    private var names = emptySet<String>()
    private var cursor: TimerInstant? = null
    private var exempt = false
    private var lastSwitch: AppSwitch? = null
    val active get() = cursor != null

    fun reset() {
        cursor = null
        lastSwitch = null
        names = emptySet()
        exempt = false
    }

    suspend fun start(at: TimerInstant, allowed: Set<String>): Boolean {
        reset()
        if (allowed.isEmpty()) return false
        names = allowed
        // ProcessLifecycleOwner reports leaving after the destination has usually resumed.
        val recent = read(at.wall - 60_000, at.wall + 1)
        lastSwitch = recent?.lastOrNull()
        exempt = lastSwitch?.name in names
        cursor = at
        return exempt
    }

    suspend fun advance(at: TimerInstant, apply: suspend (Boolean, TimerInstant) -> Unit) {
        val previous = cursor ?: return
        val gap = at.elapsed - previous.elapsed
        val clockChanged = at.boot != previous.boot || gap < 0 ||
            kotlin.math.abs(at.wall - previous.wall - gap) > 1000
        // Include a short overlap for delayed system events, without replaying old switches.
        val events = read(if (clockChanged) at.wall - 2000 else previous.wall - 2000, at.wall + 1)
        if (clockChanged || events == null) {
            val latest = events?.lastOrNull()
            val allowed = latest?.name in names
            if (allowed != exempt) apply(allowed, at)
            exempt = allowed
            lastSwitch = latest
        } else {
            for (event in events.associateBy { it.time }.values) {
                if (event.time <= (lastSwitch?.time ?: Long.MIN_VALUE)) continue
                val allowed = event.name in names || event.name == ownPackage
                if (allowed != exempt) {
                    val offset = (at.wall - event.time).coerceIn(0, gap)
                    apply(allowed, TimerInstant(at.wall - offset, at.elapsed - offset, at.boot))
                    exempt = allowed
                }
                lastSwitch = event
            }
        }
        cursor = at
    }
}
