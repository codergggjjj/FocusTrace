package com.focustrace.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.util.Log
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import com.focustrace.MainActivity
import com.focustrace.R
import com.focustrace.statistics.StatisticsPeriod
import com.focustrace.statistics.StatisticsRange
import com.focustrace.statistics.statisticsRange
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.*

internal fun currentWidgetRange(): StatisticsRange {
    val zone = ZoneId.systemDefault()
    return statisticsRange(LocalDate.now(zone), StatisticsPeriod.DAY, zone)
}

/** A date/zone stream, not a periodic database query. Time changes interrupt the midnight wait. */
private fun widgetRanges(context: Context, pulse: Flow<Unit>): Flow<StatisticsRange> = callbackFlow {
    val wake = Channel<Unit>(Channel.CONFLATED)
    val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) { wake.trySend(Unit) }
    }
    val filter = IntentFilter().apply {
        addAction(Intent.ACTION_DATE_CHANGED)
        addAction(Intent.ACTION_TIME_CHANGED)
        addAction(Intent.ACTION_TIMEZONE_CHANGED)
    }
    val registered = runCatching {
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }.isSuccess
    val signal = launch { pulse.collect { wake.trySend(Unit) } }
    val clock = launch {
        while (isActive) {
            val range = currentWidgetRange()
            send(range)
            val wait = (range.endMillis - System.currentTimeMillis()).coerceAtLeast(1L)
            withTimeoutOrNull(wait) { wake.receive() }
        }
    }
    awaitClose {
        signal.cancel()
        clock.cancel()
        wake.close()
        if (registered) runCatching { context.unregisterReceiver(receiver) }
    }
}.distinctUntilChanged()

internal fun focusWidgetOpenIntent(context: Context): PendingIntent {
    val intent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
    }
    return PendingIntent.getActivity(context, 0x4654, intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
}

internal fun focusWidgetViews(context: Context, model: FocusWidgetModel?): RemoteViews =
    RemoteViews(context.packageName, R.layout.focus_widget).apply {
        val date = model?.dateLabel ?: "专迹 · 专注"
        setTextViewText(R.id.widget_date, date)
        setTextViewText(R.id.widget_duration, model?.duration ?: "—")
        setTextViewText(R.id.widget_goal, model?.goalLabel ?: "打开应用查看")
        setViewVisibility(R.id.widget_progress, if (model?.goalEnabled == true) View.VISIBLE else View.GONE)
        setProgressBar(R.id.widget_progress, 100, model?.goalPercent ?: 0, false)
        setTextViewText(R.id.widget_status, model?.statusLabel ?: "打开专迹")
        setContentDescription(R.id.widget_root,
            "$date，${model?.duration ?: "暂无数据"}，${model?.goalLabel ?: ""}，${model?.statusLabel ?: "打开专迹"}")
        setOnClickPendingIntent(R.id.widget_root, focusWidgetOpenIntent(context))
    }

/**
 * The Application keeps one observer only while launcher widgets are installed. Main dispatcher
 * serialization and a generation prevent a cancelled observer from publishing after removal.
 * The system update callback can wait on the same observer, bounded to the broadcast's budget.
 */
internal class FocusWidgetUpdater(
    private val context: Context,
    private val focusSeconds: (StatisticsRange) -> Flow<Long>,
    private val dailyGoals: Flow<Int>,
    private val timerStatus: Flow<Int?>
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val manager get() = AppWidgetManager.getInstance(context)
    private val provider = ComponentName(context, FocusWidgetProvider::class.java)
    private val pulse = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val installed = MutableStateFlow<List<Int>>(emptyList())
    private val latest = MutableStateFlow<FocusWidgetModel?>(null)
    private val finalFailure = MutableStateFlow(false)
    private var generation = 0L
    private var watcher: Job? = null

    fun reconcile(excluding: Set<Int> = emptySet()) {
        scope.launch { reconcileOnMain(excluding) }
    }

    fun disabled() {
        scope.launch { stopOnMain() } // The host explicitly reported the last widget was removed.
    }

    private fun stopOnMain() {
        installed.value = emptyList()
        generation++
        watcher?.cancel()
        watcher = null
        latest.value = null
        finalFailure.value = false
    }

    private fun reconcileOnMain(excluding: Set<Int> = emptySet()) {
        val ids = try { manager.getAppWidgetIds(provider).filterNot { it in excluding }.sorted() }
        catch (_: Exception) {
            // Deletion callbacks provide known removed IDs even if the host lookup fails.
            if (excluding.isNotEmpty()) {
                installed.value = installed.value.filterNot { it in excluding }
                if (installed.value.isEmpty()) stopOnMain()
            }
            Log.w("FocusTraceWidget", "Widget host unavailable")
            return
        }
        val changed = ids != installed.value
        installed.value = ids
        if (ids.isEmpty()) {
            stopOnMain()
            return
        }
        if (watcher?.isActive != true) {
            val token = ++generation
            latest.value = null
            finalFailure.value = false
            watcher = scope.launch {
                try {
                    focusWidgetModels(widgetRanges(context, pulse), focusSeconds, dailyGoals, timerStatus)
                        .retryWidgetReads { if (generation == token) latest.value = null }.collect { model ->
                            if (generation == token && installed.value.isNotEmpty()) {
                                if (model.range == currentWidgetRange()) {
                                    latest.value = model
                                    render(installed.value, model)
                                } else {
                                    latest.value = null
                                    pulse.tryEmit(Unit)
                                }
                            }
                        }
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) {
                    if (generation == token && installed.value.isNotEmpty()) {
                        latest.value = null
                        finalFailure.value = true
                        render(installed.value, null) // never pass an old day off as current
                    }
                    Log.w("FocusTraceWidget", "Widget data unavailable")
                }
            }
        } else if (changed) {
            render(ids, latest.value?.takeIf { it.range == currentWidgetRange() })
        }
    }

    fun update(requested: IntArray, finished: () -> Unit) {
        scope.launch {
            try {
                reconcileOnMain()
                pulse.tryEmit(Unit)
                val wanted = requested.toSet()
                withTimeoutOrNull(8000L) {
                    combine(installed, latest, finalFailure) { ids, model, failed ->
                        ids.none { it in wanted } || failed || model?.range == currentWidgetRange()
                    }.first { it }
                }
                val ids = installed.value.filter { it in wanted }
                // The wait's result may already have been superseded by a new date or Room update.
                if (ids.isNotEmpty()) render(ids, latest.value?.takeIf { it.range == currentWidgetRange() })
            } finally { finished() }
        }
    }

    private fun render(ids: List<Int>, model: FocusWidgetModel?) {
        if (ids.isEmpty()) return
        try {
            manager.updateAppWidget(ids.toIntArray(), focusWidgetViews(context, model))
        } catch (_: Exception) {
            Log.w("FocusTraceWidget", "Widget host update failed")
        }
    }
}
