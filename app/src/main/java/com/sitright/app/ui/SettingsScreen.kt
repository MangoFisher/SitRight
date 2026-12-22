package com.sitright.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sitright.app.data.PinManager
import com.sitright.app.data.SettingsRepository
import com.sitright.app.service.GuardService

@Composable
fun SettingsScreen(repo: SettingsRepository, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val config by repo.config.collectAsStateWithLifecycle()
    val running by GuardService.running.collectAsStateWithLifecycle()
    var resetHint by remember { mutableStateOf<String?>(null) }
    val pinManager = remember { PinManager.get(ctx) }
    val usedMs by repo.usedMsToday.collectAsStateWithLifecycle()
    val dailyUnlocked by repo.dailyUnlocked.collectAsStateWithLifecycle()
    var showResetUsedDialog by remember { mutableStateOf(false) }
    var resetUsedHint by remember { mutableStateOf<String?>(null) }
    var showChangePin by remember { mutableStateOf(false) }
    var pinHint by remember { mutableStateOf<String?>(null) }

    fun update(transform: (com.sitright.app.model.GuardConfig) -> com.sitright.app.model.GuardConfig) {
        repo.updateConfig(transform)
    }

    ScreenScaffold(title = "检测与提醒设置", onBack = onBack) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionCard(title = "每日观看时长") {
                StepperRow(
                    label = "每日上限",
                    valueText = formatMinutes(config.dailyLimitMs),
                    onMinus = { update { it.copy(dailyLimitMs = dailyLimitMinus(it.dailyLimitMs)) } },
                    onPlus = { update { it.copy(dailyLimitMs = dailyLimitPlus(it.dailyLimitMs)) } },
                    minusEnabled = config.dailyLimitEnabled && config.dailyLimitMs > MIN_DAILY_LIMIT_MS,
                    plusEnabled = config.dailyLimitEnabled && config.dailyLimitMs < MAX_DAILY_LIMIT_MS,
                )
                if (dailyUnlocked) {
                    Text(
                        "今日时长限制已解除（今天不再触发时长锁，明天 00:00 自动恢复）。点下方「重置今日已观看时长」可立即恢复限额。",
                        color = Color(0xFFFBBF24),
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                Spacer(Modifier.height(6.dp))
                OrangeOutlinedButton(
                    text = "重置今日已观看时长",
                    onClick = { showResetUsedDialog = true },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "今日已观看 ${usedMs / 60_000} 分钟。仅清零时长额度，不影响提醒次数与记录。",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp,
                )
                resetUsedHint?.let {
                    Text(it, color = androidx.compose.ui.graphics.Color(0xFF4ADE80), fontSize = 12.sp)
                }
            }

            SectionCard(title = "提醒规则") {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("语音提醒", color = MaterialTheme.colorScheme.onSurface, fontSize = 16.sp)
                        Text(
                            "违规、强制休息、时长锁与到期提示时语音播报",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp,
                        )
                    }
                    Switch(
                        checked = config.voiceEnabled,
                        onCheckedChange = { checked -> update { it.copy(voiceEnabled = checked) } },
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("到期前提示", color = MaterialTheme.colorScheme.onSurface, fontSize = 16.sp)
                        Text(
                            "剩余 1 分钟时顶部轻提示并语音提醒",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp,
                        )
                    }
                    Switch(
                        checked = config.expiryWarningEnabled,
                        onCheckedChange = { checked -> update { it.copy(expiryWarningEnabled = checked) } },
                    )
                }
                StepperRow(
                    label = "连续确认时长",
                    hint = "违规姿势需持续这么久才计一次",
                    valueText = "${config.confirmMs / 1000} s",
                    onMinus = { update { it.copy(confirmMs = (it.confirmMs - 1000).coerceAtLeast(3000)) } },
                    onPlus = { update { it.copy(confirmMs = (it.confirmMs + 1000).coerceAtMost(10000)) } },
                    minusEnabled = config.confirmMs > 3000,
                    plusEnabled = config.confirmMs < 10000,
                )
                StepperRow(
                    label = "提醒冷却时间",
                    hint = "一次提醒后多久内不重复计数",
                    valueText = "${config.cooldownMs / 1000} s",
                    onMinus = { update { it.copy(cooldownMs = (it.cooldownMs - 10_000).coerceAtLeast(10_000)) } },
                    onPlus = { update { it.copy(cooldownMs = (it.cooldownMs + 10_000).coerceAtMost(120_000)) } },
                    minusEnabled = config.cooldownMs > 10_000,
                    plusEnabled = config.cooldownMs < 120_000,
                )
                StepperRow(
                    label = "恢复判定时长",
                    hint = "姿势恢复正确这么久后遮罩自动消失",
                    valueText = "${config.recoverMs / 1000} s",
                    onMinus = { update { it.copy(recoverMs = (it.recoverMs - 1000).coerceAtLeast(2000)) } },
                    onPlus = { update { it.copy(recoverMs = (it.recoverMs + 1000).coerceAtMost(5000)) } },
                    minusEnabled = config.recoverMs > 2000,
                    plusEnabled = config.recoverMs < 5000,
                )
                StepperRow(
                    label = "提醒次数上限",
                    hint = "达到后进入强制休息",
                    valueText = "${config.reminderLimit} 次",
                    onMinus = { update { it.copy(reminderLimit = (it.reminderLimit - 1).coerceAtLeast(1)) } },
                    onPlus = { update { it.copy(reminderLimit = (it.reminderLimit + 1).coerceAtMost(10)) } },
                    minusEnabled = config.reminderLimit > 1,
                    plusEnabled = config.reminderLimit < 10,
                )
                StepperRow(
                    label = "强制休息时长",
                    valueText = "${config.forcedRestMs / 60_000} 分钟",
                    onMinus = { update { it.copy(forcedRestMs = (it.forcedRestMs - 60_000).coerceAtLeast(60_000)) } },
                    onPlus = { update { it.copy(forcedRestMs = (it.forcedRestMs + 60_000).coerceAtMost(30 * 60_000L)) } },
                    minusEnabled = config.forcedRestMs > 60_000,
                    plusEnabled = config.forcedRestMs < 30 * 60_000L,
                )
                StepperRow(
                    label = "离开后清零次数",
                    hint = "离开受管应用超过该时长，本次提醒次数清零",
                    valueText = "${config.leaveResetMs / 60_000} 分钟",
                    onMinus = { update { it.copy(leaveResetMs = (it.leaveResetMs - 60_000).coerceAtLeast(60_000)) } },
                    onPlus = { update { it.copy(leaveResetMs = (it.leaveResetMs + 60_000).coerceAtMost(10 * 60_000L)) } },
                    minusEnabled = config.leaveResetMs > 60_000,
                    plusEnabled = config.leaveResetMs < 10 * 60_000L,
                )
                Spacer(Modifier.height(4.dp))
                OrangeOutlinedButton(
                    text = "重置本次提醒次数",
                    onClick = {
                        resetHint = if (GuardService.resetCount(ctx)) "已重置本次提醒次数" else "守护未运行，无需重置"
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                resetHint?.let {
                    Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                }
            }

            SectionCard(title = "家长密码") {
                Text(
                    "用于进入设置、停止守护、解锁时长锁与加时、切换孩子档案。",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp,
                )
                Spacer(Modifier.height(8.dp))
                OrangeOutlinedButton(
                    text = "修改家长密码",
                    onClick = { showChangePin = true },
                    modifier = Modifier.fillMaxWidth(),
                )
                pinHint?.let {
                    Text(it, color = androidx.compose.ui.graphics.Color(0xFF4ADE80), fontSize = 12.sp)
                }
            }

            Button(
                onClick = onBack,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
            ) { Text("保存并返回") }
            Text(
                "所有修改即时生效（守护运行中也会在下一个检测周期应用）。",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp,
            )
        }
    }

    if (showResetUsedDialog) {
        AlertDialog(
            onDismissRequest = { showResetUsedDialog = false },
            title = { Text("重置今日已观看时长") },
            text = {
                Text(
                    "将把今日已观看的 ${usedMs / 60_000} 分钟清零，今天可以重新计时。" +
                        "提醒次数、强制休息状态与提醒记录不受影响。确定重置吗？",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showResetUsedDialog = false
                    if (!GuardService.resetTodayUsedTime(ctx)) {
                        repo.resetPersistedUsedMs()
                    }
                    resetUsedHint = "已清零今日已观看时长"
                }) { Text("确定重置") }
            },
            dismissButton = {
                TextButton(onClick = { showResetUsedDialog = false }) { Text("取消") }
            },
        )
    }

    if (showChangePin) {
        ChangePinDialog(
            pinManager = pinManager,
            onDone = {
                showChangePin = false
                pinHint = "家长密码已修改"
            },
            onDismiss = { showChangePin = false },
        )
    }
}

private val ActionOrange = Color(0xFFF59E0B)

@Composable
private fun OrangeOutlinedButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.height(48.dp),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = ActionOrange),
        border = BorderStroke(1.2.dp, ActionOrange.copy(alpha = 0.85f)),
    ) { Text(text, fontWeight = FontWeight.SemiBold) }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    AppCard {
        Text(
            title,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp,
            color = Color(0xFF93C5FD),
            letterSpacing = 0.4.sp,
        )
        Spacer(Modifier.height(8.dp))
        content()
    }
}

private const val MIN_DAILY_LIMIT_MS = 60_000L
private const val MAX_DAILY_LIMIT_MS = 240 * 60_000L

/** 每日上限步进：最低 1–5 分钟按 1 分钟调整，5 分钟以上按 5 分钟调整（20→15→10→5→4→3→2→1）。 */
internal fun dailyLimitMinus(currentMs: Long): Long {
    val cur = (currentMs / 60_000L).coerceAtLeast(1L)
    val next = if (cur > 5L) cur - 5L else cur - 1L
    return next.coerceAtLeast(1L) * 60_000L
}

internal fun dailyLimitPlus(currentMs: Long): Long {
    val cur = (currentMs / 60_000L).coerceAtLeast(1L)
    val next = if (cur < 5L) cur + 1L else cur + 5L
    return next.coerceAtMost(240L) * 60_000L
}

private fun formatMinutes(ms: Long): String {
    val totalMin = ms / 60_000L
    val h = totalMin / 60
    val m = totalMin % 60
    return when {
        h > 0 && m > 0 -> "${h} 小时 ${m} 分钟"
        h > 0 -> "${h} 小时"
        else -> "${m} 分钟"
    }
}