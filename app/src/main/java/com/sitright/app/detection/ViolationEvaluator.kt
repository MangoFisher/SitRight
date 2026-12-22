package com.sitright.app.detection

import com.sitright.app.model.Baseline
import com.sitright.app.model.FaceMetrics
import com.sitright.app.model.GuardConfig
import com.sitright.app.model.ViolationType
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 纯函数判定：把（平滑后的）一帧人脸度量映射为两类违规之一（或 null）。
 *  - TOO_CLOSE：视距过近（优先判定）
 *  - BAD_POSTURE：坐姿不端正——歪头 / 俯仰 / 下移 / 侧移任一维度相对基准偏离超限即命中，
 *    不再区分具体子类型；超限明细通过 [Assessment.detail] 返回（写入记录备注，仅用于调参）。
 *
 * 有个人基准（Baseline）时按“相对基准的偏离”判定；无基准时退化为绝对阈值（只判角度）。
 */
object ViolationEvaluator {

    /** 人脸中心比基准下移超过画面高度的该比例，视为趴桌 / 滑落。 */
    const val LOW_FACE_DROP = 0.08f

    /** 下移时人脸通常同时离得更近，宽度达到基准的该倍数才判“下移”。 */
    const val LOW_FACE_RATIO_FACTOR = 0.95f

    /** 人脸中心横向偏离基准超过画面宽度的该比例，视为侧靠。 */
    const val SIDE_SHIFT = 0.12f

    /** 旧版校准只记录了一个 ratio：用固定值合成等效基准。 */
    const val LEGACY_CENTER_Y_THRESHOLD = 0.72f

    data class Assessment(val type: ViolationType, val detail: String)

    /** distance ≈ baselineDistance * baselineRatio / ratio */
    fun estimateDistanceCm(metrics: FaceMetrics, config: GuardConfig, baselineRatio: Float): Float {
        if (metrics.ratio <= 0.001f || baselineRatio <= 0f) return Float.MAX_VALUE
        return config.baselineDistanceCm * baselineRatio / metrics.ratio
    }

    /** 兼容旧版“仅 ratio 校准”的基准；未校准时返回 null。 */
    fun legacyBaseline(calibratedRatio: Float?): Baseline? {
        if (calibratedRatio == null || calibratedRatio <= 0f) return null
        return Baseline(
            ratio = calibratedRatio,
            rollDeg = 0f,
            pitchDeg = 0f,
            yawDeg = 0f,
            centerXRatio = 0.5f,
            // 使 centerY − 基准 > LOW_FACE_DROP 等价于旧规则 centerY > 0.72
            centerYRatio = LEGACY_CENTER_Y_THRESHOLD - LOW_FACE_DROP,
        )
    }

    fun assess(metrics: FaceMetrics, config: GuardConfig, baseline: Baseline?): ViolationType? =
        assessDetailed(metrics, config, baseline)?.type

    fun assessDetailed(metrics: FaceMetrics, config: GuardConfig, baseline: Baseline?): Assessment? {
        if (metrics.ratio <= 0f) return null

        if (baseline != null && baseline.ratio > 0f) {
            val distance = estimateDistanceCm(metrics, config, baseline.ratio)
            if (distance < config.distanceThresholdCm) {
                return Assessment(ViolationType.TOO_CLOSE, "距离≈${distance.roundToInt()}cm")
            }
            val reasons = ArrayList<String>(2)

            val rollDev = metrics.rollDeg - baseline.rollDeg
            if (abs(rollDev) > config.tiltThresholdDeg) reasons += "歪头${signed(rollDev, 1)}°"

            val pitchDev = metrics.pitchDeg - baseline.pitchDeg
            if (abs(pitchDev) > config.pitchThresholdDeg) reasons += "俯仰${signed(pitchDev, 1)}°"

            val drop = metrics.centerYRatio - baseline.centerYRatio
            if (drop > LOW_FACE_DROP && metrics.ratio > baseline.ratio * LOW_FACE_RATIO_FACTOR) {
                reasons += "下移${signed(drop * 100f, 1)}%"
            }

            val side = metrics.centerXRatio - baseline.centerXRatio
            if (abs(side) > SIDE_SHIFT) reasons += "侧移${signed(side * 100f, 1)}%"

            if (reasons.isNotEmpty()) return Assessment(ViolationType.BAD_POSTURE, reasons.joinToString(","))
            return null
        }

        // 无任何基准：只做与摆放无关的头部角度绝对判定
        val reasons = ArrayList<String>(2)
        if (abs(metrics.pitchDeg) > config.pitchThresholdDeg) reasons += "俯仰${signed(metrics.pitchDeg, 1)}°"
        if (abs(metrics.rollDeg) > config.tiltThresholdDeg) reasons += "歪头${signed(metrics.rollDeg, 1)}°"
        if (reasons.isNotEmpty()) return Assessment(ViolationType.BAD_POSTURE, reasons.joinToString(","))
        return null
    }

    private fun signed(value: Float, digits: Int): String {
        val scale = if (digits == 1) 10f else 1f
        val rounded = (value * scale).roundToInt() / scale
        return if (rounded >= 0f) "+${rounded}" else "$rounded"
    }
}