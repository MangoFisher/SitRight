package com.sitright.app

import com.sitright.app.detection.ChildDefaultBaseline
import com.sitright.app.detection.ViolationEvaluator
import com.sitright.app.model.Baseline
import com.sitright.app.model.FaceMetrics
import com.sitright.app.model.GuardConfig
import com.sitright.app.model.ViolationType
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Locale

class ChildDefaultBaselineTest {

    private lateinit var previousLocale: Locale
    private val config = GuardConfig()

    @Before
    fun useChineseLocale() {
        previousLocale = Locale.getDefault()
        Locale.setDefault(Locale.SIMPLIFIED_CHINESE)
    }

    @After
    fun restoreLocale() {
        Locale.setDefault(previousLocale)
    }

    private fun metrics(
        ratio: Float = 0.11f,
        roll: Float = 0f,
        pitch: Float = 0f,
        cx: Float = 0.5f,
        cy: Float = 0.6f,
    ) = FaceMetrics(
        ratio = ratio, rollDeg = roll, pitchDeg = pitch, yawDeg = 0f,
        centerXRatio = cx, centerYRatio = cy,
    )

    @Test
    fun `default baseline uses child-oriented constants per orientation`() {
        val landscape = ChildDefaultBaseline.forOrientation("landscape")
        val portrait = ChildDefaultBaseline.forOrientation("portrait")
        assertEquals(0.11f, landscape.ratio, 0.0001f)
        assertEquals(0.60f, landscape.centerYRatio, 0.0001f)
        assertEquals(0.58f, portrait.centerYRatio, 0.0001f)
        assertEquals(0f, landscape.rollDeg, 0.0001f)
        assertEquals(0f, landscape.pitchDeg, 0.0001f)
        assertEquals(0.50f, landscape.centerXRatio, 0.0001f)
        assertTrue(landscape.isDefault)
        assertTrue(portrait.isDefault)
    }

    @Test
    fun `matching default child posture passes`() {
        val baseline = ChildDefaultBaseline.forOrientation("landscape")
        assertNull(ViolationEvaluator.assess(metrics(), config, baseline))
    }

    @Test
    fun `default fallback triggers too close around 40 cm for average child`() {
        val baseline = ChildDefaultBaseline.forOrientation("landscape")
        // 50 × 0.11 / 0.13 ≈ 42.3 cm
        assertNull(ViolationEvaluator.assess(metrics(ratio = 0.13f), config, baseline))
        // 50 × 0.11 / 0.14 ≈ 39.3 cm < 40 cm
        assertEquals(ViolationType.TOO_CLOSE, ViolationEvaluator.assess(metrics(ratio = 0.14f), config, baseline))
    }

    @Test
    fun `default fallback detects tilt and pitch but not placement-dependent center shifts`() {
        val baseline = ChildDefaultBaseline.forOrientation("landscape")
        val tilt = ViolationEvaluator.assessDetailed(metrics(roll = 16f), config, baseline)
        assertEquals(ViolationType.BAD_POSTURE, tilt?.type)
        assertTrue(tilt!!.detail.contains("歪头"))

        val pitch = ViolationEvaluator.assessDetailed(metrics(pitch = 21f), config, baseline)
        assertEquals(ViolationType.BAD_POSTURE, pitch?.type)
        assertTrue(pitch!!.detail.contains("俯仰"))

        // 默认模式不判下移 / 侧移，避免摆放、身高差异导致持续误报和遮罩不消失
        assertNull(ViolationEvaluator.assess(metrics(cy = 0.75f), config, baseline))
        assertNull(ViolationEvaluator.assess(metrics(cx = 0.70f), config, baseline))
    }

    @Test
    fun `personal baseline still detects down and side shift`() {
        val personal = Baseline(
            ratio = 0.11f, rollDeg = 0f, pitchDeg = 0f, yawDeg = 0f,
            centerXRatio = 0.50f, centerYRatio = 0.60f,
        )
        val shifted = ViolationEvaluator.assessDetailed(metrics(cx = 0.70f), config, personal)
        assertEquals(ViolationType.BAD_POSTURE, shifted?.type)
        assertTrue(shifted!!.detail.contains("侧移"))

        val down = ViolationEvaluator.assessDetailed(metrics(cy = 0.69f), config, personal)
        assertEquals(ViolationType.BAD_POSTURE, down?.type)
        assertTrue(down!!.detail.contains("下移"))
    }

    @Test
    fun `too close has priority over default posture judgement`() {
        val baseline = ChildDefaultBaseline.forOrientation("landscape")
        val assessment = ViolationEvaluator.assessDetailed(metrics(ratio = 0.14f, roll = 30f), config, baseline)
        assertNotNull(assessment)
        assertEquals(ViolationType.TOO_CLOSE, assessment!!.type)
    }
}