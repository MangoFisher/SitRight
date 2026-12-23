package com.sitright.app.model

import com.sitright.app.tr

/**
 * 违规 / 提醒类型：只分“视距过近”和“坐姿不端正”两类，顺序即优先级（靠前的先命中）。
 * 歪头 / 低头 / 趴桌 / 侧靠合并为 BAD_POSTURE，具体是哪一项超标记录在事件的 note（detail）里，仅用于调参。
 */
enum class ViolationType {
    TOO_CLOSE,
    BAD_POSTURE;

    val label: String
        get() = when (this) {
            TOO_CLOSE -> tr("离屏幕远一点哦", "Move back from the screen")
            BAD_POSTURE -> tr("坐直一点哦", "Sit up straight")
        }
}

/** 守护引擎状态。 */
enum class EngineMode { IDLE, MONITORING, REMINDING, FORCED_REST, TIME_LOCK }

/** 遮罩形态。 */
enum class OverlayKind { NONE, SOFT_REMINDER, FORCED_REST, TIME_LOCK }

/** 家长可调配置（默认值见 docs/需求与技术方案.md §10）。 */
data class GuardConfig(
    val managedPackages: Set<String> = emptySet(),
    val distanceThresholdCm: Int = 40,
    val tiltThresholdDeg: Int = 15,
    val pitchThresholdDeg: Int = 20,
    val confirmMs: Long = 3_000L,
    val cooldownMs: Long = 10_000L,
    val recoverMs: Long = 3_000L,
    val reminderLimit: Int = 3,
    val forcedRestMs: Long = 5 * 60_000L,
    val leaveResetMs: Long = 2 * 60_000L,
    val dailyLimitEnabled: Boolean = true,
    val dailyLimitMs: Long = 20 * 60_000L,
    val expiryWarningEnabled: Boolean = true,
    /** 违规 / 强制休息 / 时长锁时的语音播报（系统 TTS） */
    val voiceEnabled: Boolean = true,
    /** 录入基准的参考距离（厘米，约 50 cm；录入区间 45–60 cm），用于把基准人脸宽度占比换算成绝对距离。 */
    val baselineDistanceCm: Float = 50f,
)

/** 单帧人脸度量（由 FaceAnalyzer 输出）。 */
data class FaceMetrics(
    /** 人脸框宽度 / 画面长边（横竖屏统一口径；45 cm 处约 15%）。 */
    val ratio: Float,
    /** 头部 roll（歪头），度。 */
    val rollDeg: Float,
    /** 头部 pitch（低头/抬头），度，取绝对值判定。 */
    val pitchDeg: Float,
    /** 头部 yaw（左右转脸），度。 */
    val yawDeg: Float = 0f,
    /** 人脸框中心横坐标 / 画面宽度。 */
    val centerXRatio: Float = 0.5f,
    /** 人脸框中心纵坐标 / 画面高度。 */
    val centerYRatio: Float,
    /** 人脸框高度 / 画面高度。 */
    val heightRatio: Float = 0f,
    /** 本帧检出的人脸数量（0 表示无人脸）。 */
    val faceCount: Int = 1,
) {
    companion object {
        val NONE = FaceMetrics(
            ratio = 0f, rollDeg = 0f, pitchDeg = 0f, yawDeg = 0f,
            centerXRatio = 0.5f, centerYRatio = 0.5f, heightRatio = 0f, faceCount = 0,
        )
    }
}

data class FaceSample(val metrics: FaceMetrics, val timestampElapsed: Long)

enum class RecordType {
    REMINDER,
    FORCED_REST_START,
    FORCED_REST_END,
    TIME_LOCKED,
    EXPIRY_WARNING,
    ADD_TIME,
    UNLOCK_TODAY,
    RESET_COUNT,
    RESET_USED_TIME,
    NO_FACE;

    val label: String
        get() = when (this) {
            REMINDER -> tr("提醒", "Reminder")
            FORCED_REST_START -> tr("开始强制休息", "Forced rest started")
            FORCED_REST_END -> tr("强制休息结束", "Forced rest ended")
            TIME_LOCKED -> tr("时长用尽锁定", "Time limit locked")
            EXPIRY_WARNING -> tr("到期前提醒", "Expiry warning")
            ADD_TIME -> tr("家长加时", "Extra time added")
            UNLOCK_TODAY -> tr("家长解除今日限制", "Today's limit unlocked")
            RESET_COUNT -> tr("家长重置提醒次数", "Reminder count reset")
            RESET_USED_TIME -> tr("家长重置今日时长", "Watch time reset")
            NO_FACE -> tr("离开画面", "Left frame")
        }
}

data class RecordEvent(
    val type: RecordType,
    val violation: ViolationType? = null,
    val note: String? = null,
    val timestampWall: Long = 0L,
)

data class PersistedState(
    val dayKey: String = "",
    val usedMsToday: Long = 0L,
    /** 当日家长累计加时的毫秒数（每日零点清零，与已用时长分开记录） */
    val extraMsToday: Long = 0L,
    val dailyUnlocked: Boolean = false,
    val forcedRestEndWall: Long = 0L,
    val sessionCount: Int = 0,
)

data class OverlaySpec(
    val kind: OverlayKind = OverlayKind.NONE,
    val softType: ViolationType? = null,
    val restRemainingMs: Long = 0L,
)