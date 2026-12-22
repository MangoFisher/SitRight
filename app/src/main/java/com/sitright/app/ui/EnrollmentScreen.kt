package com.sitright.app.ui

import android.content.res.Configuration
import android.os.SystemClock
import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size as GeometrySize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.sitright.app.data.ProfileStore
import com.sitright.app.detection.EnrollmentGate
import com.sitright.app.detection.FaceAnalyzer
import com.sitright.app.detection.GateIssue
import com.sitright.app.model.Baseline
import com.sitright.app.model.FaceMetrics
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.min

private val GuideGreen = Color(0xFF4ADE80)
private val GuideAmber = Color(0xFFFBBF24)
private val GuideRed = Color(0xFFF87171)

/**
 * 孩子基准录入页：取景框引导 + 10 秒保持采集 + 稳定性校验，按当前屏幕方向保存到该孩子档案。
 * 宽屏横屏采用左右两栏（左取景、右状态与操作），竖屏单列；状态直接叠加在预览底部。
 */
@Composable
fun EnrollmentScreen(profileId: Long, profileName: String, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val configuration = LocalConfiguration.current
    val orientationKey = if (configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) "landscape" else "portrait"
    val orientationLabel = if (orientationKey == "landscape") "横屏" else "竖屏"
    val store = remember { ProfileStore.get(ctx) }
    var savedTick by remember { mutableIntStateOf(0) }
    val existing = remember(orientationKey, savedTick) { store.getBaseline(profileId, orientationKey) }

    ScreenScaffold(title = "录入基准 · $profileName", onBack = onBack) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 紧凑说明：方向标签 + 已有基准状态 + 一行动作提示
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                InfoChip("当前方向：$orientationLabel", MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurface)
                if (existing != null) {
                    InfoChip("已有基准，重新录入将覆盖", Color(0xFF143524), GuideGreen)
                } else {
                    InfoChip("尚未录入基准", Color(0xFF3A2E12), GuideAmber)
                }
            }
            Text(
                "家长先帮孩子摆好姿势：坐在约 45 厘米处，把脸放进取景框并对齐，保持不动 10 秒。" +
                    if (existing != null) "（上次录入：${formatDate(existing.enrolledAtWall)}）" else "",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp,
            )

            key(orientationKey) {
                EnrollmentCamera(
                    profileId = profileId,
                    orientationKey = orientationKey,
                    lifecycleOwner = LocalLifecycleOwner.current,
                    onSaved = { savedTick++ },
                    onBack = onBack,
                )
            }
        }
    }
}

@Composable
private fun InfoChip(text: String, bg: Color, fg: Color) {
    Surface(shape = RoundedCornerShape(50), color = bg) {
        Text(
            text,
            color = fg,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
        )
    }
}

@Composable
private fun EnrollmentCamera(
    profileId: Long,
    orientationKey: String,
    lifecycleOwner: androidx.lifecycle.LifecycleOwner,
    onSaved: () -> Unit,
    onBack: () -> Unit,
) {
    val ctx = LocalContext.current
    val store = remember { ProfileStore.get(ctx) }
    val previewView = remember { PreviewView(ctx).apply { scaleType = PreviewView.ScaleType.FIT_CENTER } }

    // 实时状态
    var live by remember { mutableStateOf<FaceMetrics?>(null) }
    var issue by remember { mutableStateOf<GateIssue?>(GateIssue.NO_FACE) }
    var hint by remember { mutableStateOf<String?>(null) }
    var accumulatedMs by remember { mutableLongStateOf(0L) }
    var saved by remember { mutableStateOf<Baseline?>(null) }

    // 回调里高频读写、不需要触发重组的临时变量
    val samples = remember { ArrayList<FaceMetrics>() }
    val rec = remember { RecorderState() }

    var cameraError by remember { mutableStateOf<String?>(null) }

    DisposableEffect(orientationKey, lifecycleOwner) {
        var disposed = false
        var provider: ProcessCameraProvider? = null
        var analysisUseCase: ImageAnalysis? = null
        var previewUseCase: Preview? = null
        var analyzer: FaceAnalyzer? = null
        val analysisExecutor = Executors.newSingleThreadExecutor()
        val mainExecutor = ContextCompat.getMainExecutor(ctx)
        val future = ProcessCameraProvider.getInstance(ctx)

        fun resetRecorder(message: String?) {
            accumulatedMs = 0L
            samples.clear()
            rec.lastAcceptedAt = 0L
            rec.pausedAt = 0L
            if (message != null) hint = message
        }

        fun finalize() {
            val baseline = EnrollmentGate.summarize(samples, EnrollmentGate.HOLD_MS / 1000f, System.currentTimeMillis())
            val unstable = EnrollmentGate.stabilityIssue(baseline, samples.size)
            if (unstable != null) {
                resetRecorder("$unstable，已清零，请重新保持 10 秒")
                return
            }
            store.saveBaseline(profileId, orientationKey, baseline)
            saved = baseline
            hint = null
            onSaved()
        }

        future.addListener({
            if (disposed) return@addListener
            try {
                val p = future.get()
                provider = p
                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(previewView.surfaceProvider)
                }
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .setTargetResolution(Size(640, 480))
                    .build()
                val a = FaceAnalyzer(ctx) { metrics, _ ->
                    if (disposed) return@FaceAnalyzer
                    if (saved != null) return@FaceAnalyzer
                    val now = SystemClock.elapsedRealtime()
                    if (metrics == null || metrics.faceCount <= 0 || metrics.ratio <= 0f) {
                        live = null
                        issue = GateIssue.NO_FACE
                        if (accumulatedMs > 0L || samples.isNotEmpty()) {
                            if (rec.pausedAt == 0L) rec.pausedAt = now
                        }
                        rec.lastAcceptedAt = 0L
                        if (rec.pausedAt != 0L && now - rec.pausedAt > EnrollmentGate.MAX_PAUSE_GAP_MS &&
                            (accumulatedMs > 0L || samples.isNotEmpty())
                        ) {
                            resetRecorder("姿势中断超过 1 秒，已清零重新计时")
                        }
                        return@FaceAnalyzer
                    }
                    live = metrics
                    val gate = EnrollmentGate.check(metrics, orientationKey)
                    issue = gate
                    if (gate != null) {
                        if (rec.pausedAt == 0L) rec.pausedAt = now
                        rec.lastAcceptedAt = 0L
                        if (accumulatedMs > 0L && now - rec.pausedAt > EnrollmentGate.MAX_PAUSE_GAP_MS) {
                            resetRecorder("姿势变化超过 1 秒，已清零重新计时")
                        }
                        return@FaceAnalyzer
                    }
                    // 本帧合格
                    if (rec.pausedAt != 0L) {
                        val gap = now - rec.pausedAt
                        rec.pausedAt = 0L
                        if (gap > EnrollmentGate.MAX_PAUSE_GAP_MS && accumulatedMs > 0L) {
                            resetRecorder("姿势变化超过 1 秒，已清零重新计时")
                        }
                    }
                    if (rec.lastAcceptedAt != 0L) {
                        val dt = now - rec.lastAcceptedAt
                        if (dt in 0L..450L) accumulatedMs += dt
                    }
                    rec.lastAcceptedAt = now
                    hint = null
                    samples.add(metrics)
                    if (accumulatedMs >= EnrollmentGate.HOLD_MS) {
                        finalize()
                    }
                }
                analyzer = a
                analysis.setAnalyzer(analysisExecutor, a)
                p.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_FRONT_CAMERA,
                    preview,
                    analysis,
                )
                previewUseCase = preview
                analysisUseCase = analysis
            } catch (t: Throwable) {
                cameraError = "无法打开前置摄像头：${t.javaClass.simpleName}"
            }
        }, mainExecutor)

        onDispose {
            disposed = true
            runCatching { analysisUseCase?.let { provider?.unbind(it) } }
            runCatching { previewUseCase?.let { provider?.unbind(it) } }
            runCatching { analyzer?.close() }
            analysisExecutor.shutdown()
        }
    }

    val savedBaseline = saved
    val passed = issue == null && savedBaseline == null
    val progress = (accumulatedMs.toFloat() / EnrollmentGate.HOLD_MS).coerceIn(0f, 1f)
    val haveFace = live != null

    // 预览底部胶囊状态
    val pillText = when {
        cameraError != null -> cameraError!!
        savedBaseline != null -> "✓ 录入完成"
        passed -> "很好，保持不动  ${"%.1f".format(accumulatedMs / 1000f)} / ${EnrollmentGate.HOLD_MS / 1000} s"
        else -> issue?.message ?: ""
    }
    val pillColor = when {
        cameraError != null -> GuideRed
        savedBaseline != null || passed -> GuideGreen
        haveFace -> GuideAmber
        else -> Color(0xFFCBD5E1)
    }

    val previewModifier = Modifier
        .fillMaxWidth()
        .aspectRatio(if (orientationKey == "portrait") 3f / 4f else 4f / 3f)
        .clip(RoundedCornerShape(16.dp))
        .background(Color.Black)

    val previewContent: @Composable () -> Unit = {
        Box(modifier = previewModifier) {
            AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
            Canvas(modifier = Modifier.fillMaxSize()) {
                val boxW = size.width
                val boxH = size.height
                val frameAspect = if (orientationKey == "portrait") 3f / 4f else 4f / 3f
                var cw = boxW
                var ch = cw / frameAspect
                if (ch > boxH) {
                    ch = boxH
                    cw = ch * frameAspect
                }
                val cLeft = (boxW - cw) / 2f
                val cTop = (boxH - ch) / 2f

                val target = EnrollmentGate.targetRatio(orientationKey)
                val gw = cw * target
                val gh = gw * EnrollmentGate.GUIDE_HEIGHT_FACTOR
                val gcx = cLeft + cw * EnrollmentGate.guideCenterX(orientationKey)
                val gcy = cTop + ch * EnrollmentGate.guideCenterY(orientationKey)
                val left = gcx - gw / 2f
                val top = gcy - gh / 2f
                val right = gcx + gw / 2f
                val bottom = gcy + gh / 2f
                val rc = min(gw, gh) * 0.24f

                // 框外轻压暗
                val scrim = Color.Black.copy(alpha = 0.25f)
                drawRect(scrim, Offset(0f, 0f), GeometrySize(boxW, top.coerceAtLeast(0f)))
                drawRect(scrim, Offset(0f, bottom), GeometrySize(boxW, (boxH - bottom).coerceAtLeast(0f)))
                drawRect(scrim, Offset(0f, top), GeometrySize(left.coerceAtLeast(0f), gh))
                drawRect(scrim, Offset(right, top), GeometrySize((boxW - right).coerceAtLeast(0f), gh))

                val outlineColor = when {
                    savedBaseline != null || passed -> GuideGreen
                    haveFace -> GuideAmber
                    else -> Color.White
                }

                // 取景框：细线圆角矩形 + 四角加粗角标
                drawRoundRect(
                    color = outlineColor.copy(alpha = 0.4f),
                    topLeft = Offset(left, top),
                    size = GeometrySize(gw, gh),
                    cornerRadius = CornerRadius(rc, rc),
                    style = Stroke(width = 1.5.dp.toPx()),
                )
                val bracketWidth = 5.dp.toPx()
                val d = rc * 2f
                drawArc(outlineColor, 180f, 90f, false, Offset(left, top), GeometrySize(d, d), style = Stroke(bracketWidth, cap = StrokeCap.Round))
                drawArc(outlineColor, 270f, 90f, false, Offset(right - d, top), GeometrySize(d, d), style = Stroke(bracketWidth, cap = StrokeCap.Round))
                drawArc(outlineColor, 0f, 90f, false, Offset(right - d, bottom - d), GeometrySize(d, d), style = Stroke(bracketWidth, cap = StrokeCap.Round))
                drawArc(outlineColor, 90f, 90f, false, Offset(left, bottom - d), GeometrySize(d, d), style = Stroke(bracketWidth, cap = StrokeCap.Round))

                // 保持计时进度：沿取景框描边顺时针填充
                if (passed && progress > 0f) {
                    val path = Path().apply {
                        addRoundRect(RoundRect(Rect(left, top, right, bottom), CornerRadius(rc, rc)))
                    }
                    val pm = PathMeasure()
                    pm.setPath(path, false)
                    val dest = Path()
                    pm.getSegment(0f, pm.length * progress, dest, true)
                    drawPath(dest, GuideGreen, style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round))
                }

                // 眼睛水平参考线（虚线）
                if (savedBaseline == null) {
                    val dash = 9.dp.toPx()
                    val gap = 7.dp.toPx()
                    var x = left + rc + 6.dp.toPx()
                    val endX = right - rc - 6.dp.toPx()
                    val lineColor = outlineColor.copy(alpha = 0.45f)
                    while (x < endX) {
                        drawLine(lineColor, Offset(x, gcy), Offset(min(x + dash, endX), gcy), strokeWidth = 1.5.dp.toPx(), cap = StrokeCap.Round)
                        x += dash + gap
                    }
                }

                // 当前检出人脸中心：小十字 + 小圆点（前置预览为镜像，横坐标取反）
                val m = live
                if (m != null && savedBaseline == null && !passed) {
                    val fx = cLeft + cw * (1f - m.centerXRatio)
                    val fy = cTop + ch * m.centerYRatio
                    val markerColor = GuideAmber
                    val r = 5.dp.toPx()
                    drawCircle(markerColor, radius = 3.dp.toPx(), center = Offset(fx, fy))
                    drawLine(markerColor, Offset(fx - r, fy), Offset(fx - r * 0.35f, fy), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                    drawLine(markerColor, Offset(fx + r * 0.35f, fy), Offset(fx + r, fy), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                    drawLine(markerColor, Offset(fx, fy - r), Offset(fx, fy - r * 0.35f), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                    drawLine(markerColor, Offset(fx, fy + r * 0.35f), Offset(fx, fy + r), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                }
            }
            // 底部状态胶囊
            if (pillText.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = Color(0xCC0E1116),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(pillColor),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(pillText, color = Color(0xFFF1F5F9), fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }

    val step = when {
        savedBaseline != null -> 2
        passed -> 1
        else -> 0
    }

    val stepsRow: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StepChip(1, "对齐", active = step == 0, done = step > 0)
            Text("›", color = MaterialTheme.colorScheme.outline, fontSize = 16.sp)
            StepChip(2, "保持 10 秒", active = step == 1, done = step > 1)
            Text("›", color = MaterialTheme.colorScheme.outline, fontSize = 16.sp)
            StepChip(3, "完成", active = step == 2, done = false)
        }
    }

    val statusPanel: @Composable () -> Unit = {
        val title = when {
            cameraError != null -> "摄像头不可用"
            savedBaseline != null -> "基准已保存"
            passed -> "已对准，保持不动"
            haveFace -> "请按提示微调"
            else -> "等待人脸进入画面"
        }
        val titleColor = when {
            cameraError != null -> GuideRed
            savedBaseline != null || passed -> GuideGreen
            else -> MaterialTheme.colorScheme.onSurface
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, color = titleColor, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            if (savedBaseline == null && cameraError == null) {
                if (passed) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.weight(1f).height(8.dp),
                            color = GuideGreen,
                            trackColor = Color(0xFF23303D),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "${"%.1f".format(accumulatedMs / 1000f)} / ${EnrollmentGate.HOLD_MS / 1000} s",
                            color = GuideGreen,
                            fontSize = 14.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                } else {
                    Text(
                        "· 脸部完整放进取景框，大小贴近框的宽度\n· 眼睛对齐中间的水平虚线\n· 画面里只能有一个人，保持 10 秒不乱动",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                    )
                }
            }
            hint?.let {
                Text(it, color = GuideAmber, fontSize = 13.sp)
            }
        }
    }

    val summaryCard: @Composable () -> Unit = {
        val b = savedBaseline
        val label = if (orientationKey == "landscape") "横屏" else "竖屏"
        if (b != null) Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF12251B))) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    String.format(Locale.US, "视距基准 %.1f%%", b.ratio * 100f),
                    color = GuideGreen,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 20.sp,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    String.format(
                        Locale.US,
                        "%s · 歪头 %+.1f° · 俯仰 %+.1f° · 转头 %+.1f°\n位置 (%.1f%%, %.1f%%) · 晃动：距离 %.2f%%，角度 ≤%.1f°",
                        label, b.rollDeg, b.pitchDeg, b.yawDeg,
                        b.centerXRatio * 100f, b.centerYRatio * 100f,
                        b.ratioMad * 100f, maxOf(b.rollMad, b.pitchMad, b.yawMad),
                    ),
                    color = Color(0xFFD1FAE5),
                    fontSize = 13.sp,
                    fontFamily = FontFamily.Monospace,
                    lineHeight = 20.sp,
                )
            }
        }
    }

    val actionButtons: @Composable () -> Unit = {
        if (savedBaseline != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = {
                        saved = null
                        accumulatedMs = 0L
                        samples.clear()
                        rec.lastAcceptedAt = 0L
                        rec.pausedAt = 0L
                        hint = null
                        issue = null
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("重新录入") }
                Button(onClick = onBack, modifier = Modifier.weight(1f)) { Text("完成并返回") }
            }
        } else {
            OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("返回") }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val wide = maxWidth >= 680.dp && orientationKey == "landscape"
        if (wide) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Box(modifier = Modifier.weight(1.15f)) {
                    previewContent()
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    stepsRow()
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            statusPanel()
                        }
                    }
                    if (savedBaseline != null) {
                        summaryCard()
                    }
                    actionButtons()
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                previewContent()
                stepsRow()
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        statusPanel()
                    }
                }
                if (savedBaseline != null) {
                    summaryCard()
                }
                actionButtons()
            }
        }
    }
}

@Composable
private fun StepChip(number: Int, label: String, active: Boolean, done: Boolean) {
    val bg = when {
        done || active -> GuideGreen
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val fg = when {
        done || active -> Color(0xFF06210F)
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(shape = RoundedCornerShape(50), color = bg) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
        ) {
            Text(if (done) "✓" else "$number", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = fg)
            Spacer(Modifier.width(4.dp))
            Text(label, fontSize = 12.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal, color = fg)
        }
    }
}

private class RecorderState {
    var lastAcceptedAt: Long = 0L
    var pausedAt: Long = 0L
}

private fun formatDate(ts: Long): String =
    if (ts <= 0L) "未知时间" else SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(ts))