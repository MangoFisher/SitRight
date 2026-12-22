package com.sitright.app

import com.sitright.app.detection.MetricSmoother
import com.sitright.app.model.FaceMetrics
import org.junit.Assert.assertEquals
import org.junit.Test

class MetricSmootherTest {

    private fun m(roll: Float, pitch: Float = 0f, ratio: Float = 0.2f) =
        FaceMetrics(ratio = ratio, rollDeg = roll, pitchDeg = pitch, yawDeg = 0f, centerXRatio = 0.5f, centerYRatio = 0.6f, heightRatio = 0.26f)

    @Test
    fun `single frame spike is suppressed by median window`() {
        val s = MetricSmoother(window = 5)
        s.add(m(1f), 0)
        s.add(m(1f), 100)
        s.add(m(1f), 200)
        // 单帧 35° 抖动
        val out = s.add(m(35f), 300)
        assertEquals(1f, out.rollDeg, 0.001f)
        s.add(m(1f), 400)
        assertEquals(1f, s.add(m(1f), 500).rollDeg, 0.001f)
    }

    @Test
    fun `sustained change passes through after half the window`() {
        val s = MetricSmoother(window = 5)
        for (i in 0..4) s.add(m(1f), i * 100L)
        // 持续歪头：连续 3 帧 30° 后中位数切到 30°
        s.add(m(30f), 500)
        s.add(m(30f), 600)
        val out = s.add(m(30f), 700)
        assertEquals(30f, out.rollDeg, 0.001f)
    }

    @Test
    fun `gap longer than max clears history and resets`() {
        val s = MetricSmoother(window = 5, maxGapMs = 600)
        for (i in 0..4) s.add(m(1f), i * 100L)
        val out = s.add(m(25f), 2000)
        assertEquals(25f, out.rollDeg, 0.001f)
    }

    @Test
    fun `all metrics are smoothed`() {
        val s = MetricSmoother(window = 3)
        s.add(m(1f, 2f, 0.20f), 0)
        s.add(m(3f, 4f, 0.21f), 100)
        val out = s.add(m(5f, 6f, 0.22f), 200)
        assertEquals(3f, out.rollDeg, 0.001f)
        assertEquals(4f, out.pitchDeg, 0.001f)
        assertEquals(0.21f, out.ratio, 0.0001f)
        // faceCount 取最新帧
        assertEquals(1, out.faceCount)
    }
}
