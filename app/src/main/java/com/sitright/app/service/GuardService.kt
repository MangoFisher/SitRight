package com.sitright.app.service

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.os.PowerManager
import android.os.SystemClock
import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.sitright.app.MainActivity
import com.sitright.app.R
import com.sitright.app.tr
import com.sitright.app.data.PinManager
import com.sitright.app.data.ProfileStore
import com.sitright.app.data.RecordsRepository
import com.sitright.app.data.SettingsRepository
import com.sitright.app.detection.ChildDefaultBaseline
import com.sitright.app.detection.FaceAnalyzer
import com.sitright.app.detection.MetricSmoother
import com.sitright.app.detection.ViolationEvaluator
import com.sitright.app.engine.GuardEngine
import com.sitright.app.engine.TickInput
import com.sitright.app.engine.TickOutput
import com.sitright.app.model.EngineMode
import com.sitright.app.model.FaceMetrics
import com.sitright.app.model.FaceSample
import com.sitright.app.model.GuardConfig
import com.sitright.app.model.OverlayKind
import com.sitright.app.model.PersistedState
import com.sitright.app.model.RecordEvent
import com.sitright.app.model.RecordType
import com.sitright.app.overlay.OverlayController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference

/**
 * 常驻前台服务（camera 类型）：
 *  - 250ms tick：识别前台应用 → 驱动 GuardEngine 状态机
 *  - 按需绑定/解绑前置摄像头做 ML Kit 人脸分析
 *  - 显示悬浮窗遮罩 / 横幅，处理家长加时与解锁
 *  - 时长落盘、记录写入、通知栏状态更新
 */
class GuardService : LifecycleService() {

    private lateinit var settings: SettingsRepository
    private lateinit var pinManager: PinManager
    private lateinit var records: RecordsRepository
    private lateinit var profiles: ProfileStore
    private lateinit var overlay: OverlayController
    private lateinit var appMonitor: ForegroundAppMonitor
    private lateinit var engine: GuardEngine
    private lateinit var volumeController: MediaVolumeController
    private lateinit var voice: VoicePrompter
    private lateinit var powerManager: PowerManager
    private lateinit var keyguardManager: KeyguardManager
    private lateinit var notificationManager: NotificationManager

    private lateinit var cameraExecutor: ExecutorService
    private val latestSample = AtomicReference<FaceSample?>(null)
    // 3 帧中位数：既能压掉单帧抖动，又比 5 帧更快响应持续姿势变化（减少确认延迟）
    private val smoother = MetricSmoother(window = 3)

    private var cameraProvider: ProcessCameraProvider? = null
    private var boundAnalysis: ImageAnalysis? = null
    private var analyzer: FaceAnalyzer? = null
    private var cameraBound = false
    private var cameraBinding = false
    private var cameraError: String? = null

    private var tickerJob: Job? = null
    private var lastPersistElapsed = 0L
    private var lastSaved: PersistedState? = null
    private var lastNotificationText = ""
    private var lastNotificationAt = 0L
    private var lastMode: EngineMode = EngineMode.IDLE

    private val serviceScope = kotlinx.coroutines.CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        settings = SettingsRepository.get(this)
        pinManager = PinManager.get(this)
        records = RecordsRepository.get(this)
        profiles = ProfileStore.get(this)
        powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        appMonitor = ForegroundAppMonitor(this)
        volumeController = MediaVolumeController(this)
        overlay = OverlayController(this, pinManager, object : OverlayController.Listener {
            override fun onAddTime(minutes: Int) {
                engine.addExtraTime(minutes)
                persistState(force = true)
                records.insert(RecordEvent(RecordType.ADD_TIME, null, "+${minutes}min"))
                settings.publishUsedMs(engine.snapshot().usedMsToday)
                overlay.showOverlay(com.sitright.app.model.OverlaySpec(OverlayKind.NONE))
                volumeController.setMuted(false)
                updateNotification(force = true)
                if (settings.currentConfig().voiceEnabled) voice.speak(tr("已加时%d分钟", "%d minutes added", minutes))
            }

            override fun onUnlockToday() {
                engine.unlockToday()
                persistState(force = true)
                records.insert(RecordEvent(RecordType.UNLOCK_TODAY))
                overlay.showOverlay(com.sitright.app.model.OverlaySpec(OverlayKind.NONE))
                volumeController.setMuted(false)
                updateNotification(force = true)
                if (settings.currentConfig().voiceEnabled) voice.speak(tr("已解除今日限制", "Today's limit unlocked"))
            }
        })
        engine = GuardEngine(settings.loadEngineState())
        lastSaved = engine.snapshot()
        cameraExecutor = Executors.newSingleThreadExecutor()
        voice = VoicePrompter(this, volumeController)
        voice.init()

        createChannel()
        startForegroundSafely(buildNotification(tr("正在启动守护…", "Starting guarding…")))

        _running.value = true
        tickerJob = serviceScope.launch {
            while (isActive) {
                try {
                    tick()
                } catch (t: Throwable) {
                    // 单次 tick 失败不应导致服务崩溃
                    cameraError = tr("守护异常：%s", "Guard error: %s", t.javaClass.simpleName)
                }
                delay(TICK_INTERVAL_MS)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_RESET_COUNT -> {
                engine.resetSessionCount()
                persistState(force = true)
                records.insert(RecordEvent(RecordType.RESET_COUNT))
                updateNotification(force = true)
            }
            ACTION_RESET_USED_TIME -> {
                engine.resetTodayUsedTime()
                persistState(force = true)
                records.insert(RecordEvent(RecordType.RESET_USED_TIME))
                settings.publishUsedMs(0L)
                overlay.showOverlay(com.sitright.app.model.OverlaySpec(OverlayKind.NONE))
                volumeController.setMuted(false)
                updateNotification(force = true)
            }
            ACTION_RELOAD_STATE -> {
                // 家长在界面中调整配置后无需特殊处理：每次 tick 都会读取最新配置
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        tickerJob?.cancel()
        serviceScope.cancel()
        if (settings.guardEnabled.value) {
            // 被系统销毁：尽量保存当前进度
            runCatching { persistState(force = true) }
        }
        overlay.removeAll()
        unbindCamera()
        voice.shutdown()
        volumeController.setMuted(false)
        cameraExecutor.shutdown()
        _running.value = false
        super.onDestroy()
    }

    // ---------- 核心 tick ----------

    private fun tick() {
        val nowElapsed = SystemClock.elapsedRealtime()
        val nowWall = System.currentTimeMillis()
        val cfg = settings.currentConfig()
        val guardEnabled = settings.guardEnabled.value

        if (!guardEnabled) {
            overlay.showOverlay(com.sitright.app.model.OverlaySpec(OverlayKind.NONE))
            volumeController.setMuted(false)
            unbindCamera()
            persistState(force = true)
            stopSelf()
            return
        }

        val screenOn = powerManager.isInteractive
        val locked = keyguardManager.isKeyguardLocked
        val fgPkg = appMonitor.foregroundPackage(nowWall)
        val isManagedPkg = fgPkg != null && fgPkg != packageName && fgPkg in cfg.managedPackages
        val inManaged = screenOn && !locked && isManagedPkg

        val sample = latestSample.get()
        val fresh = cameraBound && sample != null && nowElapsed - sample.timestampElapsed <= FACE_STALE_MS
        val hasFace = fresh && sample!!.metrics.ratio > 0f
        val assessment = if (hasFace) {
            val orientation = orientationKey()
            val activeProfileId = settings.activeProfileId.value
            // 个人基准优先；未选择档案 / 当前方向未录入时使用儿童默认兜底。
            val baseline = profiles.getBaseline(activeProfileId, orientation)
                ?: ChildDefaultBaseline.forOrientation(orientation)
            ViolationEvaluator.assessDetailed(sample!!.metrics, cfg, baseline)
        } else {
            null
        }

        val out = engine.tick(
            TickInput(
                nowElapsed = nowElapsed,
                nowWall = nowWall,
                todayKey = todayKey(nowWall),
                guardEnabled = true,
                inManaged = inManaged,
                violation = assessment?.type,
                violationDetail = assessment?.detail,
                hasFace = hasFace,
                config = cfg,
            )
        )
        handleOutput(out, cfg, nowElapsed)
    }

    private fun handleOutput(out: TickOutput, cfg: GuardConfig, nowElapsed: Long) {
        // 悬浮窗
        overlay.showOverlay(out.overlay)
        // 时长锁全屏遮罩显示期间静音媒体流，遮罩消失（加时 / 解锁 / 离开受管应用 / 熄屏）立即恢复
        volumeController.setMuted(out.overlay.kind == OverlayKind.TIME_LOCK)
        out.banner?.let { overlay.showBanner(it) }

        // 摄像头按需绑定
        if (out.cameraNeeded) {
            if (!cameraBound && !cameraBinding && hasCameraPermission()) bindCamera()
        } else {
            if (cameraBound || cameraBinding) unbindCamera()
        }

        // 记录
        for (e in out.events) {
            records.insert(e)
        }

        // 语音提醒
        speakForEvents(out.events, cfg)

        // 状态落盘
        settings.publishUsedMs(out.usedMsToday)
        persistState(force = false, nowElapsed = nowElapsed)

        // 通知
        if (out.mode != lastMode) {
            lastMode = out.mode
            updateNotification(force = true, out = out)
        } else {
            updateNotification(force = false, out = out, nowElapsed = nowElapsed)
        }
    }

    // ---------- 语音 ----------

    private fun speakForEvents(events: List<RecordEvent>, cfg: GuardConfig) {
        if (!cfg.voiceEnabled) return
        for (e in events) {
            when (e.type) {
                RecordType.REMINDER -> voice.speak(e.violation?.label ?: tr("坐姿不对哦", "Please sit up straight"))
                RecordType.FORCED_REST_START -> voice.speak(tr("已经提醒%d次了，先休息一下，看看远处吧", "Reminded %d times. Time to rest and look into the distance", cfg.reminderLimit))
                RecordType.TIME_LOCKED -> voice.speak(tr("今天的观看时间用完了，请找家长解锁", "Today's screen time is used up. Please ask a parent to unlock"))
                RecordType.EXPIRY_WARNING -> voice.speak(tr("观看时间还剩%s分钟", "%s minutes of watch time left", e.note ?: ""))
                else -> Unit
            }
        }
    }

    // ---------- 持久化 ----------

    private fun persistState(force: Boolean, nowElapsed: Long = SystemClock.elapsedRealtime()) {
        val snap = engine.snapshot()
        val saved = lastSaved
        if (snap == saved) return
        val structuralChange = saved == null ||
            snap.dayKey != saved.dayKey ||
            snap.extraMsToday != saved.extraMsToday ||
            snap.dailyUnlocked != saved.dailyUnlocked ||
            snap.forcedRestEndWall != saved.forcedRestEndWall ||
            snap.sessionCount != saved.sessionCount
        if (force || structuralChange || nowElapsed - lastPersistElapsed >= PERSIST_INTERVAL_MS) {
            settings.saveEngineState(snap)
            lastSaved = snap
            lastPersistElapsed = nowElapsed
        }
    }

    // ---------- 摄像头 ----------

    private fun hasCameraPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, android.Manifest.permission.CAMERA) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED

    private fun bindCamera() {
        cameraBinding = true
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                val provider = future.get()
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .setTargetResolution(Size(640, 480))
                    .build()
                val a = FaceAnalyzer(this@GuardService) { metrics, ts ->
                    if (metrics == null || metrics.faceCount <= 0 || metrics.ratio <= 0f) {
                        smoother.reset()
                        latestSample.set(FaceSample(FaceMetrics.NONE, ts))
                    } else {
                        latestSample.set(FaceSample(smoother.add(metrics, ts), ts))
                    }
                }
                analysis.setAnalyzer(cameraExecutor, a)
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, analysis)
                cameraProvider = provider
                boundAnalysis = analysis
                analyzer = a
                cameraBound = true
                cameraBinding = false
                cameraError = null
            } catch (t: Throwable) {
                cameraBinding = false
                cameraBound = false
                analyzer?.close()
                analyzer = null
                cameraError = tr("摄像头不可用", "Camera unavailable")
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun unbindCamera() {
        cameraBinding = false
        cameraBound = false
        runCatching { boundAnalysis?.let { cameraProvider?.unbind(it) } }
        runCatching { analyzer?.close() }
        boundAnalysis = null
        analyzer = null
        latestSample.set(null)
    }

    private fun orientationKey(): String =
        if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) "landscape" else "portrait"

    // ---------- 通知 ----------

    private fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            tr("守护状态", "Guard status"),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = tr("SitRight 后台守护运行状态", "SitRight background guard status")
            setShowBadge(false)
        }
        notificationManager.createNotificationChannel(channel)
    }

    private fun startForegroundSafely(notification: Notification) {
        try {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA)
        } catch (_: Throwable) {
            try {
                startForeground(NOTIF_ID, notification)
            } catch (_: Throwable) {
                // 极端情况下无法进入前台，停止服务避免崩溃
                stopSelf()
            }
        }
    }

    private fun updateNotification(force: Boolean, out: TickOutput? = null, nowElapsed: Long = SystemClock.elapsedRealtime()) {
        if (!force && nowElapsed - lastNotificationAt < NOTIFICATION_INTERVAL_MS) return
        val text = when {
            cameraError != null -> cameraError!!
            out?.mode == EngineMode.TIME_LOCK -> tr("今日观看时间已用完，等待家长解锁", "Today's watch time is used up; waiting for parent to unlock")
            out?.mode == EngineMode.FORCED_REST -> tr("强制休息中", "Forced rest in progress")
            out?.remainingMsToday != null -> {
                val remainingMin = (out.remainingMsToday + 59_999L) / 60_000L
                val usedMin = out.usedMsToday / 60_000L
                tr("今日剩余 %d 分钟 · 已观看 %d 分钟", "%d min left today · %d min watched", remainingMin, usedMin)
            }
            out != null -> tr("已观看 %d 分钟", "%d min watched", out.usedMsToday / 60_000L)
            else -> null
        }
        if (!force && text != null && text == lastNotificationText) return
        lastNotificationAt = nowElapsed
        lastNotificationText = text ?: ""
        try {
            notificationManager.notify(NOTIF_ID, buildNotification(text ?: lastNotificationText))
        } catch (_: Throwable) {
            // Android 13+ 无通知权限时 notify 无效，但 startForeground 仍可显示基础通知
        }
    }

    private fun buildNotification(text: String): Notification {
        val pi = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle(tr("SitRight 正在守护", "SitRight is guarding"))
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(pi)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "guard_status"
        private const val NOTIF_ID = 1001
        private const val TICK_INTERVAL_MS = 250L
        private const val FACE_STALE_MS = 1_500L
        private const val PERSIST_INTERVAL_MS = 10_000L
        private const val NOTIFICATION_INTERVAL_MS = 2_000L

        private val _running = MutableStateFlow(false)
        val running: StateFlow<Boolean> = _running.asStateFlow()

        fun start(context: Context) {
            val intent = Intent(context.applicationContext, GuardService::class.java)
            ContextCompat.startForegroundService(context.applicationContext, intent)
        }

        fun stop(context: Context) {
            context.applicationContext.stopService(Intent(context.applicationContext, GuardService::class.java))
        }

        const val ACTION_RESET_COUNT = "com.sitright.app.action.RESET_COUNT"
        const val ACTION_RESET_USED_TIME = "com.sitright.app.action.RESET_USED_TIME"
        const val ACTION_RELOAD_STATE = "com.sitright.app.action.RELOAD_STATE"

        /** 重置提醒次数（服务未运行时无操作，由界面提示）。 */
        fun resetCount(context: Context): Boolean {
            if (!_running.value) return false
            val intent = Intent(context.applicationContext, GuardService::class.java).setAction(ACTION_RESET_COUNT)
            context.applicationContext.startService(intent)
            return true
        }

        /** 重置今日已观看时长；服务运行中交给引擎处理，未运行则由界面清持久化值。 */
        fun resetTodayUsedTime(context: Context): Boolean {
            if (!_running.value) return false
            val intent = Intent(context.applicationContext, GuardService::class.java).setAction(ACTION_RESET_USED_TIME)
            context.applicationContext.startService(intent)
            return true
        }

        fun todayKey(nowWall: Long = System.currentTimeMillis()): String =
            SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowWall))
    }
}