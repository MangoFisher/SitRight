package com.sitright.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sitright.app.data.RecordRow
import com.sitright.app.data.RecordsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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

    ScreenScaffold(title = "提醒记录", onBack = onBack) {
        if (rows.isEmpty()) {
            Text(
                "暂无记录。提醒、强制休息、时长锁与家长加时 / 解锁都会记在这里（仅文本，不含图像）。",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 14.sp,
                modifier = Modifier.padding(top = 16.dp),
            )
        } else {
            val dateFmt = remember { SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()) }
            val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
            LazyColumn(modifier = Modifier.weight(1f)) {
                val grouped = rows.groupBy { dateFmt.format(Date(it.timestampWall)) }
                grouped.forEach { (date, list) ->
                    item(key = "header-$date") {
                        Text(
                            date,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp,
                            modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                        )
                    }
                    items(list, key = { it.id }) { row ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Text(
                                timeFmt.format(Date(row.timestampWall)),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(end = 12.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(describe(row), color = MaterialTheme.colorScheme.onBackground, fontSize = 15.sp)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { showClearDialog = true }, modifier = Modifier.fillMaxWidth()) {
                Text("清空全部记录")
            }
            Spacer(Modifier.height(8.dp))
        }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("清空记录") },
            text = { Text("确定要清空全部提醒记录吗？此操作不可恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    repo.clearAll()
                    showClearDialog = false
                    refresh++
                }) { Text("清空") }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) { Text("取消") }
            },
        )
    }
}

private fun describe(row: RecordRow): String {
    val extra = row.violation?.let { " · ${it.label}" } ?: ""
    return when (row.note) {
        "5" -> "到期前提醒：还剩 5 分钟"
        "1" -> "到期前提醒：还剩 1 分钟"
        else -> {
            val m = Regex("^\\+(\\d+)min$").matchEntire(row.note ?: "")
            if (m != null) {
                "家长加时 ${m.groupValues[1]} 分钟"
            } else {
                val detail = row.note?.takeIf { it.isNotBlank() }
                "${row.type.label}$extra" + if (detail != null) "（$detail）" else ""
            }
        }
    }
}