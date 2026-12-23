package com.sitright.app.ui

import com.sitright.app.tr

import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sitright.app.data.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class InstalledApp(
    val pkg: String,
    val label: String,
    val icon: ImageBitmap? = null,
)

@Composable
fun ManagedAppsScreen(repo: SettingsRepository, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val config by repo.config.collectAsStateWithLifecycle()
    var apps by remember { mutableStateOf<List<InstalledApp>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var query by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) {
            val pm = ctx.packageManager
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val resolved = runCatching {
                pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
            }.getOrDefault(emptyList())
            resolved.mapNotNull { ri ->
                val pkg = ri.activityInfo?.packageName ?: return@mapNotNull null
                if (pkg == ctx.packageName) return@mapNotNull null
                val label = runCatching { ri.loadLabel(pm).toString() }.getOrDefault(pkg)
                val icon = runCatching {
                    ri.activityInfo.loadIcon(pm).toBitmap(96, 96).asImageBitmap()
                }.getOrNull()
                InstalledApp(pkg, label, icon)
            }.distinctBy { it.pkg }
                .sortedBy { it.label.lowercase() }
        }
        loading = false
    }

    fun setManaged(pkg: String, checked: Boolean) {
        repo.updateConfig { cfg ->
            cfg.copy(
                managedPackages = if (checked) cfg.managedPackages + pkg
                else cfg.managedPackages - pkg
            )
        }
    }

    val selectedApps = remember(apps, config.managedPackages) {
        apps.filter { it.pkg in config.managedPackages }
    }
    val filteredApps = remember(apps, query) {
        val q = query.trim()
        if (q.isEmpty()) apps
        else apps.filter {
            it.label.contains(q, ignoreCase = true) || it.pkg.contains(q, ignoreCase = true)
        }
    }

    ScreenScaffold(title = tr("受管应用", "Managed apps"), onBack = onBack) {
        Text(
            tr("只有这些应用处于前台时才会启动检测、计时与遮罩。请把常看的视频类应用都加进来，修改即时生效。", "Detection, timing, and overlays run only when one of these apps is in the foreground. Add the video apps your child uses; changes take effect immediately."),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 13.sp,
            modifier = Modifier.padding(bottom = 8.dp),
        )

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text(tr("搜索应用名称或包名", "Search by app name or package")) },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            trailingIcon = if (query.isNotEmpty()) {
                {
                    TextButton(onClick = { query = "" }) { Text(tr("清空", "Clear")) }
                }
            } else null,
        )

        if (!loading) {
            Spacer(Modifier.height(8.dp))
            if (selectedApps.isEmpty()) {
                Text(
                    tr("尚未选择受管应用：至少选择 1 个应用才能开启守护", "No managed apps selected: select at least 1 to start guarding"),
                    color = Color(0xFFFBBF24),
                    fontSize = 12.sp,
                    modifier = Modifier.padding(vertical = 2.dp),
                )
            } else {
                Text(
                    tr("已选 %d 个 · 点击可移除", "%d selected · tap to remove", selectedApps.size),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(bottom = 2.dp),
                )
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(vertical = 4.dp),
                ) {
                    items(selectedApps, key = { "selected-${it.pkg}" }) { app ->
                        SelectedAppChip(app = app, onRemove = { setManaged(app.pkg, false) })
                    }
                }
            }
        }

        when {
            loading -> {
                Text(
                    tr("正在读取已安装应用…", "Loading installed apps…"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
            apps.isEmpty() -> {
                Text(
                    tr("没有找到可启动的应用", "No launchable apps found"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
            filteredApps.isEmpty() -> {
                Text(
                    tr("没有找到匹配的应用", "No matching apps"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
            else -> {
                if (query.isNotBlank()) {
                    Text(
                        tr("找到 %d 个应用", "%d apps found", filteredApps.size),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp),
                    )
                }
                LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f)) {
                    items(filteredApps, key = { it.pkg }) { app ->
                        val checked = app.pkg in config.managedPackages
                        AppRow(
                            app = app,
                            checked = checked,
                            onToggle = { setManaged(app.pkg, !checked) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectedAppChip(app: InstalledApp, onRemove: () -> Unit) {
    Surface(
        onClick = onRemove,
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 8.dp, end = 10.dp, top = 5.dp, bottom = 5.dp),
        ) {
            AppIcon(app = app, size = 22.dp)
            Spacer(Modifier.width(6.dp))
            Text(
                app.label,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 140.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text("×", color = MaterialTheme.colorScheme.onPrimaryContainer, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun AppRow(app: InstalledApp, checked: Boolean, onToggle: () -> Unit) {
    val bg = if (checked) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f) else Color.Transparent
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .clickable(onClick = onToggle)
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(app = app, size = 40.dp)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                app.label,
                color = MaterialTheme.colorScheme.onBackground,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                app.pkg,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        Checkbox(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun AppIcon(app: InstalledApp, size: Dp) {
    val icon = app.icon
    if (icon != null) {
        Image(
            bitmap = icon,
            contentDescription = null,
            modifier = Modifier.size(size).clip(RoundedCornerShape(8.dp)),
        )
    } else {
        Box(
            modifier = Modifier
                .size(size)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                app.label.take(1).uppercase(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = (size.value * 0.45f).sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}
