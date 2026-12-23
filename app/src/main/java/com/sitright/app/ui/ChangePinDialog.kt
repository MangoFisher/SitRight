package com.sitright.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.sitright.app.data.PinManager
import com.sitright.app.pinKeyLabel
import com.sitright.app.tr

/** 修改家长密码：输入新密码两次，一致后保存。 */
@Composable
fun ChangePinDialog(
    pinManager: PinManager,
    onDone: () -> Unit,
    onDismiss: () -> Unit,
) {
    var first by remember { mutableStateOf<String?>(null) }
    var input by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var submitting by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Dialog(onDismissRequest = { if (!submitting) onDismiss() }) {
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface) {
            Column(
                modifier = Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    if (first == null) tr("修改家长密码", "Change parent PIN") else tr("再次输入确认", "Confirm new PIN"),
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 18.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    error ?: if (first == null) tr("请输入新的 6 位家长密码", "Enter a new 6-digit parent PIN") else tr("请再输入一次新密码", "Enter the new PIN again"),
                    color = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(top = 6.dp),
                )
                Text(
                    buildString {
                        for (i in 0 until 6) {
                            if (i > 0) append(' ')
                            append(if (i < input.length) '●' else '○')
                        }
                    },
                    fontSize = 26.sp,
                    modifier = Modifier.padding(vertical = 14.dp),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                val rows = listOf(
                    listOf("1", "2", "3"),
                    listOf("4", "5", "6"),
                    listOf("7", "8", "9"),
                    listOf("清空", "0", "删除"),
                )
                Column(modifier = Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (row in rows) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (key in row) {
                                Surface(
                                    onClick = {
                                        if (submitting) return@Surface
                                        error = null
                                        when (key) {
                                            "清空" -> input = ""
                                            "删除" -> if (input.isNotEmpty()) input = input.dropLast(1)
                                            else -> if (input.length < 6) input += key
                                        }
                                        if (input.length == 6) {
                                            val f = first
                                            if (f == null) {
                                                first = input
                                                input = ""
                                            } else if (f == input) {
                                                val newPin = input
                                                submitting = true
                                                scope.launch {
                                                    delay(260)
                                                    pinManager.setPin(newPin)
                                                    onDone()
                                                }
                                            } else {
                                                error = tr("两次输入不一致，请重新设置", "PINs do not match. Please try again")
                                                first = null
                                                input = ""
                                            }
                                        }
                                    },
                                    shape = MaterialTheme.shapes.medium,
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier.size(width = 72.dp, height = 46.dp),
                                ) {
                                    Text(
                                        pinKeyLabel(key),
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.padding(top = 10.dp),
                                        fontSize = if (key.length == 1) 20.sp else 14.sp,
                                        color = MaterialTheme.colorScheme.onBackground,
                                        fontWeight = if (key.length == 1) FontWeight.SemiBold else FontWeight.Normal,
                                    )
                                }
                            }
                        }
                    }
                }
                Text(
                    tr("取消", "Cancel"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .padding(top = 12.dp)
                        .clickable(onClick = onDismiss),
                )
            }
        }
    }
}