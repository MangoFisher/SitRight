package com.sitright.app.ui

import com.sitright.app.tr

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sitright.app.data.RecordRow
import com.sitright.app.data.RecordsRepository
import com.sitright.app.model.RecordType
import com.sitright.app.model.ViolationType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val RecordReminderColor = Color(0xFFF87171)
private val RecordRestColor = Color(0xFFA78BFA)
private val RecordTimeColor = Color(0xFFFBBF24)
private val RecordParentColor = Color(0xFF4ADE80)
private val RecordNeutralColor = Color(0xFF9AA8BA)

/** 记录页展示用条目：普通事件一行；强制休息把开始 / 结束合并为一个成对条目。 */
internal sealed interface LogEntry {
    val key: String
    val timestampWall: Long

    data class Single(val row: RecordRow) : LogEntry {
        override val key: String = "row-${row.id}"
        override val timestampWall: Long = row.timestampWall
    }

    data class ForcedRest(val start: RecordRow?, val end: RecordRow?) : LogEntry {
        override val key: String = "rest-${start?.id ?: 0}-${end?.id ?: 0}"
        override val timestampWall: Long = start?.timestampWall ?: end!!.timestampWall
    }
}

/**
 * 按时间正序配对强制休息的开始 / 结束记录，再按时间倒序返回展示条目。
 * 缺少配对的开始 / 结束会单独保留，避免记录丢失。
 */
internal fun buildLogEntries(rows: List<RecordRow>): List<LogEntry> {
    val chronological = rows.sortedBy { it.timestampWall }
    val entries = ArrayList<LogEntry>(chronological.size)
    var pendingStart: RecordRow? = null
    for (row in chronological) {
        when (row.type) {
            RecordType.FORCED_REST_START -> {
                pendingStart?.let { entries += LogEntry.ForcedRest(it, null) }
                pendingStart = row
            }
            RecordType.FORCED_REST_END -> {
                entries += LogEntry.ForcedRest(pendingStart, row)
                pendingStart = null
            }
            else -> entries += LogEntry.Single(row)
        }
    }
    pendingStart?.let { entries += LogEntry.ForcedRest(it, null) }
    return entries.sortedByDescending { it.timestampWall }
}

internal fun formatRecordDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    val parts = buildList {
        if (h > 0) add(tr("%d 小时", "%d h", h))
        if (m > 0) add(tr("%d 分钟", "%d min", m))
        if (s > 0 || isEmpty()) add(tr("%d 秒", "%d s", s))
    }
    return parts.joinToString(" ")
}

@Composable
fun RecordsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val repo = remember { RecordsRepository.get(ctx) }
    var rows by remember { mutableStateOf<List<RecordRow>>(emptyList()) }
    var refresh by remember { mutableIntStateOf(0) }
    var showClearDialog by remember { mutableStateOf(false) }

    LaunchedEffect(refresh) {
        rows = withContext(Dispatchers.IO) { repo.queryRecent(500) }
    }

    ScreenScaffold(title = tr("提醒记录", "Reminder history"), onBack = onBack) {
        if (rows.isEmpty()) {
            Text(
                tr("暂无记录。提醒、强制休息、时长锁与家长加时 / 解锁都会记在这里（仅文本，不含图像）。", "No records yet. Reminders, forced rest, time limits, and parent actions are logged here (text only, no images)."),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 14.sp,
                modifier = Modifier.padding(top = 16.dp),
            )
        } else {
            val dateFmt = remember { SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()) }
            val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
            val shortDateTimeFmt = remember { SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault()) }
            val entries = remember(rows) { buildLogEntries(rows) }
            val grouped = remember(entries) {
                entries.groupBy { dateFmt.format(Date(it.timestampWall)) }
            }
            LazyColumn(modifier = Modifier.weight(1f)) {
                grouped.forEach { (date, list) ->
                    item(key = "header-$date") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 6.dp),
                        ) {
                            Text(
                                date,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 14.sp,
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                tr("%d 条", "%d items", list.size),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 12.sp,
                            )
                            Spacer(Modifier.width(10.dp))
                            HorizontalDivider(
                                modifier = Modifier.weight(1f),
                                color = MaterialTheme.colorScheme.outlineVariant,
                            )
                        }
                    }
                    items(list, key = { it.key }) { entry ->
                        RecordEntryRow(
                            entry = entry,
                            timeFmt = timeFmt,
                            shortDateTimeFmt = shortDateTimeFmt,
                            dateFmt = dateFmt,
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { showClearDialog = true }, modifier = Modifier.fillMaxWidth()) {
                Text(tr("清空全部记录", "Clear all records"))
            }
            Spacer(Modifier.height(8.dp))
        }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text(tr("清空记录", "Clear records")) },
            text = { Text(tr("确定要清空全部提醒记录吗？此操作不可恢复。", "Clear all reminder records? This cannot be undone.")) },
            confirmButton = {
                TextButton(onClick = {
                    repo.clearAll()
                    showClearDialog = false
                    refresh++
                }) { Text(tr("清空", "Clear")) }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) { Text(tr("取消", "Cancel")) }
            },
        )
    }
}

private data class EntryInfo(
    val title: String,
    val lines: List<String>,
    val color: Color,
    val badge: String? = null,
)

@Composable
private fun RecordEntryRow(
    entry: LogEntry,
    timeFmt: SimpleDateFormat,
    shortDateTimeFmt: SimpleDateFormat,
    dateFmt: SimpleDateFormat,
) {
    val info = remember(entry) { describeEntry(entry, timeFmt, shortDateTimeFmt, dateFmt) }
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            timeFmt.format(Date(entry.timestampWall)),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.width(66.dp).padding(top = 11.dp),
        )
        Box(
            modifier = Modifier
                .padding(top = 15.dp)
                .size(8.dp)
                .clip(CircleShape)
                .background(info.color),
        )
        Spacer(Modifier.width(10.dp))
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)),
            modifier = Modifier.weight(1f),
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        info.title,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (info.badge != null) {
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = info.color.copy(alpha = 0.16f),
                        ) {
                            Text(
                                info.badge,
                                color = info.color,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                info.lines.forEach { line ->
                    Text(
                        line,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
            }
        }
    }
}

private fun describeEntry(
    entry: LogEntry,
    timeFmt: SimpleDateFormat,
    shortDateTimeFmt: SimpleDateFormat,
    dateFmt: SimpleDateFormat,
): EntryInfo = when (entry) {
    is LogEntry.ForcedRest -> describeForcedRest(entry, timeFmt, shortDateTimeFmt, dateFmt)
    is LogEntry.Single -> describeSingle(entry.row, timeFmt)
}

private fun describeSingle(row: RecordRow, timeFmt: SimpleDateFormat): EntryInfo {
    val note = row.note?.takeIf { it.isNotBlank() }
    return when (row.type) {
        RecordType.REMINDER -> {
            val (title, category) = when (row.violation) {
                ViolationType.TOO_CLOSE -> tr("视距提醒", "Distance reminder") to tr("视距过近", "Too close")
                ViolationType.BAD_POSTURE -> tr("坐姿提醒", "Posture reminder") to tr("坐姿不端正", "Bad posture")
                null -> tr("提醒", "Reminder") to null
            }
            val detail = listOfNotNull(category, note).joinToString(" · ")
            EntryInfo(
                title = title,
                lines = listOfNotNull(detail.takeIf { it.isNotEmpty() }),
                color = RecordReminderColor,
            )
        }
        RecordType.FORCED_REST_START -> EntryInfo(
            title = tr("强制休息", "Forced rest"),
            lines = listOfNotNull(
                tr("开始 %s", "Start %s", timeFmt.format(Date(row.timestampWall))),
                note?.let { tr("触发：%s", "Trigger: %s", it) },
            ),
            color = RecordRestColor,
            badge = tr("未结束", "Unfinished"),
        )
        RecordType.FORCED_REST_END -> EntryInfo(
            title = tr("强制休息", "Forced rest"),
            lines = listOf(tr("结束 %s", "End %s", timeFmt.format(Date(row.timestampWall)))),
            color = RecordRestColor,
            badge = tr("缺少开始", "No start"),
        )
        RecordType.TIME_LOCKED -> EntryInfo(
            title = tr("时长用尽锁定", "Time limit locked"),
            lines = listOf(tr("今日观看时长达到上限", "Today's watch time limit reached")),
            color = RecordTimeColor,
        )
        RecordType.EXPIRY_WARNING -> EntryInfo(
            title = tr("到期前提醒", "Expiry warning"),
            lines = listOf(tr("距离时长锁还剩 %s 分钟", "%s min until the time limit", note ?: "1")),
            color = RecordTimeColor,
        )
        RecordType.ADD_TIME -> {
            val m = Regex("^\\+(\\d+)min$").matchEntire(note ?: "")
            EntryInfo(
                title = tr("家长加时", "Extra time added"),
                lines = listOfNotNull(m?.let { tr("加时 %s 分钟", "%s min added", it.groupValues[1]) } ?: note),
                color = RecordParentColor,
            )
        }
        RecordType.UNLOCK_TODAY -> EntryInfo(
            title = tr("家长解除今日限制", "Parent unlocked today's limit"),
            lines = emptyList(),
            color = RecordParentColor,
        )
        RecordType.RESET_COUNT -> EntryInfo(
            title = tr("家长重置提醒次数", "Parent reset reminder count"),
            lines = emptyList(),
            color = RecordParentColor,
        )
        RecordType.RESET_USED_TIME -> EntryInfo(
            title = tr("家长重置今日时长", "Parent reset today's watch time"),
            lines = emptyList(),
            color = RecordParentColor,
        )
        RecordType.NO_FACE -> EntryInfo(
            title = tr("离开画面", "Left frame"),
            lines = listOf(tr("连续 30 秒未检测到人脸", "No face detected for 30 seconds")),
            color = RecordNeutralColor,
        )
    }
}

private fun describeForcedRest(
    entry: LogEntry.ForcedRest,
    timeFmt: SimpleDateFormat,
    shortDateTimeFmt: SimpleDateFormat,
    dateFmt: SimpleDateFormat,
): EntryInfo {
    val start = entry.start
    val end = entry.end
    val lines = mutableListOf<String>()
    val badge: String
    if (start != null && end != null) {
        val sameDay = dateFmt.format(Date(start.timestampWall)) == dateFmt.format(Date(end.timestampWall))
        val startText = timeFmt.format(Date(start.timestampWall))
        val endText = if (sameDay) timeFmt.format(Date(end.timestampWall)) else shortDateTimeFmt.format(Date(end.timestampWall))
        lines += tr("开始 %s · 结束 %s", "Start %s · End %s", startText, endText)
        val durationMs = end.timestampWall - start.timestampWall
        if (durationMs >= 0L) {
            lines += tr("持续 %s", "Duration %s", formatRecordDuration(durationMs))
            badge = tr("已完成", "Completed")
        } else {
            badge = tr("时间异常", "Time error")
        }
    } else if (start != null) {
        lines += tr("开始 %s", "Start %s", timeFmt.format(Date(start.timestampWall)))
        lines += tr("未记录到结束事件", "No end event recorded")
        badge = tr("未结束", "Unfinished")
    } else if (end != null) {
        lines += tr("结束 %s", "End %s", timeFmt.format(Date(end.timestampWall)))
        lines += tr("未找到对应的开始事件", "No matching start event")
        badge = tr("缺少开始", "No start")
    } else {
        badge = tr("未完成", "Incomplete")
    }
    val startRow = start
    if (startRow != null) {
        val category = when (startRow.violation) {
            ViolationType.TOO_CLOSE -> tr("视距过近", "Too close")
            ViolationType.BAD_POSTURE -> tr("坐姿不端正", "Bad posture")
            null -> null
        }
        val reason = listOfNotNull(category, startRow.note?.takeIf { it.isNotBlank() }).joinToString(" · ")
        if (reason.isNotEmpty()) lines += tr("触发：%s", "Trigger: %s", reason)
    }
    return EntryInfo(
        title = tr("强制休息", "Forced rest"),
        lines = lines,
        color = RecordRestColor,
        badge = badge,
    )
}