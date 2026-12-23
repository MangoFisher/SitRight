package com.sitright.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.sitright.app.data.PinManager
import com.sitright.app.data.SettingsRepository
import com.sitright.app.service.ForegroundAppMonitor
import com.sitright.app.ui.EnrollmentScreen
import com.sitright.app.ui.HomeScreen
import com.sitright.app.ui.ManagedAppsScreen
import com.sitright.app.ui.PinVerifyDialog
import com.sitright.app.ui.ProfileListScreen
import com.sitright.app.ui.RecordsScreen
import com.sitright.app.ui.Screen
import com.sitright.app.ui.DetectionSettingsScreen
import com.sitright.app.ui.TimeLimitScreen
import com.sitright.app.ui.SitRightTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            SitRightTheme {
                AppRoot()
            }
        }
    }
}

@Composable
private fun AppRoot() {
    val ctx = LocalContext.current
    val repo = remember { SettingsRepository.get(ctx) }
    val pin = remember { PinManager.get(ctx) }
    val monitor = remember { ForegroundAppMonitor(ctx) }

    var hasPin by remember { mutableStateOf(pin.hasPin()) }
    var screen by remember { mutableStateOf<Screen>(Screen.Home) }
    var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    if (!hasPin) {
        SetPinScreen(
            onDone = { newPin ->
                pin.setPin(newPin)
                hasPin = true
            }
        )
        return
    }

    // App 退到后台 / 锁屏：取消未完成的验证并回到首页，重新进入设置必须再次输入 PIN
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        pendingAction = null
        screen = Screen.Home
    }

    BackHandler(enabled = screen != Screen.Home) {
        screen = if (screen is Screen.Enrollment) Screen.Profiles else Screen.Home
    }

    // PIN 验证统一收口在首页：每次受保护入口都重新验证，不做会话级免密
    val requirePin: (() -> Unit) -> Unit = { action ->
        pendingAction = action
    }

    val current = screen
    when (current) {
        Screen.Home -> HomeScreen(
            repo = repo,
            monitor = monitor,
            onOpen = { screen = it },
            requirePin = requirePin,
        )
        Screen.ManagedApps -> ManagedAppsScreen(repo = repo, onBack = { screen = Screen.Home })
        Screen.Detection -> DetectionSettingsScreen(
            repo = repo,
            onBack = { screen = Screen.Home },
        )
        Screen.TimeLimit -> TimeLimitScreen(repo = repo, onBack = { screen = Screen.Home })
        Screen.Profiles -> ProfileListScreen(
            onBack = { screen = Screen.Home },
            onEnroll = { p -> screen = Screen.Enrollment(p.id, p.name) },
        )
        is Screen.Enrollment -> EnrollmentScreen(
            profileId = current.profileId,
            profileName = current.profileName,
            onBack = { screen = Screen.Profiles },
        )
        Screen.Records -> RecordsScreen(onBack = { screen = Screen.Home })
    }

    pendingAction?.let { action ->
        PinVerifyDialog(
            title = tr("家长验证", "Parent verification"),
            verify = { pin.verify(it) },
            onVerified = {
                pendingAction = null
                action()
            },
            onDismiss = { pendingAction = null },
        )
    }
}

/** 首次使用：设置 6 位家长密码（输入两次）。 */
@Composable
private fun SetPinScreen(onDone: (String) -> Unit) {
    var first by remember { mutableStateOf<String?>(null) }
    var input by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var submitting by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            com.sitright.app.ui.LogoBadge(size = 84.dp, corner = 24.dp)
            Spacer(Modifier.height(18.dp))
            Text(
                if (first == null) tr("设置家长密码", "Set parent PIN") else tr("再次输入确认", "Confirm PIN"),
                color = MaterialTheme.colorScheme.onBackground,
                fontWeight = FontWeight.Bold,
                fontSize = 24.sp,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                error ?: (if (first == null) tr("设置 6 位数字密码，用于进入设置、停止守护与解锁时长锁", "Set a 6-digit PIN to open settings, stop guarding, and unlock the time limit") else tr("请再输入一次相同的密码", "Enter the same PIN again")),
                color = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(20.dp))
            Text(
                buildString {
                    for (i in 0 until 6) {
                        if (i > 0) append(' ')
                        append(if (i < input.length) '●' else '○')
                    }
                },
                color = MaterialTheme.colorScheme.onBackground,
                fontSize = 30.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(18.dp))
            val rows = listOf(
                listOf("1", "2", "3"),
                listOf("4", "5", "6"),
                listOf("7", "8", "9"),
                listOf("清空", "0", "删除"),
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (row in rows) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                                                onDone(newPin)
                                            }
                                        } else {
                                            error = tr("两次输入不一致，请重新设置", "PINs do not match. Please try again")
                                            first = null
                                            input = ""
                                        }
                                    }
                                },
                                shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.size(width = 84.dp, height = 54.dp),
                            ) {
                                Text(
                                    pinKeyLabel(key),
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(top = 12.dp),
                                    fontSize = if (key.length == 1) 22.sp else 15.sp,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    fontWeight = if (key.length == 1) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}