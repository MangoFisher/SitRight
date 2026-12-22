package com.sitright.app.detection

import com.sitright.app.model.FaceMetrics

/**
 * 时序平滑：对人脸度量做滑动中位数（默认最近 5 帧），压掉 ML Kit / 关键点检测的逐帧抖动。
 * 人脸丢失或帧间隔超过 [maxGapMs] 时清空窗口，避免用过期姿态做判定。
 */
class MetricSmoother(
    private val window: Int = 5,
    private val maxGapMs: Long = 600L,
) {
    private val buffer = ArrayDeque<FaceMetrics>()
    private var lastTimestamp = 0L

    fun reset() {
        buffer.clear()
        lastTimestamp = 0L
    }

    fun add(metrics: FaceMetrics, timestampElapsed: Long): FaceMetrics {
        if (lastTimestamp != 0L && timestampElapsed - lastTimestamp > maxGapMs) {
            buffer.clear()
        }
        lastTimestamp = timestampElapsed
        buffer.addLast(metrics)
        while (buffer.size > window) buffer.removeFirst()

        return FaceMetrics(
            ratio = median { it.ratio },
            rollDeg = median { it.rollDeg },
            pitchDeg = median { it.pitchDeg },
            yawDeg = median { it.yawDeg },
            centerXRatio = median { it.centerXRatio },
            centerYRatio = median { it.centerYRatio },
            heightRatio = median { it.heightRatio },
            faceCount = metrics.faceCount,
        )
    }

    private inline fun median(selector: (FaceMetrics) -> Float): Float {
        val values = buffer.map(selector).sorted()
        val mid = values.size / 2
        return if (values.size % 2 == 1) values[mid] else (values[mid - 1] + values[mid]) / 2f
    }
}