package com.sitright.app

import com.sitright.app.data.RecordRow
import com.sitright.app.model.RecordType
import com.sitright.app.model.ViolationType
import com.sitright.app.ui.LogEntry
import com.sitright.app.ui.buildLogEntries
import com.sitright.app.ui.formatRecordDuration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.util.Locale

class RecordsLogEntryTest {

    private lateinit var previousLocale: Locale

    @Before
    fun useChineseLocale() {
        previousLocale = Locale.getDefault()
        Locale.setDefault(Locale.SIMPLIFIED_CHINESE)
    }

    @After
    fun restoreLocale() {
        Locale.setDefault(previousLocale)
    }


    private fun row(
        id: Long,
        ts: Long,
        type: RecordType,
        violation: ViolationType? = null,
        note: String? = null,
    ) = RecordRow(id, ts, type, violation, note)

    @Test
    fun `forced rest start and end are paired into one entry`() {
        val rows = listOf(
            row(2, 2_000L, RecordType.FORCED_REST_END),
            row(1, 1_000L, RecordType.FORCED_REST_START, ViolationType.TOO_CLOSE, "距离≈30cm"),
        )
        val entries = buildLogEntries(rows)
        assertEquals(1, entries.size)
        val rest = entries.single() as LogEntry.ForcedRest
        assertEquals(1L, rest.start?.id)
        assertEquals(2L, rest.end?.id)
        assertEquals(1_000L, rest.timestampWall)
    }

    @Test
    fun `events between start and end keep chronological pairing order`() {
        val rows = listOf(
            row(1, 1_000L, RecordType.FORCED_REST_START),
            row(2, 2_000L, RecordType.REMINDER, ViolationType.BAD_POSTURE, "俯仰+22.0°"),
            row(3, 3_000L, RecordType.FORCED_REST_END),
        )
        val entries = buildLogEntries(rows)
        // 最新在前：成对的强制休息以开始时间 1_000 排序，仍排在 2_000 的提醒之后
        assertEquals(2, entries.size)
        assertTrue(entries[0] is LogEntry.Single)
        assertTrue(entries[1] is LogEntry.ForcedRest)
    }

    @Test
    fun `unpaired start and end are preserved as separate entries`() {
        val startOnly = buildLogEntries(listOf(row(1, 1_000L, RecordType.FORCED_REST_START)))
        assertEquals(1, startOnly.size)
        val startEntry = startOnly.single() as LogEntry.ForcedRest
        assertEquals(1L, startEntry.start?.id)
        assertEquals(null, startEntry.end)

        val endOnly = buildLogEntries(listOf(row(2, 5_000L, RecordType.FORCED_REST_END)))
        assertEquals(1, endOnly.size)
        val endEntry = endOnly.single() as LogEntry.ForcedRest
        assertEquals(null, endEntry.start)
        assertEquals(2L, endEntry.end?.id)
    }

    @Test
    fun `duration formatting covers seconds minutes and hours`() {
        assertEquals("45 秒", formatRecordDuration(45_000L))
        assertEquals("1 分钟", formatRecordDuration(60_000L))
        assertEquals("1 分钟 30 秒", formatRecordDuration(90_000L))
        assertEquals("1 小时 5 分钟", formatRecordDuration(3_900_000L))
        assertEquals("0 秒", formatRecordDuration(-1_000L))
    }
}