package com.sitright.app.detection

import com.sitright.app.model.Baseline
import com.sitright.app.model.FaceMetrics
import kotlin.math.abs

/**
 * 录入时的“轮廓框”准入条件：只有人脸位于引导框内、姿态端正、单人、不贴边才允许采样。
 * 目标比例对应当前设备前摄在约 45 cm 处的人脸宽占比（在这台平板上实测标定）。
 */
enum class GateIssue(val message: String) {
    NO_FACE("未检测到人脸，请正对屏幕并保证光线充足"),
    MULTI_FACE("画面里只能有一个人"),
    EDGE("脸不要离开画面，往框中间坐一点"),
    TOO_CLOSE("离屏幕远一点，让脸刚好放进框里"),
    TOO_FAR("靠近一点，让脸刚好放进框里"),
    TILT("把头摆正，眼睛平视屏幕"),
    PITCH("抬起头，平视屏幕"),
    TURN("正对屏幕，不要转头"),
    OFF_CENTER("把头放到框中间"),
}

object EnrollmentGate {

    /** 人脸宽占允许相对目标值的偏差（±12%）。 */
    const val RATIO_TOLERANCE = 0.12f
    const val CENTER_X_TOLERANCE = 0.08f
    const val CENTER_Y_TOLERANCE = 0.10f
    const val ROLL_MAX_DEG = 8f
    const val PITCH_MAX_DEG = 12f
    const val YAW_MAX_DEG = 15f
    /** 人脸框与画面边缘的最小间距占比。 */
    const val FRAME_MARGIN = 0.02f

    /** 保持时长与允许的最长短暂失配。 */
    const val HOLD_MS = 10_000L
    const val MAX_PAUSE_GAP_MS = 1_200L
    /** 进度有效所需的最少采样帧数（10 秒约 100+ 帧）。 */
    const val MIN_SAMPLES = 30

    /** 录入稳定性上限（MAD）。 */
    const val RATIO_MAD_RELATIVE_MAX = 0.05f
    const val ANGLE_MAD_MAX_DEG = 3.5f
    const val CENTER_MAD_MAX = 0.035f

    /**
     * 约 45 cm 处人脸宽占比的目标值（MediaPipe 478 关键点外接框口径）。
     * 横屏 15.0% 为华为 BTK-W00 用 MediaPipe 引擎实测（45 cm 处 14.9%–15.0%）；
     * 竖屏按旋转后分析帧宽高比换算（×4/3）得 20%，暂为估算值，需在真机竖屏实测后校正。
     */
    fun targetRatio(orientationKey: String): Float =
        if (orientationKey == "portrait") 0.20f else 0.150f

    fun guideCenterX(orientationKey: String): Float = 0.50f

    fun guideCenterY(orientationKey: String): Float =
        if (orientationKey == "portrait") 0.55f else 0.60f

    /** 引导框高 / 宽（包住整张脸的大致比例）。 */
    const val GUIDE_HEIGHT_FACTOR = 1.35f

    /** 返回 null 表示该帧合格。 */
    fun check(m: FaceMetrics, orientationKey: String): GateIssue? {
        if (m.faceCount <= 0 || m.ratio <= 0f) return GateIssue.NO_FACE
        if (m.faceCount > 1) return GateIssue.MULTI_FACE

        if (m.heightRatio > 0f) {
            val left = m.centerXRatio - m.ratio / 2f
            val right = m.centerXRatio + m.ratio / 2f
            val top = m.centerYRatio - m.heightRatio / 2f
            val bottom = m.centerYRatio + m.heightRatio / 2f
            if (left < FRAME_MARGIN || right > 1f - FRAME_MARGIN || top < FRAME_MARGIN || bottom > 1f - FRAME_MARGIN) {
                return GateIssue.EDGE
            }
        }

        val target = targetRatio(orientationKey)
        if (m.ratio > target * (1f + RATIO_TOLERANCE)) return GateIssue.TOO_CLOSE
        if (m.ratio < target * (1f - RATIO_TOLERANCE)) return GateIssue.TOO_FAR

        if (abs(m.rollDeg) > ROLL_MAX_DEG) return GateIssue.TILT
        if (abs(m.pitchDeg) > PITCH_MAX_DEG) return GateIssue.PITCH
        if (abs(m.yawDeg) > YAW_MAX_DEG) return GateIssue.TURN

        if (abs(m.centerXRatio - guideCenterX(orientationKey)) > CENTER_X_TOLERANCE ||
            abs(m.centerYRatio - guideCenterY(orientationKey)) > CENTER_Y_TOLERANCE
        ) {
            return GateIssue.OFF_CENTER
        }
        return null
    }

    /** 用中位数汇总基准，MAD 作为离散度。 */
    fun summarize(samples: List<FaceMetrics>, holdSeconds: Float, nowWall: Long): Baseline {
        val ratios = samples.map { it.ratio }
        val rolls = samples.map { it.rollDeg }
        val pitches = samples.map { it.pitchDeg }
        val yaws = samples.map { it.yawDeg }
        val cx = samples.map { it.centerXRatio }
        val cy = samples.map { it.centerYRatio }
        return Baseline(
            ratio = median(ratios),
            rollDeg = median(rolls),
            pitchDeg = median(pitches),
            yawDeg = median(yaws),
            centerXRatio = median(cx),
            centerYRatio = median(cy),
            ratioMad = mad(ratios),
            rollMad = mad(rolls),
            pitchMad = mad(pitches),
            yawMad = mad(yaws),
            centerXMad = mad(cx),
            centerYMad = mad(cy),
            holdSeconds = holdSeconds,
            enrolledAtWall = nowWall,
        )
    }

    /** 录入是否足够稳定；返回 null 表示通过，否则返回给家长看的原因。 */
    fun stabilityIssue(b: Baseline, sampleCount: Int): String? {
        if (sampleCount < MIN_SAMPLES) return "采样帧数不足，请保持不动重试"
        if (b.ratio <= 0f) return "未采集到有效数据"
        if (b.ratioMad / b.ratio > RATIO_MAD_RELATIVE_MAX) return "距离晃动较大"
        if (b.rollMad > ANGLE_MAD_MAX_DEG || b.pitchMad > ANGLE_MAD_MAX_DEG || b.yawMad > ANGLE_MAD_MAX_DEG) {
            return "头部晃动较大"
        }
        if (b.centerXMad > CENTER_MAD_MAX || b.centerYMad > CENTER_MAD_MAX) return "位置晃动较大"
        return null
    }

    private fun median(values: List<Float>): Float {
        if (values.isEmpty()) return 0f
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2f
    }

    private fun mad(values: List<Float>): Float {
        if (values.isEmpty()) return 0f
        val med = median(values)
        return median(values.map { abs(it - med) })
    }
}