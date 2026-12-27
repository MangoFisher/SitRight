package com.sitright.app.ui

import com.sitright.app.tr

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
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
import androidx.compose.ui.text.font.FontStyle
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
import java.util.Locale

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
    val profileState = remember(refreshTick, activeProfileId) {
        val profiles = profileStore.listProfiles()
        val profile = profiles.firstOrNull { it.id == activeProfileId }
        when {
            profiles.isEmpty() -> tr("还没有孩子档案 · 点击新建并录入基准", "No child profile yet · tap to create one and enroll a baseline") to true
            profile == null -> tr("未选择档案 · 点击选择或新建", "No profile selected · tap to choose or create one") to true
            else -> {
                val land = profileStore.getBaseline(profile.id, "landscape")
                val port = profileStore.getBaseline(profile.id, "portrait")
                val marks = listOfNotNull(
                    land?.let { tr("横屏✓", "Landscape ✓") },
                    port?.let { tr("竖屏✓", "Portrait ✓") },
                ).joinToString(" ")
                if (marks.isEmpty()) {
                    tr("%s · 未录入基准，点击开始录入", "%s · No baseline yet, tap to enroll", profile.name) to true
                } else {
                    "${profile.name} · $marks" to false
                }
            }
        }
    }
    val profileSummary = profileState.first
    val profileNeedsAttention = profileState.second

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
        PermItemSpec(tr("相机", "Camera"), tr("前置摄像头检测视距与坐姿", "Front camera checks distance and posture"), cameraGranted) {
            permLauncher.launch(arrayOf(Manifest.permission.CAMERA))
        },
        PermItemSpec(tr("悬浮窗", "Overlay"), tr("显示提醒遮罩与时长锁", "Shows reminder overlays and time lock"), overlayGranted) {
            openOverlaySettings(ctx)
        },
        PermItemSpec(tr("使用情况访问", "Usage access"), tr("识别受管应用是否在前台", "Detects when a managed app is in front"), usageGranted) {
            openUsageAccessSettings(ctx)
        },
        PermItemSpec(tr("通知", "Notifications"), tr("常驻守护通知", "Persistent guarding notification"), notifGranted) {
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
                running -> tr("守护运行中", "Guarding is active")
                guardEnabled -> tr("守护已中断，请重新开启", "Guarding was interrupted; please restart it")
                else -> tr("守护未开启", "Guarding is off")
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
                                    Text(tr("今日时长限制已解除", "Today's time limit is unlocked"), color = AccentAmber, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        tr("今天剩余时间不会再触发时长锁，明天 00:00 自动恢复；可在「时长限制」中「重置今日已观看时长」立即恢复限额", "The time lock will not trigger again today and resets at 00:00 tomorrow. Use \"Reset today's watch time\" in Time limit to restore it now."),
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
                            label = tr("已观看", "Watched"),
                            value = tr("%d 分钟", "%d min", usedMs / 60_000),
                            valueColor = Color.White,
                            modifier = Modifier.weight(1f),
                        )
                        StatDivider()
                        StatBlock(
                            label = tr("每日限额", "Daily limit"),
                            value = if (config.dailyLimitEnabled) tr("%d 分钟", "%d min", config.dailyLimitMs / 60_000) else tr("关闭", "Off"),
                            valueColor = Color.White,
                            modifier = Modifier.weight(1f),
                        )
                        StatDivider()
                        StatBlock(
                            label = tr("已加时", "Added"),
                            value = tr("%d 分钟", "%d min", extraMs / 60_000),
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
                        ) { Text(tr("停止守护（需家长密码）", "Stop guarding (PIN required)"), fontWeight = FontWeight.SemiBold) }
                    } else {
                        Button(
                            onClick = { startGuard() },
                            enabled = canStart,
                            modifier = Modifier.fillMaxWidth().height(50.dp),
                            shape = RoundedCornerShape(14.dp),
                        ) { Text(if (guardEnabled) tr("重新开启守护", "Restart guarding") else tr("开启守护", "Start guarding")) }
                        if (!canStart) {
                            Spacer(Modifier.height(10.dp))
                            val missing = buildList {
                                if (!cameraGranted) add(tr("相机权限", "Camera permission"))
                                if (!overlayGranted) add(tr("悬浮窗权限", "Overlay permission"))
                                if (!usageGranted) add(tr("使用情况访问权限", "Usage access permission"))
                                if (!notifGranted) add(tr("通知权限", "Notification permission"))
                                if (!hasManagedApps) add(tr("至少选择 1 个受管应用", "Select at least 1 managed app"))
                            }.joinToString("、")
                            val onlyManagedMissing = allPermissions && !hasManagedApps
                            Text(
                                if (onlyManagedMissing) {
                                    tr("至少选择 1 个受管应用", "Select at least 1 managed app")
                                } else {
                                    tr("还差：%s", "Missing: %s", missing)
                                },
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
                    Text(tr("权限检查", "Permissions"), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                    Text(
                        if (missingPermCount == 0) tr("已全部完成", "All done") else tr("还差 %d 项", "%d missing", missingPermCount),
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
                                    tr("%d 项权限均已授予，无需处理", "All %d permissions granted; nothing to do", grantedPerms.size)
                                } else {
                                    tr("已授权 %d 项", "%d granted", grantedPerms.size)
                                },
                                color = AccentGreen,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                if (permsExpanded) tr("收起 ▴", "Hide ▴") else tr("展开 ▾", "Show ▾"),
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
            }

            // ---------- 后台保护设置引导 ----------
            AppCard {
                Text(
                    tr("后台保护", "Background protection setup"),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    tr(
                        "SitRight需要在后台持续识别受管应用、计时并分析前摄画面。请在手机/平板中开启相关设置，允许后台运行、和不被电池管理优化。很重要！！！",
                        "SitRight needs to continuously identify managed apps, track usage time, and analyze front-camera footage in the background. Please enable the relevant settings on your phone or tablet to allow background running and exclude SitRight from battery optimization. This is very important!!!",
                    ),
                    color = AccentAmber,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    fontStyle = FontStyle.Italic,
                )
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { openBatteryOptimizationSettings(ctx) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                ) {
                    Text(
                        tr("打开电池 / 后台设置", "Open battery / background settings"),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }

            // ---------- 功能入口 ----------
            AppCard(padding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)) {
                NavRow(
                    glyph = "◉",
                    title = tr("孩子坐姿档案与基准", "Child posture profiles & baseline"),
                    summary = profileSummary,
                    highlight = profileNeedsAttention,
                    onClick = { requirePin { onOpen(Screen.Profiles) } },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), modifier = Modifier.padding(start = 58.dp))
                NavRow("▣", tr("受管应用", "Managed apps"), tr("%d 个", "%d apps", config.managedPackages.size)) {
                    requirePin { onOpen(Screen.ManagedApps) }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), modifier = Modifier.padding(start = 58.dp))
                NavRow("◐", tr("规则与提醒", "Rules & reminders"), tr("提醒上限 %d 次 · 强制休息 %d 分钟", "Limit %d reminders · rest %d min", config.reminderLimit, config.forcedRestMs / 60_000)) {
                    requirePin { onOpen(Screen.Detection) }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), modifier = Modifier.padding(start = 58.dp))
                NavRow(
                    "◷",
                    tr("时长限制", "Time limit"),
                    if (!config.dailyLimitEnabled) tr("已关闭", "Off") else tr("每日 %d 分钟", "%d min/day", config.dailyLimitMs / 60_000) +
                        (if (extraMs > 0L) tr(" · 已加时 %d 分钟", " · +%d min added", extraMs / 60_000) else "") +
                        (if (dailyUnlocked) tr(" · 今日已解除", " · unlocked today") else ""),
                ) {
                    requirePin { onOpen(Screen.TimeLimit) }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), modifier = Modifier.padding(start = 58.dp))
                NavRow("☰", tr("提醒记录", "Reminder history"), tr("查看", "View")) {
                    requirePin { onOpen(Screen.Records) }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), modifier = Modifier.padding(start = 58.dp))
                NavRow("⚙", tr("家长密码", "Parent PIN"), tr("修改 6 位家长密码", "Change 6-digit PIN")) {
                    requirePin { showChangePin = true }
                }
            }

            Text(
                tr("SitRight 不申请网络权限：画面只在设备本地分析，不保存、不上传。", "SitRight requests no network permission: analysis stays on-device and nothing is saved or uploaded."),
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
            title = { Text(tr("家长密码已修改", "Parent PIN changed"), style = MaterialTheme.typography.titleMedium) },
            text = { Text(tr("下次解锁、进入设置与切换档案时请使用新密码。", "Use the new PIN next time you unlock, open settings, or switch profiles."), color = MaterialTheme.colorScheme.onSurfaceVariant) },
            confirmButton = { TextButton(onClick = { pinChanged = false }) { Text(tr("知道了", "Got it")) } },
        )
    }

    if (showStopConfirm) {
        AlertDialog(
            onDismissRequest = { showStopConfirm = false },
            shape = RoundedCornerShape(24.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(tr("停止守护", "Stop guarding"), style = MaterialTheme.typography.titleMedium) },
            text = {
                Text(
                    tr(
                        "停止后不再计时、不再提醒，悬浮窗与摄像头检测都会关闭。\n\n今日已观看 %d 分钟会保留，重新开启后接着累计，明天零点自动归零；提醒记录与当前档案不受影响。",
                        "Stopping turns off timing, reminders, overlays, and camera detection.\n\nToday's %d min watched will be kept and continue accumulating after restarting; it resets at midnight. Records and the current profile are not affected.",
                        usedMs / 60_000,
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showStopConfirm = false
                    repo.setGuardEnabled(false)
                    GuardService.stop(ctx)
                }) { Text(tr("确定停止", "Stop")) }
            },
            dismissButton = {
                TextButton(onClick = { showStopConfirm = false }) { Text(tr("取消", "Cancel")) }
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
            Text(desc, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, lineHeight = 16.sp)
        }
        if (granted) {
            Text(tr("已授权", "Granted"), color = AccentGreen, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        } else {
            Surface(
                onClick = onFix,
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.primary,
            ) {
                Text(
                    tr("去授权", "Allow"),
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
private fun NavRow(
    glyph: String,
    title: String,
    summary: String,
    highlight: Boolean = false,
    onClick: () -> Unit,
) {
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
                    .background(if (highlight) AccentAmber.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    glyph,
                    color = if (highlight) AccentAmber else MaterialTheme.colorScheme.primary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, color = MaterialTheme.colorScheme.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Text(
                    summary,
                    color = if (highlight) AccentAmber else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp,
                    fontWeight = if (highlight) FontWeight.Medium else FontWeight.Normal,
                )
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

private fun tryStartActivity(ctx: Context, intent: Intent): Boolean =
    runCatching {
        ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(false)

/** 打开系统电池优化 / 后台管理设置：优先各品牌对应页面，失败时逐级降级到标准入口。 */
private fun openBatteryOptimizationSettings(ctx: Context) {
    val pkg = ctx.packageName
    val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager
    val alreadyIgnored = pm?.isIgnoringBatteryOptimizations(pkg) == true
    val marker = "${Build.MANUFACTURER} ${Build.BRAND}".lowercase(Locale.ROOT)
    val chineseOem = listOf(
        "huawei", "honor", "xiaomi", "redmi", "poco",
        "oppo", "oneplus", "realme", "vivo", "iqoo",
    ).any { marker.contains(it) }
    val brandIntents: List<Intent> = if (listOf("huawei", "honor").any { marker.contains(it) }) {
        // 华为/荣耀的「应用耗电详情 → 启动管理」需要系统签名权限，无法直接打开；
        // 先进入系统「电池」页，用户点 SitRight 即可进入启动管理。
        listOf(Intent("android.intent.action.POWER_USAGE_SUMMARY"))
    } else when {
        listOf("xiaomi", "redmi", "poco").any { marker.contains(it) } -> listOf(
            Intent().setComponent(ComponentName("com.miui.powerkeeper", "com.miui.powerkeeper.ui.HiddenAppsConfigActivity"))
                .putExtra("package_name", pkg)
                .putExtra("package_label", "SitRight"),
            Intent().setComponent(ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")),
            Intent().setComponent(ComponentName("com.miui.securitycenter", "com.miui.powerkeeper.ui.PowerKeepActivity")),
        )
        listOf("oppo", "oneplus", "realme").any { marker.contains(it) } -> listOf(
            Intent().setComponent(ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity")),
            Intent().setComponent(ComponentName("com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity")),
            Intent().setComponent(ComponentName("com.oplus.safecenter", "com.oplus.safecenter.permission.startup.StartupAppListActivity")),
            Intent().setComponent(ComponentName("com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity")),
            Intent().setComponent(ComponentName("com.coloros.oppoguardelf", "com.coloros.powermanager.fuelgaue.PowerUsageModelActivity")),
        )
        listOf("vivo", "iqoo").any { marker.contains(it) } -> listOf(
            Intent().setComponent(ComponentName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager")),
            Intent().setComponent(ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity")),
            Intent().setComponent(ComponentName("com.iqoo.secure", "com.iqoo.secure.safeguard.PurviewTabActivity")),
        )
        marker.contains("samsung") -> listOf(
            Intent().setComponent(ComponentName("com.samsung.android.lool", "com.samsung.android.lool.activity.BatteryActivity")),
            Intent().setComponent(ComponentName("com.samsung.android.lool", "com.samsung.android.sm.ui.battery.BatteryActivity")),
            Intent().setComponent(ComponentName("com.samsung.android.sm_cn", "com.samsung.android.sm.ui.battery.BatteryActivity")),
        )
        else -> emptyList()
    }
    val standardIntents = buildList {
        // 国产 ROM 的电池优化弹窗不等于厂商后台放行，容易让用户误以为已完成，因此只走设置页；
        // 原生 Android 未忽略电池优化时优先弹标准确认框；已经忽略时确认框会直接关闭，则走列表页。
        if (!alreadyIgnored && !chineseOem) {
            add(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$pkg")))
        }
        add(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        add(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg")))
    }
    // 国内品牌优先进入厂商的后台 / 自启动管理页；原生 Android 优先弹标准的「忽略电池优化」确认框。
    val candidates = if (brandIntents.isEmpty()) standardIntents else brandIntents + standardIntents
    for (intent in candidates) {
        if (tryStartActivity(ctx, intent)) return
    }
}

private fun formatHomeMinutes(ms: Long): String {
    val totalMin = ms / 60_000L
    val h = totalMin / 60
    val m = totalMin % 60
    return when {
        h > 0 && m > 0 -> tr("%d 小时 %d 分钟", "%d h %d min", h, m)
        h > 0 -> tr("%d 小时", "%d h", h)
        else -> tr("%d 分钟", "%d min", m)
    }
}