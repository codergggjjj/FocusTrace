package com.focustrace

import com.focustrace.data.local.entity.FocusSessionEntity
import com.focustrace.data.local.entity.StatisticsRecord
import com.focustrace.statistics.*
import org.junit.Assert.*
import kotlinx.coroutines.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.ZoneId

class FocusCsvExportTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val day = LocalDate.of(2026, 1, 5)
    private val range = statisticsRange(day, StatisticsPeriod.DAY, zone)

    private fun row(id: Long, hour: Int, minute: Int, seconds: Long, title: String? = "Web",
        source: String = "TIMER", note: String? = null): StatisticsRecord {
        val start = day.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()
        val session = FocusSessionEntity(id = id, taskId = if (title == null) null else id,
            taskGroupId = if (title == null) null else "task-${title.lowercase()}",
            taskTitleSnapshot = title?.lowercase(), type = 1, source = source, startTime = start,
            endTime = start + seconds * 1000, plannedSeconds = 0, focusSeconds = seconds,
            distractionCount = 2, distractionSeconds = 19, status = 4, note = note)
        return StatisticsRecord(session, emptyList(), title)
    }

    private fun FocusCsvExport.bytes() = ByteArrayOutputStream().also { write(it) }.toByteArray()
    private fun FocusCsvExport.body() = bytes().toString(Charsets.UTF_8).removePrefix("\uFEFF")

    @Test fun utf8BomCrLfScopeOrderAndCountedSecondsExactlyMatchDialog() {
        val overnight = row(3, 23, 58, 600)
        val long = row(1, 8, 0, 2400, source = "MANUAL")
        val free = row(2, 10, 0, 900, title = null)
        val tooShort = row(4, 7, 0, 300)
        val summary = summarizeStatistics(listOf(overnight, free, tooShort, long), range)
        val all = requireNotNull(focusCsvExport(summary, StatisticsPeriod.DAY, StatisticsRecordScope.All))
        assertEquals("FocusTrace-专注记录-日-2026-01-05_2026-01-05.csv", all.filename)
        assertArrayEquals(byteArrayOf(0xef.toByte(), 0xbb.toByte(), 0xbf.toByte()), all.bytes().take(3).toByteArray())
        assertEquals(listOf(1L, 2L, 3L), all.rows.map { it.session.id })
        assertEquals("自由专注", all.rows[1].title)
        assertTrue(runCatching {
            focusCsvExport(summary.copy(totals = summary.totals.copy(focusSeconds = 0)),
                StatisticsPeriod.DAY, StatisticsRecordScope.All)
        }.isFailure)
        assertTrue(runCatching {
            focusCsvExport(summary.copy(sessions = summary.sessions.map { it.copy(endTime = null) }),
                StatisticsPeriod.DAY, StatisticsRecordScope.All)
        }.isFailure)
        val allBody = all.body()
        assertTrue(allBody.startsWith("\"开始时间\",\"结束时间\",\"待办\",\"本期有效专注秒数\""))
        assertTrue(allBody.endsWith("\r\n"))
        assertFalse(allBody.replace("\r\n", "").contains('\n'))
        assertTrue(allBody.contains("\"2026-01-05 23:58:00.000 +08:00\",\"2026-01-06 00:08:00.000 +08:00\",\"Web\",120,600,2,19,"))
        assertTrue(allBody.contains(",\"手动补录\",\"手动添加\","))
        assertEquals(summary.totals.focusSeconds,
            allBody.trimEnd().split("\r\n").drop(1).sumOf { it.split(',')[3].toLong() })

        val task = StatisticsRecordScope.Task("web", "Web")
        val filtered = requireNotNull(focusCsvExport(summary, StatisticsPeriod.DAY, task))
        assertEquals(summary.recordsIn(task).map { it.id }, filtered.rows.map { it.session.id })
        assertEquals(2520L, filtered.body().trimEnd().split("\r\n").drop(1).sumOf { it.split(',')[3].toLong() })
        val longOnly = requireNotNull(focusCsvExport(summary, StatisticsPeriod.DAY, StatisticsRecordScope.LongSessions))
        assertEquals(listOf(1L), longOnly.rows.map { it.session.id })
        assertEquals(2400L, longOnly.body().trimEnd().split("\r\n").drop(1).sumOf { it.split(',')[3].toLong() })
        assertNull(focusCsvExport(summary, StatisticsPeriod.DAY, StatisticsRecordScope.Task("missing", "missing")))
    }

    @Test fun quotesMultilineTextAndNeutralizesSpreadsheetFormulas() {
        val title = " \uFEFF=HYPERLINK(\"x\",\"y\")"
        val note = "line, one\r\n\"line two\""
        val rows = listOf(row(1, 8, 0, 600, title, note = note),
            row(2, 9, 0, 600, "+1", note = "\ttext"),
            row(3, 10, 0, 600, "－1", note = " \u200B＠sum"),
            row(4, 11, 0, 600, "@sum", note = "\ntext"),
            row(5, 12, 0, 600, "ordinary", note = "\rtext"))
        val output = requireNotNull(focusCsvExport(summarizeStatistics(rows, range), StatisticsPeriod.DAY, StatisticsRecordScope.All)).body()
        assertTrue(output.contains("\"' \uFEFF=HYPERLINK(\"\"x\"\",\"\"y\"\")\""))
        assertTrue(output.contains("\"line, one\r\n\"\"line two\"\"\""))
        assertTrue(output.contains("\"'+1\""))
        assertTrue(output.contains("\"'\ttext\""))
        assertTrue(output.contains("\"'－1\""))
        assertTrue(output.contains("\"' \u200B＠sum\""))
        assertTrue(output.contains("\"'@sum\""))
        assertTrue(output.contains("\"'\ntext\""))
        assertTrue(output.contains("\"'\rtext\""))
    }

    @Test fun emptyDataDoesNotProduceAFileAndDstOffsetDistinguishesRepeatedHour() {
        assertNull(focusCsvExport(summarizeStatistics(emptyList(), range), StatisticsPeriod.DAY, StatisticsRecordScope.All))
        val empty = FocusCsvExport(range, StatisticsPeriod.DAY, emptyList())
        val output = ByteArrayOutputStream()
        assertTrue(runCatching { empty.write(output) }.isFailure)
        assertEquals(0, output.size())

        val ny = ZoneId.of("America/New_York")
        val date = LocalDate.of(2024, 11, 3)
        val start = date.atTime(1, 15).atZone(ny).withEarlierOffsetAtOverlap().toInstant().toEpochMilli()
        val session = FocusSessionEntity(id = 1, type = 1, startTime = start,
            endTime = start + 3600_000L, plannedSeconds = 0, focusSeconds = 3600, status = 4)
        val summary = summarizeStatistics(listOf(StatisticsRecord(session, emptyList())),
            statisticsRange(date, StatisticsPeriod.DAY, ny))
        val dst = requireNotNull(focusCsvExport(summary, StatisticsPeriod.DAY, StatisticsRecordScope.All)).body()
        assertTrue(dst.contains("\"2024-11-03 01:15:00.000 -04:00\",\"2024-11-03 01:15:00.000 -05:00\""))
    }

    @Test fun backgroundPreparationKeepsCapturedSelectionInsteadOfLaterSummary() = runBlocking {
        val original = summarizeStatistics(listOf(row(1, 8, 0, 2400, "旧名称"),
            row(2, 9, 0, 600, "其他")), range)
        val scope = StatisticsRecordScope.Task("旧名称", "旧名称")
        val captured = original
        val gate = CompletableDeferred<Unit>()
        val preparation = async(Dispatchers.Default) {
            gate.await()
            focusCsvExport(captured, StatisticsPeriod.DAY, scope)
        }
        val latest = summarizeStatistics(listOf(row(1, 8, 0, 3000, "新名称")), range)
        gate.complete(Unit)
        val prepared = requireNotNull(preparation.await())
        assertEquals(listOf(1L), prepared.rows.map { it.session.id })
        assertEquals(2400L, prepared.rows.single().countedSeconds)
        assertEquals("旧名称", prepared.rows.single().title)
        assertTrue(prepared.body().contains("\"旧名称\""))
        assertFalse(prepared.body().contains("\"新名称\""))
        assertEquals(3000L, latest.totals.focusSeconds)
    }
}
