package com.focustrace.statistics

import com.focustrace.data.local.entity.FocusSessionEntity
import java.io.OutputStream
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Frozen dialog data only; no database access and no saved-state bulk payload. */
internal data class CsvFocusRecord(val session: FocusSessionEntity, val title: String, val countedSeconds: Long)

internal data class FocusCsvExport(val range: StatisticsRange, val period: StatisticsPeriod,
    val rows: List<CsvFocusRecord>) {
    val filename: String
        get() = "FocusTrace-专注记录-${period.label}-${range.start}_${range.endExclusive.minusDays(1)}.csv"

    fun write(output: OutputStream) {
        require(rows.isNotEmpty() && rows.all { it.countedSeconds > 0 && it.session.endTime != null }) { "暂无可导出的有效专注记录" }
        val writer = output.bufferedWriter(Charsets.UTF_8)
        val formatter = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss.SSS xxx", Locale.ROOT).withZone(range.zone)
        fun time(millis: Long) = formatter.format(Instant.ofEpochMilli(millis))
        writer.write("\uFEFF")
        writer.write(listOf("开始时间", "结束时间", "待办", "本期有效专注秒数", "整轮有效专注秒数",
            "完整分心次数", "完整分心秒数", "计时模式", "记录来源", "备注").joinToString(",", transform = ::quoteCsv))
        writer.write("\r\n")
        for ((session, title, countedSeconds) in rows) {
            val mode = when {
                session.source == "MANUAL" -> "手动补录"
                session.type == 0 -> "番茄钟"
                session.type == 1 -> "正向计时"
                else -> "其他"
            }
            val source = if (session.source == "MANUAL") "手动添加" else "计时记录"
            writer.write(listOf(quoteCsv(time(session.startTime)), quoteCsv(time(requireNotNull(session.endTime))),
                quoteCsv(safeSpreadsheetText(title)),
                countedSeconds.toString(),
                session.focusSeconds.toString(), session.distractionCount.toString(), session.distractionSeconds.toString(),
                quoteCsv(mode), quoteCsv(source), quoteCsv(safeSpreadsheetText(session.note.orEmpty()))).joinToString(","))
            writer.write("\r\n")
        }
        writer.flush()
    }
}

/** Preserve the exact dialog's scope and ascending order, including clipped portions under five minutes. */
internal fun focusCsvExport(summary: StatisticsSummary, period: StatisticsPeriod, scope: StatisticsRecordScope): FocusCsvExport? {
    val records = summary.recordsIn(scope)
    val frozen = records.map { session ->
        val countedSeconds = session.focusSecondsBetween(summary.range.startMillis, summary.range.endMillis)
        require(session.endTime != null && countedSeconds > 0) { "统计记录不完整" }
        CsvFocusRecord(session, summary.displayRecordTitle(session), countedSeconds)
    }
    require(scope != StatisticsRecordScope.All || frozen.sumOf { it.countedSeconds } == summary.totals.focusSeconds) {
        "专注记录与本期统计时长不一致"
    }
    if (frozen.isEmpty()) return null
    return FocusCsvExport(summary.range, period, frozen)
}

internal fun StatisticsSummary.displayRecordTitle(session: FocusSessionEntity): String =
    recordTitles[session.id] ?: session.taskTitleSnapshot
        ?: if (session.taskId == null && session.taskGroupId == null) "自由专注" else "原待办不可用"

private fun quoteCsv(value: String): String = "\"" + value.replace("\"", "\"\"") + "\""

/** Quoting alone is insufficient for spreadsheets that interpret cells as formulas. */
private fun safeSpreadsheetText(value: String): String {
    val first = value.firstOrNull()
    val effective = value.firstOrNull { !it.isWhitespace() && !it.isISOControl() && it != '\uFEFF' && it != '\u200B' }
    return if (first == '\t' || first == '\r' || first == '\n' ||
        effective != null && effective in "=+-@＝＋－＠") "'$value" else value
}
