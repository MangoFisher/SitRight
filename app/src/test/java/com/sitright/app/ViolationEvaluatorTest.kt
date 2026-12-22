package com.sitright.app

import com.sitright.app.detection.ViolationEvaluator
import com.sitright.app.model.Baseline
import com.sitright.app.model.FaceMetrics
import com.sitright.app.model.GuardConfig
import com.sitright.app.model.ViolationType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ViolationEvaluatorTest {

    private val config = GuardConfig()

    /** 旧版仅 ratio 校准：合成基准 roll/pitch=0、centerX=0.5、centerY=0.64 */
    private fun legacy(ratio: Float = 0.25f): Baseline = ViolationEvaluator.legacyBaseline(ratio)!!

    /** 个人档案基准示例：45 cm 处录入 */
    private val profileBase = Baseline(
        ratio = 0.20f,
        rollDeg = 2f,
        pitchDeg = -4f,
        yawDeg = -3f,
        centerXRatio = 0.48f,
        centerYRatio = 0.58f,
    )

    private fun metrics(
        ratio: Float = 0.20f,
        roll: Float = 0f,
        pitch: Float = 0f,
        cx: Float = 0.5f,
        cy: Float = 0.5f,
    ) = FaceMetrics(ratio = ratio, rollDeg = roll, pitchDeg = pitch, yawDeg = 0f, centerXRatio = cx, centerYRatio = cy)

    // ---------- 旧版基准 ----------

    @Test
    fun `legacy baseline matches absolute rules`() {
        val b = legacy(0.25f)
        assertEquals(0.64f, b.centerYRatio, 0.0001f)
        assertNull(ViolationEvaluator.legacyBaseline(null))
        assertNull(ViolationEvaluator.legacyBaseline(0f))
        assertNotNull(ViolationEvaluator.legacyBaseline(0.25f))
    }

    @Test
    fun `normal distance and posture passes`() {
        val m = metrics(ratio = 0.25f, roll = 2f, pitch = 3f, cy = 0.45f)
        assertNull(ViolationEvaluator.assess(m, config, legacy()))
    }

    @Test
    fun `distance estimate is inversely proportional to face ratio`() {
        val m = metrics(ratio = 0.30f)
        assertEquals(37.5f, ViolationEvaluator.estimateDistanceCm(m, config, 0.25f), 0.01f)
    }

    @Test
    fun `too close triggers when estimated distance under threshold`() {
        assertEquals(ViolationType.TOO_CLOSE, ViolationEvaluator.assess(metrics(ratio = 0.30f), config, legacy()))
    }

    @Test
    fun `farther than baseline is fine`() {
        assertNull(ViolationEvaluator.assess(metrics(ratio = 0.20f), config, legacy()))
    }

    @Test
    fun `tilt and pitch both map to bad posture with detail`() {
        val tilt = ViolationEvaluator.assessDetailed(metrics(ratio = 0.25f, roll = 18f), config, legacy())
        assertEquals(ViolationType.BAD_POSTURE, tilt?.type)
        assertTrue(tilt!!.detail.contains("歪头"))

        val down = ViolationEvaluator.assessDetailed(metrics(ratio = 0.25f, pitch = -25f), config, legacy())
        assertEquals(ViolationType.BAD_POSTURE, down?.type)
        assertTrue(down!!.detail.contains("俯仰"))
    }

    @Test
    fun `too close has priority over posture`() {
        val all = metrics(ratio = 0.35f, roll = 30f, pitch = 30f, cy = 0.85f)
        val a = ViolationEvaluator.assessDetailed(all, config, legacy())
        assertEquals(ViolationType.TOO_CLOSE, a?.type)
        assertTrue(a!!.detail.contains("距离"))
    }

    @Test
    fun `without any baseline only absolute head angles are judged`() {
        // 无基准时不做距离、下移、侧移判定
        assertNull(ViolationEvaluator.assess(metrics(ratio = 0.50f, cy = 0.9f, cx = 0.9f), config, null))

        val tilt = ViolationEvaluator.assess(metrics(ratio = 0.50f, roll = 20f), config, null)
        assertEquals(ViolationType.BAD_POSTURE, tilt)
    }

    @Test
    fun `empty metrics produce no violation`() {
        assertNull(ViolationEvaluator.assess(FaceMetrics.NONE, config, legacy()))
    }

    // ---------- 个人档案基准（相对偏离，合并为 BAD_POSTURE） ----------

    @Test
    fun `matching personal baseline passes even with nonzero angles`() {
        val m = metrics(ratio = 0.20f, roll = 2f, pitch = -4f, cx = 0.48f, cy = 0.58f)
        assertNull(ViolationEvaluator.assess(m, config, profileBase))
    }

    @Test
    fun `personal distance baseline triggers too close relative to it`() {
        val close = ViolationEvaluator.assessDetailed(metrics(ratio = 0.23f, cx = 0.48f, cy = 0.58f), config, profileBase)
        assertEquals(ViolationType.TOO_CLOSE, close?.type)
        // 45 × 0.20 / 0.22 = 40.9 cm
        assertNull(ViolationEvaluator.assess(metrics(ratio = 0.22f, cx = 0.48f, cy = 0.58f), config, profileBase))
    }

    @Test
    fun `pitch deviation from personal baseline maps to bad posture`() {
        assertNull(ViolationEvaluator.assess(metrics(cx = 0.48f, cy = 0.58f, pitch = 10f), config, profileBase))
        val a = ViolationEvaluator.assessDetailed(metrics(cx = 0.48f, cy = 0.58f, pitch = 17f), config, profileBase)
        assertEquals(ViolationType.BAD_POSTURE, a?.type)
        assertTrue(a!!.detail.contains("俯仰+21"))
    }

    @Test
    fun `roll deviation from personal baseline maps to bad posture`() {
        assertNull(ViolationEvaluator.assess(metrics(cx = 0.48f, cy = 0.58f, roll = -10f), config, profileBase))
        assertNull(ViolationEvaluator.assess(metrics(cx = 0.48f, cy = 0.58f, roll = -13f), config, profileBase))
        val a = ViolationEvaluator.assessDetailed(metrics(cx = 0.48f, cy = 0.58f, roll = -14f), config, profileBase)
        assertEquals(ViolationType.BAD_POSTURE, a?.type)
        assertTrue(a!!.detail.contains("歪头"))
    }

    @Test
    fun `dropping down while staying close triggers bad posture`() {
        val dropped = metrics(ratio = 0.20f, cx = 0.48f, cy = 0.67f)
        val a = ViolationEvaluator.assessDetailed(dropped, config, profileBase)
        assertEquals(ViolationType.BAD_POSTURE, a?.type)
        assertTrue(a!!.detail.contains("下移"))
        // 只下移 0.07 → 不违规
        assertNull(ViolationEvaluator.assess(metrics(ratio = 0.20f, cx = 0.48f, cy = 0.65f), config, profileBase))
    }

    @Test
    fun `dropped down but farther away is not flagged`() {
        val farther = metrics(ratio = 0.17f, cx = 0.48f, cy = 0.68f)
        assertNull(ViolationEvaluator.assess(farther, config, profileBase))
    }

    @Test
    fun `shifting sideways beyond widened threshold triggers bad posture`() {
        // 侧移阈值放宽到 12%
        assertNull(ViolationEvaluator.assess(metrics(ratio = 0.20f, cx = 0.59f, cy = 0.58f), config, profileBase))
        val shifted = ViolationEvaluator.assessDetailed(metrics(ratio = 0.20f, cx = 0.61f, cy = 0.58f), config, profileBase)
        assertEquals(ViolationType.BAD_POSTURE, shifted?.type)
        assertTrue(shifted!!.detail.contains("侧移"))
    }

    @Test
    fun `multiple posture deviations are combined into one detail`() {
        val m = metrics(ratio = 0.20f, roll = 30f, pitch = 25f, cx = 0.48f, cy = 0.58f)
        val a = ViolationEvaluator.assessDetailed(m, config, profileBase)
        assertEquals(ViolationType.BAD_POSTURE, a?.type)
        assertTrue(a!!.detail.contains("歪头"))
        assertTrue(a.detail.contains("俯仰"))
    }
}
