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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sitright.app.data.SettingsRepository
import com.sitright.app.model.GuardConfig
import com.sitright.app.service.GuardService

/** 首页「规则与提醒」入口对应的独立页面：提醒方式、判定规则与强制休息。 */
@Composable
fun DetectionSettingsScreen(
    repo: SettingsRepository,
    onBack: () -> Unit,
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val config by repo.config.collectAsStateWithLifecycle()
    var resetHint by remember { mutableStateOf<String?>(null) }

    fun update(transform: (GuardConfig) -> GuardConfig) = repo.updateConfig(transform)

    ScreenScaffold(title = "规则与提醒", onBack = onBack) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // ---------- 提醒方式 ----------
            AppCard {
                Text("提醒方式", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = androidx.compose.ui.graphics.Color(0xFF93C5FD), letterSpacing = 0.4.sp)
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("语音提醒", color = MaterialTheme.colorScheme.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        Text(
                            "违规、强制休息、时长锁与到期提示时语音播报（播报期间自动压低视频音量）",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                        )
                    }
                    Switch(
                        checked = config.voiceEnabled,
                        onCheckedChange = { checked -> update { it.copy(voiceEnabled = checked) } },
                    )
                }
            }

            // ---------- 判定规则 ----------
            AppCard {
                Text("判定规则", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = androidx.compose.ui.graphics.Color(0xFF93C5FD), letterSpacing = 0.4.sp)
                Spacer(Modifier.height(6.dp))
                StepperRow(
                    label = "连续确认时长",
                    hint = "违规需持续这么久才计一次",
                    valueText = "${config.confirmMs / 1000}",
                    unit = "秒",
                    onMinus = { update { it.copy(confirmMs = (it.confirmMs - 1000).coerceAtLeast(3000)) } },
                    onPlus = { update { it.copy(confirmMs = (it.confirmMs + 1000).coerceAtMost(10000)) } },
                    minusEnabled = config.confirmMs > 3000,
                    plusEnabled = config.confirmMs < 10000,
                )
                StepperRow(
                    label = "提醒冷却时间",
                    hint = "一次提醒后多久内不重复计数",
                    valueText = "${config.cooldownMs / 1000}",
                    unit = "秒",
                    onMinus = { update { it.copy(cooldownMs = (it.cooldownMs - 10_000).coerceAtLeast(10_000)) } },
                    onPlus = { update { it.copy(cooldownMs = (it.cooldownMs + 10_000).coerceAtMost(120_000)) } },
                    minusEnabled = config.cooldownMs > 10_000,
                    plusEnabled = config.cooldownMs < 120_000,
                )
                StepperRow(
                    label = "恢复判定时长",
                    hint = "姿势恢复这么久后遮罩自动消失",
                    valueText = "${config.recoverMs / 1000}",
                    unit = "秒",
                    onMinus = { update { it.copy(recoverMs = (it.recoverMs - 1000).coerceAtLeast(2000)) } },
                    onPlus = { update { it.copy(recoverMs = (it.recoverMs + 1000).coerceAtMost(5000)) } },
                    minusEnabled = config.recoverMs > 2000,
                    plusEnabled = config.recoverMs < 5000,
                )
            }

            // ---------- 次数与强制休息 ----------
            AppCard {
                Text("次数与强制休息", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = androidx.compose.ui.graphics.Color(0xFF93C5FD), letterSpacing = 0.4.sp)
                Spacer(Modifier.height(6.dp))
                StepperRow(
                    label = "提醒次数上限",
                    hint = "达到后进入强制休息",
                    valueText = "${config.reminderLimit}",
                    unit = "次",
                    onMinus = { update { it.copy(reminderLimit = (it.reminderLimit - 1).coerceAtLeast(1)) } },
                    onPlus = { update { it.copy(reminderLimit = (it.reminderLimit + 1).coerceAtMost(10)) } },
                    minusEnabled = config.reminderLimit > 1,
                    plusEnabled = config.reminderLimit < 10,
                )
                StepperRow(
                    label = "强制休息时长",
                    valueText = "${config.forcedRestMs / 60_000}",
                    unit = "分钟",
                    onMinus = { update { it.copy(forcedRestMs = (it.forcedRestMs - 60_000).coerceAtLeast(60_000)) } },
                    onPlus = { update { it.copy(forcedRestMs = (it.forcedRestMs + 60_000).coerceAtMost(30 * 60_000L)) } },
                    minusEnabled = config.forcedRestMs > 60_000,
                    plusEnabled = config.forcedRestMs < 30 * 60_000L,
                )
                StepperRow(
                    label = "离开后清零次数",
                    hint = "离开受管应用超过该时长，本次提醒次数清零",
                    valueText = "${config.leaveResetMs / 60_000}",
                    unit = "分钟",
                    onMinus = { update { it.copy(leaveResetMs = (it.leaveResetMs - 60_000).coerceAtLeast(60_000)) } },
                    onPlus = { update { it.copy(leaveResetMs = (it.leaveResetMs + 60_000).coerceAtMost(10 * 60_000L)) } },
                    minusEnabled = config.leaveResetMs > 60_000,
                    plusEnabled = config.leaveResetMs < 10 * 60_000L,
                )
                Spacer(Modifier.height(4.dp))
                OrangeOutlinedButton(
                    text = "重置提醒次数",
                    onClick = {
                        resetHint = if (GuardService.resetCount(ctx)) "已重置提醒次数" else "守护未运行，无需重置"
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                resetHint?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                }
            }

            OutlinedButton(
                onClick = onBack,
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
            ) { Text("返回") }
        }
    }
}