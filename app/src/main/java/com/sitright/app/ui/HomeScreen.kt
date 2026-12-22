package com.sitright.app.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sitright.app.data.PinManager
import com.sitright.app.data.ProfileStore
import com.sitright.app.data.SettingsRepository
import com.sitright.app.service.ForegroundAppMonitor
import com.sitright.app.service.GuardService

private val AccentGreen = Color(0xFF4ADE80)
private val AccentAmber = Color(0xFFFBBF24)
private val AccentBlue = Color(0xFF7DD3FC)

@Composable
fun HomeScreen(
    repo: SettingsRepository,
    monitor: ForegroundAppMonitor,
    onOpen: (Screen) -> Unit,
    requirePin: (action: () -> Unit) -> Unit,
) {
    val ctx = LocalContext.current
    val config by repo.config.collectAsStateWithLifecycle()
    val running by GuardService.running.collectAsStateWithLifecycle()
    val guardEnabled by repo.guardEnabled.collectAsStateWithLifecycle()
    val usedMs by repo.usedMsToday.collectAsStateWithLifecycle()
    val extraMs by repo.extraMsToday.collectAsStateWithLifecycle()
    val dailyUnlocked by repo.dailyUnlocked.collectAsStateWithLifecycle()

    var refreshTick by remember { mutableIntStateOf(0) }
    var showStopConfirm by remember { mutableStateOf(false) }
    var showChangePin by remember { mutableStateOf(false) }
    var pinChanged by remember { mutableStateOf(false) }
    var permsExpanded by remember { mutableStateOf(false) }
    val pinManager = remember { PinManager.get(ctx) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refreshTick++ }

    val cameraGranted = remember(refreshTick) {
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    }
    val overlayGranted = remember(refreshTick) { Settings.canDrawOverlays(ctx) }
    val usageGranted = remember(refreshTick) { monitor.hasPermission() }
    val notifGranted = remember(refreshTick) {
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }
    val activeProfileId by repo.activeProfileId.collectAsStateWithLifecycle()
    val profileStore = remember { ProfileStore.get(ctx) }
    val profileSummary = remember(refreshTick, activeProfileId) {
        val profile = profileStore.listProfiles().firstOrNull { it.id == activeProfileId }
        if (profile == null) {
            "未选择档案"
        } else {
            val land = profileStore.getBaseline(profile.id, "landscape")
            val port = profileStore.getBaseline(profile.id, "portrait")
            val marks = listOfNotNull(
                land?.let { "横屏✓" },
                port?.let { "竖屏✓" },
            ).joinToString(" ")
            "${profile.name} · " + if (marks.isEmpty()) "未录入基准" else marks
        }
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { refreshTick++ }

    val allPermissions = cameraGranted && overlayGranted && usageGranted && notifGranted
    val hasManagedApps = config.managedPackages.isNotEmpty()
    val canStart = allPermissions && hasManagedApps
    val missingPermCount = listOf(cameraGranted, overlayGranted, usageGranted, notifGranted).count { !it }

    fun startGuard() {
        repo.setGuardEnabled(true)
        GuardService.start(ctx)
    }

    val permItems = listOf(
        PermItemSpec("相机", "前置摄像头检测视距与坐姿", cameraGranted) {
            permLauncher.launch(arrayOf(Manifest.permission.CAMERA))
        },
        PermItemSpec("悬浮窗", "显示提醒遮罩与时长锁", overlayGranted) {
            openOverlaySettings(ctx)
        },
        PermItemSpec("使用情况访问", "识别受管应用是否在前台", usageGranted) {
            openUsageAccessSettings(ctx)
        },
        PermItemSpec("通知", "常驻守护通知", notifGranted) {
            if (Build.VERSION.SDK_INT >= 33) {
                permLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
            }
        },
    )
    val missingPerms = permItems.filter { !it.granted }
    val grantedPerms = permItems.filter { it.granted }

    ScreenScaffold(
        title = "SitRight",
        titleContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LogoBadge(size = 34.dp, corner = 10.dp)
                Spacer(Modifier.width(10.dp))
                Text("SitRight", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground)
            }
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // ---------- 守护状态（主视觉卡片） ----------
            val statusText = when {
                running -> "守护运行中"
                guardEnabled -> "守护已中断，请重新开启"
                else -> "守护未开启"
            }
            val statusColor = when {
                running -> AccentGreen
                guardEnabled -> AccentAmber
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = Color.Transparent,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color(0xFF172A44),
                                    Color(0xFF111A26),
                                )
                            )
                        )
                        .padding(18.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(statusColor),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(statusText, color = statusColor, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    }
                    if (config.dailyLimitEnabled && dailyUnlocked) {
                        Spacer(Modifier.height(12.dp))
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0xFF3A2E12),
                            border = BorderStroke(1.dp, AccentAmber.copy(alpha = 0.55f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            ) {
                                Text("!", color = AccentAmber, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Spacer(Modifier.width(8.dp))
                                Column {
                                    Text("今日时长限制已解除", color = AccentAmber, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        "今天剩余时间不会再触发时长锁，明天 00:00 自动恢复；可在「时长限制」中「重置今日已观看时长」立即恢复限额",
                                        color = Color(0xFFE7C87A),
                                        fontSize = 11.sp,
                                        lineHeight = 15.sp,
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    // 三个数值：已观看 / 每日限额 / 已加时
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        StatBlock(
                            label = "已观看",
                            value = "${usedMs / 60_000} 分钟",
                            valueColor = Color.White,
                            modifier = Modifier.weight(1f),
                        )
                        StatDivider()
                        StatBlock(
                            label = "每日限额",
                            value = if (config.dailyLimitEnabled) "${config.dailyLimitMs / 60_000} 分钟" else "关闭",
                            valueColor = Color.White,
                            modifier = Modifier.weight(1f),
                        )
                        StatDivider()
                        StatBlock(
                            label = "已加时",
                            value = "${extraMs / 60_000} 分钟",
                            valueColor = if (extraMs > 0L) AccentBlue else Color.White,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(18.dp))
                    if (running) {
                        OutlinedButton(
                            onClick = { requirePin { showStopConfirm = true } },
                            modifier = Modifier.fillMaxWidth().height(50.dp),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onBackground),
                        ) { Text("停止守护（需家长密码）", fontWeight = FontWeight.SemiBold) }
                    } else {
                        Button(
                            onClick = { startGuard() },
                            enabled = canStart,
                            modifier = Modifier.fillMaxWidth().height(50.dp),
                            shape = RoundedCornerShape(14.dp),
                        ) { Text(if (guardEnabled) "重新开启守护" else "开启守护") }
                        if (!canStart) {
                            Spacer(Modifier.height(10.dp))
                            val missing = buildList {
                                if (!cameraGranted) add("相机权限")
                                if (!overlayGranted) add("悬浮窗权限")
                                if (!usageGranted) add("使用情况访问权限")
                                if (!notifGranted) add("通知权限")
                                if (!hasManagedApps) add("至少 1 个受管应用")
                            }.joinToString("、")
                            Text(
                                "还差：$missing",
                                color = AccentAmber,
                                fontSize = 13.sp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }

            // ---------- 权限 ----------
            AppCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("权限检查", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                    Text(
                        if (missingPermCount == 0) "已全部完成" else "还差 $missingPermCount 项",
                        color = if (missingPermCount == 0) AccentGreen else AccentAmber,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
                Spacer(Modifier.height(8.dp))
                // 未授权的项始终展开展示
                missingPerms.forEach { item ->
                    PermissionItem(item.title, item.desc, granted = false, onFix = item.onFix)
                }
                if (grantedPerms.isNotEmpty()) {
                    // 已授权的项折叠为一行摘要，点击可展开/收起查看
                    Surface(
                        onClick = { permsExpanded = !permsExpanded },
                        color = Color.Transparent,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(vertical = 4.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(Color(0xFF143524)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("✓", color = AccentGreen, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            }
                            Spacer(Modifier.width(9.dp))
                            Text(
                                if (missingPerms.isEmpty()) {
                                    "${grantedPerms.size} 项权限均已授予，无需处理"
                                } else {
                                    "已授权 ${grantedPerms.size} 项"
                                },
                                color = AccentGreen,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                if (permsExpanded) "收起 ▴" else "展开 ▾",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                    if (permsExpanded) {
                        grantedPerms.forEach { item ->
                            PermissionItem(item.title, item.desc, granted = true, onFix = item.onFix)
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.padding(vertical = 10.dp))
                Text(
                    "建议允许 SitRight 自启动并关闭电池优化，否则守护服务可能被系统清理。",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                )
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { openAppDetails(ctx) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                ) { Text("打开应用详情（自启动 / 电池优化）", fontSize = 14.sp) }
            }

            // ---------- 功能入口 ----------
            AppCard(padding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)) {
                NavRow("▣", "受管应用", "${config.managedPackages.size} 个") {
                    requirePin { onOpen(Screen.ManagedApps) }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), modifier = Modifier.padding(start = 58.dp))
                NavRow("◐", "规则与提醒", "提醒上限 ${config.reminderLimit} 次 · 强制休息 ${config.forcedRestMs / 60_000} 分钟") {
                    requirePin { onOpen(Screen.Detection) }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), modifier = Modifier.padding(start = 58.dp))
                NavRow(
                    "◷",
                    "时长限制",
                    if (!config.dailyLimitEnabled) "已关闭" else "每日 ${config.dailyLimitMs / 60_000} 分钟" +
                        (if (extraMs > 0L) " · 已加时 ${extraMs / 60_000} 分钟" else "") +
                        (if (dailyUnlocked) " · 今日已解除" else ""),
                ) {
                    requirePin { onOpen(Screen.TimeLimit) }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), modifier = Modifier.padding(start = 58.dp))
                NavRow("◉", "孩子坐姿档案与基准", profileSummary) {
                    requirePin { onOpen(Screen.Profiles) }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), modifier = Modifier.padding(start = 58.dp))
                NavRow("☰", "提醒记录", "查看") {
                    requirePin { onOpen(Screen.Records) }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), modifier = Modifier.padding(start = 58.dp))
                NavRow("⚙", "家长密码", "修改 6 位家长密码") {
                    requirePin { showChangePin = true }
                }
            }

            Text(
                "SitRight 不申请网络权限：画面只在设备本地分析，不保存、不上传。",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
            )
        }
    }

    if (showChangePin) {
        ChangePinDialog(
            pinManager = pinManager,
            onDone = {
                showChangePin = false
                pinChanged = true
            },
            onDismiss = { showChangePin = false },
        )
    }
    if (pinChanged) {
        AlertDialog(
            onDismissRequest = { pinChanged = false },
            shape = RoundedCornerShape(24.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("家长密码已修改", style = MaterialTheme.typography.titleMedium) },
            text = { Text("下次解锁、进入设置与切换档案时请使用新密码。", color = MaterialTheme.colorScheme.onSurfaceVariant) },
            confirmButton = { TextButton(onClick = { pinChanged = false }) { Text("知道了") } },
        )
    }

    if (showStopConfirm) {
        AlertDialog(
            onDismissRequest = { showStopConfirm = false },
            shape = RoundedCornerShape(24.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("停止守护", style = MaterialTheme.typography.titleMedium) },
            text = {
                Text(
                    "停止后不再计时、不再提醒，悬浮窗与摄像头检测都会关闭。\n\n" +
                        "今日已观看 ${usedMs / 60_000} 分钟会保留，重新开启后接着累计，" +
                        "明天零点自动归零；提醒记录与当前档案不受影响。",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showStopConfirm = false
                    repo.setGuardEnabled(false)
                    GuardService.stop(ctx)
                }) { Text("确定停止") }
            },
            dismissButton = {
                TextButton(onClick = { showStopConfirm = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun StatBlock(label: String, value: String, valueColor: Color, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = valueColor, fontWeight = FontWeight.Bold, fontSize = 20.sp, maxLines = 1)
        Spacer(Modifier.height(4.dp))
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
    }
}

@Composable
private fun StatDivider() {
    Box(
        modifier = Modifier
            .width(1.dp)
            .height(30.dp)
            .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
    )
}

private data class PermItemSpec(
    val title: String,
    val desc: String,
    val granted: Boolean,
    val onFix: () -> Unit,
)

@Composable
private fun PermissionItem(title: String, desc: String, granted: Boolean, onFix: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(if (granted) Color(0xFF143524) else Color(0xFF3A2E12)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (granted) "✓" else "!",
                color = if (granted) AccentGreen else AccentAmber,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = MaterialTheme.colorScheme.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(desc, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
        }
        if (granted) {
            Text("已授权", color = AccentGreen, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        } else {
            Surface(
                onClick = onFix,
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.primary,
            ) {
                Text(
                    "去授权",
                    color = MaterialTheme.colorScheme.onPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun NavRow(glyph: String, title: String, summary: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        color = Color.Transparent,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                Text(glyph, color = MaterialTheme.colorScheme.primary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, color = MaterialTheme.colorScheme.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Text(summary, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            }
            Text("›", color = MaterialTheme.colorScheme.outline, fontSize = 20.sp)
        }
    }
}

private fun openOverlaySettings(ctx: Context) {
    runCatching {
        ctx.startActivity(
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}

private fun openUsageAccessSettings(ctx: Context) {
    runCatching {
        ctx.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.onFailure {
        runCatching {
            ctx.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}

private fun openAppDetails(ctx: Context) {
    runCatching {
        ctx.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}

private fun formatHomeMinutes(ms: Long): String {
    val totalMin = ms / 60_000L
    val h = totalMin / 60
    val m = totalMin % 60
    return when {
        h > 0 && m > 0 -> "${h} 小时 ${m} 分钟"
        h > 0 -> "${h} 小时"
        else -> "${m} 分钟"
    }
}