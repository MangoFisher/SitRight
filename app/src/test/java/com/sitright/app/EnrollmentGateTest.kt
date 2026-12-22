package com.sitright.app

import com.sitright.app.detection.EnrollmentGate
import com.sitright.app.detection.GateIssue
import com.sitright.app.model.FaceMetrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EnrollmentGateTest {

    /** 横屏合格样本：ratio≈15%，正脸、居中、位于 (50%, 60%) */
    private fun good(
        ratio: Float = 0.15f,
        roll: Float = 1f,
        pitch: Float = 2f,
        yaw: Float = -3f,
        cx: Float = 0.50f,
        cy: Float = 0.60f,
        height: Float = 0.23f,
        faceCount: Int = 1,
    ) = FaceMetrics(
        ratio = ratio, rollDeg = roll, pitchDeg = pitch, yawDeg = yaw,
        centerXRatio = cx, centerYRatio = cy, heightRatio = height, faceCount = faceCount,
    )

    @Test
    fun `good pose passes landscape gate`() {
        assertNull(EnrollmentGate.check(good(), "landscape"))
    }

    @Test
    fun `no face and multi face are rejected`() {
        assertEquals(GateIssue.NO_FACE, EnrollmentGate.check(FaceMetrics.NONE, "landscape"))
        assertEquals(GateIssue.MULTI_FACE, EnrollmentGate.check(good(faceCount = 2), "landscape"))
    }

    @Test
    fun `face touching frame edge is rejected`() {
        // 中心 0.95，高 0.23 → 底部 1.065 超出画面
        assertEquals(GateIssue.EDGE, EnrollmentGate.check(good(cx = 0.50f, cy = 0.95f), "landscape"))
    }

    @Test
    fun `ratio outside tolerance is rejected`() {
        // 目标 15.0%，±12% → [13.2%, 16.8%]
        assertEquals(GateIssue.TOO_CLOSE, EnrollmentGate.check(good(ratio = 0.18f), "landscape"))
        assertEquals(GateIssue.TOO_FAR, EnrollmentGate.check(good(ratio = 0.125f), "landscape"))
        assertNull(EnrollmentGate.check(good(ratio = 0.14f), "landscape"))
        assertNull(EnrollmentGate.check(good(ratio = 0.165f), "landscape"))
    }

    @Test
    fun `head angles outside admission range are rejected`() {
        assertEquals(GateIssue.TILT, EnrollmentGate.check(good(roll = 9f), "landscape"))
        assertEquals(GateIssue.TILT, EnrollmentGate.check(good(roll = -9f), "landscape"))
        assertEquals(GateIssue.PITCH, EnrollmentGate.check(good(pitch = 13f), "landscape"))
        assertEquals(GateIssue.PITCH, EnrollmentGate.check(good(pitch = -13f), "landscape"))
        assertEquals(GateIssue.TURN, EnrollmentGate.check(good(yaw = 16f), "landscape"))
        assertEquals(GateIssue.TURN, EnrollmentGate.check(good(yaw = -16f), "landscape"))
        assertNull(EnrollmentGate.check(good(roll = 7.9f, pitch = -11.9f, yaw = 14.9f), "landscape"))
    }

    @Test
    fun `off center face is rejected`() {
        assertEquals(GateIssue.OFF_CENTER, EnrollmentGate.check(good(cx = 0.60f), "landscape"))
        assertEquals(GateIssue.OFF_CENTER, EnrollmentGate.check(good(cy = 0.72f), "landscape"))
        assertNull(EnrollmentGate.check(good(cx = 0.56f, cy = 0.67f), "landscape"))
    }

    @Test
    fun `portrait gate uses its own target ratio and center`() {
        assertEquals(0.20f, EnrollmentGate.targetRatio("portrait"), 0.0001f)
        assertEquals(0.150f, EnrollmentGate.targetRatio("landscape"), 0.0001f)

        val portraitGood = good(ratio = 0.20f, cx = 0.50f, cy = 0.55f)
        assertNull(EnrollmentGate.check(portraitGood, "portrait"))
        // 横屏的 0.15 在竖屏目标下太远
        assertEquals(GateIssue.TOO_FAR, EnrollmentGate.check(good(ratio = 0.15f, cx = 0.50f, cy = 0.55f), "portrait"))
    }

    @Test
    fun `summarize computes median and MAD`() {
        val samples = listOf(
            good(ratio = 0.14f, roll = 1f),
            good(ratio = 0.15f, roll = 2f),
            good(ratio = 0.16f, roll = 3f),
        )
        val b = EnrollmentGate.summarize(samples, holdSeconds = 10f, nowWall = 123L)
        assertEquals(0.15f, b.ratio, 0.0001f)
        assertEquals(0.01f, b.ratioMad, 0.0001f)
        assertEquals(2f, b.rollDeg, 0.0001f)
        assertEquals(1f, b.rollMad, 0.0001f)
        assertEquals(0.60f, b.centerYRatio, 0.0001f)
        assertEquals(10f, b.holdSeconds, 0.0001f)
        assertEquals(123L, b.enrolledAtWall)
    }

    @Test
    fun `stability check rejects too few samples and large jitter`() {
        val stable = EnrollmentGate.summarize(
            listOf(good(ratio = 0.150f), good(ratio = 0.151f), good(ratio = 0.149f)),
            holdSeconds = 10f, nowWall = 1L,
        )
        assertNotNull(EnrollmentGate.stabilityIssue(stable, sampleCount = 10))
        assertNull(EnrollmentGate.stabilityIssue(stable, sampleCount = 60))

        val jitter = EnrollmentGate.summarize(
            listOf(good(ratio = 0.14f), good(ratio = 0.151f), good(ratio = 0.162f)),
            holdSeconds = 10f, nowWall = 1L,
        )
        val issue = EnrollmentGate.stabilityIssue(jitter, sampleCount = 60)
        assertNotNull(issue)
        assertTrue(issue!!.contains("距离晃动"))
    }
}