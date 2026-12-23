package com.sitright.app.model

/** 孩子档案（几何基准用，不存图像、不存人脸特征）。 */
data class ChildProfile(
    val id: Long,
    val name: String,
    val createdAtWall: Long,
)

/**
 * 录入得到的个人几何基准（按横屏 / 竖屏分别保存）：
 * 各指标的录入中位数，以及离散度 MAD（用于判断录入是否稳定）。
 */
data class Baseline(
    /** 人脸宽占比（人脸宽度 / 画面长边，视距基准；横竖屏统一口径） */
    val ratio: Float,
    /** 头部左右倾斜角（度） */
    val rollDeg: Float,
    /** 头部俯仰角（度） */
    val pitchDeg: Float,
    /** 头部左右转角（度） */
    val yawDeg: Float,
    /** 人脸框中心横坐标占比 */
    val centerXRatio: Float,
    /** 人脸框中心纵坐标占比 */
    val centerYRatio: Float,
    val ratioMad: Float = 0f,
    val rollMad: Float = 0f,
    val pitchMad: Float = 0f,
    val yawMad: Float = 0f,
    val centerXMad: Float = 0f,
    val centerYMad: Float = 0f,
    val holdSeconds: Float = 10f,
    val enrolledAtWall: Long = 0L,
    /** 未录入任何个人基准时使用的儿童默认兜底基准（不持久化） */
    val isDefault: Boolean = false,
)