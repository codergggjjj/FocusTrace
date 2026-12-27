package com.focustrace.ui.statistics

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.*

internal data class StatisticsQueryFrame<K, V>(
    val requested: K,
    val displayed: K?,
    val value: V?,
    val loading: Boolean,
    val error: String? = null
) {
    fun isCurrent(request: K) = !loading && error == null && requested == request &&
        displayed == request && value != null
}

/** Keep the last successful frame while the newest query loads; Room updates continue normally. */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun <K : Any, V : Any> Flow<K>.switchStatistics(query: (K) -> Flow<V>): Flow<StatisticsQueryFrame<K, V>> =
    channelFlow<StatisticsQueryFrame<K, V>> {
        var displayed: K? = null
        var cached: V? = null
        this@switchStatistics.distinctUntilChanged().collectLatest { key ->
            send(StatisticsQueryFrame(key, displayed, cached, loading = true))
            flow { emitAll(query(key)) }.catch { error ->
                if (error is CancellationException) throw error
                send(StatisticsQueryFrame(key, displayed, cached, loading = false,
                    error = error.message ?: "读取统计失败"))
            }.collect { value ->
                currentCoroutineContext().ensureActive()
                displayed = key
                cached = value
                send(StatisticsQueryFrame(key, key, value, loading = false))
            }
        }
    }.buffer(0)
