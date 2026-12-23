package com.sitright.app.detection

import com.sitright.app.model.Baseline

/**
 * 未录入任何个人档案 / 对应方向基准时的儿童默认兜底基准（不持久化）。
 *
 * 估算依据：华为 BTK-W00 实测成人 45 cm 处人脸宽 / 画面长边约 0.15；
 * 5–10 岁儿童面部宽度约取成人 80%，坐在约 50 cm 处：
 * ratio = 0.15 × (45 / 50) × 0.8 ≈ 0.108，取 0.11。
 * 配合 50 cm 参考距离与 40 cm 过近阈值，默认模式下 ratio ≥ 0.11 × 50 / 40 = 0.1375 触发 TOO_CLOSE。
 *
 * 默认模式只用于兜底：启用 TOO_CLOSE 与歪头 / 低头（绝对角度）判定；
 * 不启用下移 / 侧移（依赖个人摆放位置，固定值易持续误报）和躯干判定。
 */
object ChildDefaultBaseline {
    const val DEFAULT_CHILD_RATIO = 0.11f
    const val DEFAULT_ROLL_DEG = 0f
    const val DEFAULT_PITCH_DEG = 0f
    const val DEFAULT_YAW_DEG = 0f
    const val DEFAULT_CENTER_X = 0.50f
    const val DEFAULT_CENTER_Y_LANDSCAPE = 0.60f
    const val DEFAULT_CENTER_Y_PORTRAIT = 0.58f

    fun forOrientation(orientationKey: String): Baseline = Baseline(
        ratio = DEFAULT_CHILD_RATIO,
        rollDeg = DEFAULT_ROLL_DEG,
        pitchDeg = DEFAULT_PITCH_DEG,
        yawDeg = DEFAULT_YAW_DEG,
        centerXRatio = DEFAULT_CENTER_X,
        centerYRatio = if (orientationKey == "portrait") DEFAULT_CENTER_Y_PORTRAIT else DEFAULT_CENTER_Y_LANDSCAPE,
        isDefault = true,
    )
}