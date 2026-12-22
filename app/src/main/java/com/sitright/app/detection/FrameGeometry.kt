package com.sitright.app.detection

/** 按 CameraX 的 rotationDegrees 换算旋转（摆正）后的分析帧宽高。 */
internal fun rotatedFrameSize(width: Int, height: Int, rotationDegrees: Int): Pair<Int, Int> =
    if (rotationDegrees % 180 == 0) width to height else height to width

/**
 * 把“人脸宽 / 旋转后帧宽”换算成“人脸宽 / 画面长边”。
 * 横竖屏旋转只会交换帧宽高，用长边归一化后同一距离的人脸占比保持一致（45 cm ≈ 15%）。
 */
internal fun longEdgeNormalizedWidth(
    rawWidthFraction: Float,
    rotatedWidth: Int,
    rotatedHeight: Int,
): Float {
    val longEdge = maxOf(rotatedWidth, rotatedHeight).coerceAtLeast(1)
    return rawWidthFraction * rotatedWidth.toFloat() / longEdge
}