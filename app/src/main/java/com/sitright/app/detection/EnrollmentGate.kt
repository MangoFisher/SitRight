package com.sitright.app.detection

import com.sitright.app.tr

import com.sitright.app.model.Baseline
import com.sitright.app.model.FaceMetrics
import kotlin.math.abs

/**
 * 录入时的准入条件：单人脸、脸完整在画面内不贴边、姿态端正、距离合适即允许采样。
 * 不要求人脸固定居中——基准会记录当前方向下孩子自然坐姿的人脸位置，摄像头在短边或长边都可以录入。
 * 目标比例对应当前设备前摄在约 45 cm 处的人脸宽占比（按画面长边归一化，横竖屏统一）。
 */
enum class GateIssue(private val zh: String, private val en: String) {
    NO_FACE("未检测到人脸，请正对屏幕并保证光线充足", "No face detected. Face the screen and check the lighting"),
    MULTI_FACE("画面里只能有一个人", "Only one person can be in the frame"),
    EDGE("脸不要离开画面，往画面中间坐一点", "Keep your face fully in the frame and sit toward the center"),
    TOO_CLOSE("离屏幕远一点，让脸刚好放进画面里的框", "Move back so your face fits the frame"),
    TOO_FAR("靠近一点，让脸刚好放进画面里的框", "Move closer so your face fits the frame"),
    TILT("把头摆正，眼睛平视屏幕", "Straighten your head and look at the screen"),
    PITCH("抬起头，平视屏幕", "Raise your head and look straight ahead"),
    TURN("正对屏幕，不要转头", "Face the screen and don't turn your head");

    val message: String get() = tr(zh, en)
}

object EnrollmentGate {

    /** 录入距离区间边界允许的额外余量（±4%，避免正好在边界时因抖动被拒绝）。 */
    const val RATIO_TOLERANCE = 0.04f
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
     * 约 45 cm 处人脸宽 / 画面长边的实测值（MediaPipe 478 关键点外接框口径，华为 BTK-W00）。
     * 录入建议坐在约 50 cm，45–60 cm 都属于合适区间：人脸宽占比与距离成反比。
     */
    const val RATIO_AT_45CM = 0.150f
    const val ENROLL_MIN_DISTANCE_CM = 45f
    const val ENROLL_MAX_DISTANCE_CM = 60f
    const val ENROLL_GUIDE_DISTANCE_CM = 50f

    /** 引导框按约 50 cm 处的人脸大小绘制。 */
    const val GUIDE_RATIO = RATIO_AT_45CM * 45f / ENROLL_GUIDE_DISTANCE_CM

    /** 45–60 cm 对应的 ratio 区间，再向外留 4% 抖动余量（约 43–62 cm 均可通过）。 */
    const val MIN_ENROLL_RATIO = RATIO_AT_45CM * 45f / ENROLL_MAX_DISTANCE_CM * (1f - RATIO_TOLERANCE)
    const val MAX_ENROLL_RATIO = RATIO_AT_45CM * 45f / ENROLL_MIN_DISTANCE_CM * (1f + RATIO_TOLERANCE)

    /** 分析帧固定为 4:3（640×480）；竖屏旋转后画面宽为短边，宽度占比需放大 4/3。 */
    private const val LONG_EDGE_TO_SHORT_EDGE = 4f / 3f

    /** 目标人脸宽占当前方向预览画面宽度的比例（用于画动态引导框）。 */
    fun targetWidthFraction(orientationKey: String): Float =
        if (orientationKey == "portrait") GUIDE_RATIO * LONG_EDGE_TO_SHORT_EDGE else GUIDE_RATIO

    /** 把长边归一化的 ratio 换算回相对当前方向画面宽度的占比（用于边缘检查）。 */
    private fun frameWidthFraction(ratio: Float, orientationKey: String): Float =
        if (orientationKey == "portrait") ratio * LONG_EDGE_TO_SHORT_EDGE else ratio

    /** 引导框高 / 宽（包住整张脸的大致比例）。 */
    const val GUIDE_HEIGHT_FACTOR = 1.35f

    /** 返回 null 表示该帧合格。不校验绝对居中，只要求人脸完整位于画面内。 */
    fun check(m: FaceMetrics, orientationKey: String): GateIssue? {
        if (m.faceCount <= 0 || m.ratio <= 0f) return GateIssue.NO_FACE
        if (m.faceCount > 1) return GateIssue.MULTI_FACE

        if (m.heightRatio > 0f) {
            val widthFraction = frameWidthFraction(m.ratio, orientationKey)
            val left = m.centerXRatio - widthFraction / 2f
            val right = m.centerXRatio + widthFraction / 2f
            val top = m.centerYRatio - m.heightRatio / 2f
            val bottom = m.centerYRatio + m.heightRatio / 2f
            if (left < FRAME_MARGIN || right > 1f - FRAME_MARGIN || top < FRAME_MARGIN || bottom > 1f - FRAME_MARGIN) {
                return GateIssue.EDGE
            }
        }

        if (m.ratio > MAX_ENROLL_RATIO) return GateIssue.TOO_CLOSE
        if (m.ratio < MIN_ENROLL_RATIO) return GateIssue.TOO_FAR

        if (abs(m.rollDeg) > ROLL_MAX_DEG) return GateIssue.TILT
        if (abs(m.pitchDeg) > PITCH_MAX_DEG) return GateIssue.PITCH
        if (abs(m.yawDeg) > YAW_MAX_DEG) return GateIssue.TURN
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
        if (sampleCount < MIN_SAMPLES) return tr("采样帧数不足，请保持不动重试", "Not enough samples. Hold still and try again")
        if (b.ratio <= 0f) return tr("未采集到有效数据", "No valid data captured")
        if (b.ratioMad / b.ratio > RATIO_MAD_RELATIVE_MAX) return tr("距离晃动较大", "Distance changed too much")
        if (b.rollMad > ANGLE_MAD_MAX_DEG || b.pitchMad > ANGLE_MAD_MAX_DEG || b.yawMad > ANGLE_MAD_MAX_DEG) {
            return tr("头部晃动较大", "Head moved too much")
        }
        if (b.centerXMad > CENTER_MAD_MAX || b.centerYMad > CENTER_MAD_MAX) return tr("位置晃动较大", "Position moved too much")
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