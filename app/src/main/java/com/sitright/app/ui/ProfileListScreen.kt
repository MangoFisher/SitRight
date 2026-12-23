package com.sitright.app.ui

import com.sitright.app.tr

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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sitright.app.data.ProfileStore
import com.sitright.app.data.SettingsRepository
import com.sitright.app.model.Baseline
import com.sitright.app.model.ChildProfile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 孩子档案列表：新建 / 设为当前 / 录入（横竖屏分别）基准 / 删除。
 * 多个孩子共用一台设备时由家长手动切换当前档案（需家长 PIN）。
 */
@Composable
fun ProfileListScreen(
    onBack: () -> Unit,
    onEnroll: (ChildProfile) -> Unit,
) {
    val ctx = LocalContext.current
    val store = remember { ProfileStore.get(ctx) }
    val repo = remember { SettingsRepository.get(ctx) }
    val activeId by repo.activeProfileId.collectAsStateWithLifecycle()
    var refresh by remember { mutableIntStateOf(0) }
    val profiles = remember(refresh) { store.listProfiles() }
    var showAdd by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<ChildProfile?>(null) }

    ScreenScaffold(title = tr("孩子坐姿档案与基准", "Posture profiles & baseline"), onBack = onBack) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(
                    tr("每个孩子录入一套自己的基准坐姿（横屏 / 竖屏分开）。检测时按当前档案的基准判断偏离量；不存图像、不存人脸特征。平板换位置或孩子明显长高后请重新录入。", "Each child gets their own posture baseline (separate for landscape and portrait). Detection compares deviations against the current profile. No images or face features are stored. Re-enroll if the tablet moves or your child grows noticeably."),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp,
                )
            }
            if (profiles.isEmpty()) {
                item {
                    Text(
                        tr("还没有孩子档案。点击下方按钮新建，然后按引导录入基准。", "No child profiles yet. Tap the button below to create one, then follow the guide to enroll a baseline."),
                        color = Color(0xFFFBBF24),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                }
            }
            items(profiles, key = { it.id }) { p ->
                val landscape = remember(p.id, refresh) { store.getBaseline(p.id, "landscape") }
                val portrait = remember(p.id, refresh) { store.getBaseline(p.id, "portrait") }
                val isActive = p.id == activeId
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (isActive) Color(0xFF14243B) else MaterialTheme.colorScheme.surface
                    ),
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                p.name,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                            )
                            if (isActive) {
                                Text(tr("● 当前使用", "● In use"), color = Color(0xFF4ADE80), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        BaselineLine(tr("横屏", "Landscape"), landscape)
                        BaselineLine(tr("竖屏", "Portrait"), portrait)
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Button(
                                onClick = {
                                    repo.setActiveProfile(p.id)
                                    onEnroll(p)
                                },
                            ) { Text(if (landscape == null && portrait == null) tr("录入基准", "Enroll baseline") else tr("重新录入", "Re-enroll")) }
                            if (!isActive) {
                                OutlinedButton(onClick = {
                                    repo.setActiveProfile(p.id)
                                    refresh++
                                }) { Text(tr("设为当前", "Set as current")) }
                            }
                            Spacer(Modifier.weight(1f))
                            TextButton(onClick = { deleteTarget = p }) {
                                Text(tr("删除", "Delete"), color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
            item {
                Button(onClick = { showAdd = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(tr("新建孩子档案并录入", "New child profile & enroll"))
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    if (showAdd) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text(tr("新建孩子档案", "New child profile")) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { if (it.length <= 12) name = it },
                    label = { Text(tr("孩子昵称（最多 12 字）", "Child nickname (max 12 chars)")) },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(
                    enabled = name.isNotBlank(),
                    onClick = {
                        val p = store.createProfile(name.trim())
                        repo.setActiveProfile(p.id)
                        showAdd = false
                        refresh++
                        onEnroll(p)
                    },
                ) { Text(tr("创建并录入基准", "Create & enroll baseline")) }
            },
            dismissButton = {
                TextButton(onClick = { showAdd = false }) { Text(tr("取消", "Cancel")) }
            },
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text(tr("删除档案", "Delete profile")) },
            text = { Text(tr("确定删除「%s」及其横竖屏基准吗？此操作不可恢复。", "Delete \"%s\" and its landscape/portrait baselines? This cannot be undone.", target.name)) },
            confirmButton = {
                TextButton(onClick = {
                    store.deleteProfile(target.id)
                    if (activeId == target.id) {
                        val next = store.listProfiles().firstOrNull()
                        repo.setActiveProfile(next?.id ?: -1L)
                    }
                    deleteTarget = null
                    refresh++
                }) { Text(tr("删除", "Delete")) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text(tr("取消", "Cancel")) }
            },
        )
    }
}

@Composable
private fun BaselineLine(label: String, b: Baseline?) {
    Column(modifier = Modifier.padding(vertical = 3.dp)) {
        if (b == null) {
            Text(tr("%s基准：未录入", "%s baseline: not set", label), color = Color(0xFFFBBF24), fontSize = 13.sp)
        } else {
            Text(
                tr(
                    "%s基准：视距 %.1f%% · 歪头 %+.1f° · 俯仰 %+.1f° · 转头 %+.1f° · 位置 (%.1f%%, %.1f%%)",
                    "%s baseline: distance %.1f%% · tilt %+.1f° · pitch %+.1f° · yaw %+.1f° · pos (%.1f%%, %.1f%%)",
                    label, b.ratio * 100f, b.rollDeg, b.pitchDeg, b.yawDeg,
                    b.centerXRatio * 100f, b.centerYRatio * 100f,
                ),
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 13.sp,
            )
            Text(
                tr("录入于 %s", "Enrolled %s", SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(b.enrolledAtWall))),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 11.sp,
            )
        }
    }
}