package com.sitright.app.engine

import com.sitright.app.tr

import com.sitright.app.model.EngineMode
import com.sitright.app.model.GuardConfig
import com.sitright.app.model.OverlayKind
import com.sitright.app.model.OverlaySpec
import com.sitright.app.model.PersistedState
import com.sitright.app.model.RecordEvent
import com.sitright.app.model.RecordType
import com.sitright.app.model.ViolationType

/** 引擎每次 tick 的输入。时间均以调用方传入为准，便于单元测试。 */
data class TickInput(
    val nowElapsed: Long,
    val nowWall: Long,
    /** 本地日期，如 2026-12-21 */
    val todayKey: String,
    val guardEnabled: Boolean,
    /** 守护启用 && 受管应用在前台 && 亮屏 && 未锁屏 */
    val inManaged: Boolean,
    /** 当前帧判定出的违规；无人脸 / 无新帧时为 null */
    val violation: ViolationType?,
    /** 违规明细（如 "歪头+21.3°"），仅写入记录备注用于调参 */
    val violationDetail: String? = null,
    val hasFace: Boolean,
    val config: GuardConfig,
)

data class TickOutput(
    val mode: EngineMode,
    val overlay: OverlaySpec,
    val banner: String?,
    val cameraNeeded: Boolean,
    val inManaged: Boolean,
    val usedMsToday: Long,
    /** 当日剩余毫秒；未启用时长限制、已解除今日限制时为 null */
    val remainingMsToday: Long?,
    /** 持久化字段发生变化，调用方应尽快落盘 */
    val persistDirty: Boolean,
    val events: List<RecordEvent>,
)

/**
 * 守护状态机（纯逻辑、无 Android 依赖）：
 *  - 时长累计、到期前提示、每日时长锁
 *  - 违规连续确认、软提醒、冷却、强制休息
 *  - 离开受管应用 / 重新进入的会话计数规则
 */
class GuardEngine(persisted: PersistedState) {

    // ---- 持久化字段 ----
    private var dayKey: String = persisted.dayKey
    private var usedMsToday: Long = persisted.usedMsToday
    private var extraMsToday: Long = persisted.extraMsToday
    private var dailyUnlocked: Boolean = persisted.dailyUnlocked
    private var forcedRestEndWall: Long = persisted.forcedRestEndWall
    private var sessionCount: Int = persisted.sessionCount

    // ---- 进程内瞬态 ----
    private var mode: EngineMode = EngineMode.IDLE
    private var candidateType: ViolationType? = null
    private var candidateSince: Long = 0L
    private var softType: ViolationType? = null
    private var recoverySince: Long? = null
    private var lastReminderAt: Long = NEVER
    private var lastTickElapsed: Long = 0L
    private var hasLastTick: Boolean = false
    private var pauseSinceElapsed: Long? = null
    /** 本次进程内启动的强制休息结束时刻（elapsedRealtime）；进程重启后为 null，回退用墙钟。 */
    private var forcedRestEndElapsed: Long? = null
    private var warned1: Boolean = false
    private var wasInManaged: Boolean = false
    private var noFaceSince: Long? = null
    private var noFaceLogged: Boolean = false

    fun snapshot(): PersistedState = PersistedState(
        dayKey = dayKey,
        usedMsToday = usedMsToday,
        extraMsToday = extraMsToday,
        dailyUnlocked = dailyUnlocked,
        forcedRestEndWall = forcedRestEndWall,
        sessionCount = sessionCount,
    )

    fun currentMode(): EngineMode = mode

    /**
     * 家长加时：在“每日上限”之外累加额外的可用时长，下一 tick 自动解除时长锁。
     * 不能用“减去已用时长”的写法——那样加时会被上限截断（如上限 15 分钟时加 30 分钟只能多看 15 分钟）。
     */
    fun addExtraTime(minutes: Int) {
        if (minutes <= 0) return
        extraMsToday += minutes * 60_000L
        warned1 = false // 新截止时间临近时重新触发“还剩 1 分钟”提示
    }

    /** 家长解除今日限制：今日剩余时间内不再锁。 */
    fun unlockToday() {
        dailyUnlocked = true
    }

    /** 家长重置提醒次数。 */
    fun resetSessionCount() {
        sessionCount = 0
    }

    /**
     * 家长显式重置今日已观看时长：清零已用时长与当日加时额度，并恢复今日时长限制
     * （此前点过“解除今日限制”的 dailyUnlocked 也一并复位，否则今天剩余时间不会再触发时长锁）。
     * 不影响提醒次数、强制休息与记录。
     */
    fun resetTodayUsedTime() {
        usedMsToday = 0L
        extraMsToday = 0L
        dailyUnlocked = false
        warned1 = false
        if (mode == EngineMode.TIME_LOCK) mode = EngineMode.MONITORING
    }

    /** 当日生效上限 = 每日上限 + 当日已加时。 */
    private fun effectiveLimitMs(cfg: GuardConfig): Long = cfg.dailyLimitMs + extraMsToday

    fun tick(input: TickInput): TickOutput {
        val cfg = input.config
        val events = ArrayList<RecordEvent>(2)
        var dirty = false
        var banner: String? = null

        // 1. 跨天重置
        if (input.todayKey != dayKey) {
            dayKey = input.todayKey
            usedMsToday = 0L
            extraMsToday = 0L
            dailyUnlocked = false
            warned1 = false
            dirty = true
        }

        // 2. 守护关闭
        if (!input.guardEnabled) {
            mode = EngineMode.IDLE
            candidateType = null
            softType = null
            recoverySince = null
            pauseSinceElapsed = null
            wasInManaged = input.inManaged
            lastTickElapsed = input.nowElapsed
            hasLastTick = true
            noFaceSince = null
            noFaceLogged = false
            return TickOutput(
                mode = mode,
                overlay = OverlaySpec(OverlayKind.NONE),
                banner = null,
                cameraNeeded = false,
                inManaged = false,
                usedMsToday = usedMsToday,
                remainingMsToday = remainingToday(cfg),
                persistDirty = dirty,
                events = events,
            )
        }

        // 3. 强制休息是否结束
        if (forcedRestEndWall > 0L) {
            val endElapsed = forcedRestEndElapsed
            val done = if (endElapsed != null) input.nowElapsed >= endElapsed else input.nowWall >= forcedRestEndWall
            if (done) {
                forcedRestEndWall = 0L
                forcedRestEndElapsed = null
                sessionCount = 0
                candidateType = null
                softType = null
                recoverySince = null
                if (mode == EngineMode.FORCED_REST) mode = EngineMode.MONITORING
                dirty = true
                events += RecordEvent(RecordType.FORCED_REST_END, null, null, input.nowWall)
            }
        }
        val inRest = forcedRestEndWall > 0L

        val dt = if (hasLastTick) (input.nowElapsed - lastTickElapsed).coerceIn(0L, MAX_TICK_GAP_MS) else 0L
        lastTickElapsed = input.nowElapsed
        hasLastTick = true

        // 4. 不在受管应用（或熄屏 / 锁屏）
        if (!input.inManaged) {
            candidateType = null
            recoverySince = null
            noFaceSince = null
            noFaceLogged = false
            if (mode == EngineMode.REMINDING) {
                mode = EngineMode.MONITORING
                softType = null
            }
            if (wasInManaged) pauseSinceElapsed = input.nowElapsed
            wasInManaged = false
            return TickOutput(
                mode = mode,
                overlay = OverlaySpec(OverlayKind.NONE),
                banner = null,
                cameraNeeded = false,
                inManaged = false,
                usedMsToday = usedMsToday,
                remainingMsToday = remainingToday(cfg),
                persistDirty = dirty,
                events = events,
            )
        }

        // 重新进入受管应用
        if (!wasInManaged) {
            val pausedAt = pauseSinceElapsed
            if (pausedAt != null && input.nowElapsed - pausedAt > cfg.leaveResetMs && sessionCount != 0 && !inRest) {
                sessionCount = 0
                dirty = true
            }
            pauseSinceElapsed = null
            wasInManaged = true
            candidateType = null
            recoverySince = null
            noFaceSince = null
            noFaceLogged = false
        }

        val limitEnabled = cfg.dailyLimitEnabled && !dailyUnlocked

        // 5. 时长锁检查 / 解除
        if (mode == EngineMode.TIME_LOCK) {
            if (!limitEnabled || usedMsToday < effectiveLimitMs(cfg)) {
                mode = EngineMode.MONITORING
            } else {
                return TickOutput(
                    mode = EngineMode.TIME_LOCK,
                    overlay = OverlaySpec(OverlayKind.TIME_LOCK),
                    banner = null,
                    cameraNeeded = false,
                    inManaged = true,
                    usedMsToday = usedMsToday,
                    remainingMsToday = 0L,
                    persistDirty = dirty,
                    events = events,
                )
            }
        }

        // 6. 强制休息中：不计时、不开摄像头，只倒数
        if (inRest) {
            mode = EngineMode.FORCED_REST
            val remainingRest = forcedRestEndElapsed
                ?.let { (it - input.nowElapsed).coerceAtLeast(0L) }
                ?: (forcedRestEndWall - input.nowWall).coerceAtLeast(0L)
            return TickOutput(
                mode = EngineMode.FORCED_REST,
                overlay = OverlaySpec(OverlayKind.FORCED_REST, restRemainingMs = remainingRest),
                banner = null,
                cameraNeeded = false,
                inManaged = true,
                usedMsToday = usedMsToday,
                remainingMsToday = remainingToday(cfg),
                persistDirty = dirty,
                events = events,
            )
        }

        // 进入受管应用且未锁定 / 未在休息：空闲态切回监测态
        if (mode == EngineMode.IDLE) mode = EngineMode.MONITORING

        // 7. 累计观看时长（MONITORING / REMINDING）
        if (dt > 0L) {
            usedMsToday += dt
            dirty = true
        }

        // 无人脸记录（不计违规）
        if (!input.hasFace) {
            val since = noFaceSince
            if (since == null) {
                noFaceSince = input.nowElapsed
            } else if (!noFaceLogged && input.nowElapsed - since >= NO_FACE_LOG_MS) {
                noFaceLogged = true
                events += RecordEvent(RecordType.NO_FACE, null, null, input.nowWall)
            }
        } else {
            noFaceSince = null
            noFaceLogged = false
        }

        // 到期前提示与时长锁
        if (limitEnabled) {
            val remaining = effectiveLimitMs(cfg) - usedMsToday
            if (remaining <= 0L) {
                mode = EngineMode.TIME_LOCK
                softType = null
                recoverySince = null
                candidateType = null
                events += RecordEvent(RecordType.TIME_LOCKED, null, null, input.nowWall)
                return TickOutput(
                    mode = EngineMode.TIME_LOCK,
                    overlay = OverlaySpec(OverlayKind.TIME_LOCK),
                    banner = null,
                    cameraNeeded = false,
                    inManaged = true,
                    usedMsToday = usedMsToday,
                    remainingMsToday = 0L,
                    persistDirty = true,
                    events = events,
                )
            }
            if (cfg.expiryWarningEnabled && !warned1 && remaining <= WARN_1_MIN_MS) {
                warned1 = true
                banner = tr("还剩 1 分钟", "1 minute left")
                events += RecordEvent(RecordType.EXPIRY_WARNING, null, "1", input.nowWall)
            }
        }

        // 8. 违规确认与提醒
        if (mode == EngineMode.REMINDING) {
            if (input.violation == null) {
                candidateType = null
                val rec = recoverySince
                if (rec == null) {
                    recoverySince = input.nowElapsed
                } else if (input.nowElapsed - rec >= cfg.recoverMs) {
                    mode = EngineMode.MONITORING
                    softType = null
                    recoverySince = null
                }
            } else {
                recoverySince = null
            }
        } else {
            recoverySince = null
            val v = input.violation
            val inCooldown = input.nowElapsed - lastReminderAt < cfg.cooldownMs
            if (v == null || inCooldown) {
                candidateType = null
                candidateSince = 0L
            } else if (candidateType != v) {
                candidateType = v
                candidateSince = input.nowElapsed
            } else if (input.nowElapsed - candidateSince >= cfg.confirmMs) {
                candidateType = null
                sessionCount += 1
                dirty = true
                if (sessionCount >= cfg.reminderLimit) {
                    forcedRestEndWall = input.nowWall + cfg.forcedRestMs
                    forcedRestEndElapsed = input.nowElapsed + cfg.forcedRestMs
                    mode = EngineMode.FORCED_REST
                    softType = null
                    recoverySince = null
                    events += RecordEvent(RecordType.FORCED_REST_START, v, input.violationDetail, input.nowWall)
                    return TickOutput(
                        mode = EngineMode.FORCED_REST,
                        overlay = OverlaySpec(OverlayKind.FORCED_REST, restRemainingMs = cfg.forcedRestMs),
                        banner = banner,
                        cameraNeeded = false,
                        inManaged = true,
                        usedMsToday = usedMsToday,
                        remainingMsToday = remainingToday(cfg),
                        persistDirty = true,
                        events = events,
                    )
                } else {
                    mode = EngineMode.REMINDING
                    softType = v
                    recoverySince = null
                    lastReminderAt = input.nowElapsed
                    events += RecordEvent(RecordType.REMINDER, v, input.violationDetail, input.nowWall)
                }
            }
        }

        val overlay = if (mode == EngineMode.REMINDING) {
            OverlaySpec(OverlayKind.SOFT_REMINDER, softType = softType)
        } else {
            OverlaySpec(OverlayKind.NONE)
        }

        return TickOutput(
            mode = mode,
            overlay = overlay,
            banner = banner,
            cameraNeeded = true,
            inManaged = true,
            usedMsToday = usedMsToday,
            remainingMsToday = remainingToday(cfg),
            persistDirty = dirty,
            events = events,
        )
    }

    private fun remainingToday(cfg: GuardConfig): Long? {
        if (!cfg.dailyLimitEnabled || dailyUnlocked) return null
        return (effectiveLimitMs(cfg) - usedMsToday).coerceAtLeast(0L)
    }

    companion object {
        const val MAX_TICK_GAP_MS = 5_000L
        const val NO_FACE_LOG_MS = 30_000L
        const val WARN_1_MIN_MS = 60_000L
        private const val NEVER = Long.MIN_VALUE / 4
    }
}