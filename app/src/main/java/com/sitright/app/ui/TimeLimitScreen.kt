package com.sitright.app.ui

import com.sitright.app.tr

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sitright.app.data.SettingsRepository
import com.sitright.app.model.GuardConfig
import com.sitright.app.service.GuardService

private val LimitAmber = Color(0xFFFBBF24)
private val LimitBlue = Color(0xFF7DD3FC)

/** 首页「时长限制」入口对应的独立页面：只放与观看时长有关的状态与设置。 */
@Composable
fun TimeLimitScreen(repo: SettingsRepository, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val config by repo.config.collectAsStateWithLifecycle()
    val usedMs by repo.usedMsToday.collectAsStateWithLifecycle()
    val extraMs by repo.extraMsToday.collectAsStateWithLifecycle()
    val dailyUnlocked by repo.dailyUnlocked.collectAsStateWithLifecycle()
    var showResetUsedDialog by remember { mutableStateOf(false) }
    var resetUsedHint by remember { mutableStateOf<String?>(null) }

    fun update(transform: (GuardConfig) -> GuardConfig) = repo.updateConfig(transform)

    val remainingMs = (config.dailyLimitMs + extraMs - usedMs).coerceAtLeast(0L)

    ScreenScaffold(title = tr("每日观看时长", "Daily screen time"), onBack = onBack) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // ---------- 今日状态 ----------
            AppCard {
                Text(tr("今日状态", "Today"), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF93C5FD), letterSpacing = 0.4.sp)
                Spacer(Modifier.height(12.dp))
                Row(modifier = Modifier.fillMaxWidth()) {
                    LimitStat(tr("已观看", "Watched"), tr("%d 分钟", "%d min", usedMs / 60_000), Color.White, Modifier.weight(1f))
                    LimitStat(tr("每日上限", "Daily limit"), tr("%d 分钟", "%d min", config.dailyLimitMs / 60_000), Color.White, Modifier.weight(1f))
                    LimitStat(tr("已加时", "Added"), tr("%d 分钟", "%d min", extraMs / 60_000), if (extraMs > 0L) LimitBlue else Color.White, Modifier.weight(1f))
                    LimitStat(tr("剩余", "Left"), tr("%d 分钟", "%d min", (remainingMs + 59_999) / 60_000), if (remainingMs == 0L) LimitAmber else Color(0xFF4ADE80), Modifier.weight(1f))
                }
                if (dailyUnlocked) {
                    Spacer(Modifier.height(12.dp))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFF3A2E12),
                        border = BorderStroke(1.dp, LimitAmber.copy(alpha = 0.55f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            tr("今日时长限制已解除：今天不再触发时长锁，明天 00:00 自动恢复。点下方「重置今日已观看时长」可立即恢复限额。", "Today's limit is unlocked: the time lock will not trigger again today and will reset at 00:00 tomorrow. Tap \"Reset today's watch time\" below to restore it now."),
                            color = Color(0xFFE7C87A),
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        )
                    }
                }
            }

            // ---------- 限额设置 ----------
            AppCard {
                Text(tr("限额设置", "Limit settings"), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF93C5FD), letterSpacing = 0.4.sp)
                Spacer(Modifier.height(8.dp))
                StepperRow(
                    label = tr("每日上限", "Daily limit"),
                    hint = tr("累计观看达到上限后常驻遮罩，需家长密码解锁；5 分钟以内可按 1 分钟微调", "A full-screen lock appears when the limit is reached; unlock with the parent PIN. Below 5 min, steps are 1 min"),
                    valueText = "${config.dailyLimitMs / 60_000}",
                    unit = tr("分钟", "min"),
                    onMinus = { update { it.copy(dailyLimitMs = dailyLimitMinus(it.dailyLimitMs)) } },
                    onPlus = { update { it.copy(dailyLimitMs = dailyLimitPlus(it.dailyLimitMs)) } },
                    minusEnabled = config.dailyLimitMs > MIN_DAILY_LIMIT_MS,
                    plusEnabled = config.dailyLimitMs < MAX_DAILY_LIMIT_MS,
                )
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(tr("到期前提示", "Expiry warning"), color = MaterialTheme.colorScheme.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        Text(
                            tr("剩余 1 分钟时顶部弹出通知样式横幅并语音提醒", "Show a top banner and voice reminder with 1 minute left"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                        )
                    }
                    Switch(
                        checked = config.expiryWarningEnabled,
                        onCheckedChange = { checked -> update { it.copy(expiryWarningEnabled = checked) } },
                    )
                }
            }

            // ---------- 今日操作 ----------
            AppCard {
                Text(tr("今日操作", "Today's actions"), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF93C5FD), letterSpacing = 0.4.sp)
                Spacer(Modifier.height(10.dp))
                OrangeOutlinedButton(
                    text = tr("重置今日已观看时长", "Reset today's watch time"),
                    onClick = { showResetUsedDialog = true },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    tr("今日已观看 %d 分钟。将清零今日已观看时长与当日加时额度，并恢复今日时长限制；不影响提醒次数与提醒记录。", "Watched %d min today. This clears today's watch time and extra time, and restores today's limit; reminder count and records are not affected.", usedMs / 60_000),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                )
                resetUsedHint?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it, color = Color(0xFF4ADE80), fontSize = 12.sp)
                }
            }

            OutlinedButton(
                onClick = onBack,
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
            ) { Text(tr("返回", "Back")) }
        }
    }

    if (showResetUsedDialog) {
        AlertDialog(
            onDismissRequest = { showResetUsedDialog = false },
            shape = RoundedCornerShape(24.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(tr("重置今日已观看时长", "Reset today's watch time")) },
            text = {
                Text(
                    tr(
                        "将把今日已观看的 %d 分钟和今日已加时的 %d 分钟清零，并恢复今日时长限制（若今日曾解除限制也会一并恢复）。提醒次数、强制休息与提醒记录不受影响。确定重置吗？",
                        "This will clear %d min watched and %d min added today, and restore today's time limit (including any unlock). Reminder count, forced rest, and records are not affected. Reset now?",
                        usedMs / 60_000, extraMs / 60_000,
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showResetUsedDialog = false
                    if (!GuardService.resetTodayUsedTime(ctx)) {
                        repo.resetPersistedUsedMs()
                    }
                    resetUsedHint = tr("已清零今日已观看时长，并恢复今日时长限制", "Today's watch time cleared and time limit restored")
                }) { Text(tr("确定重置", "Reset")) }
            },
            dismissButton = {
                TextButton(onClick = { showResetUsedDialog = false }) { Text(tr("取消", "Cancel")) }
            },
        )
    }
}

@Composable
private fun LimitStat(label: String, value: String, valueColor: Color, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = valueColor, fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 1, textAlign = TextAlign.Center)
        Spacer(Modifier.height(4.dp))
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
    }
}

internal const val MIN_DAILY_LIMIT_MS = 60_000L
internal const val MAX_DAILY_LIMIT_MS = 240 * 60_000L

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
