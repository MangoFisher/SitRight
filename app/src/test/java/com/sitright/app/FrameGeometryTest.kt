package com.sitright.app

import com.sitright.app.detection.longEdgeNormalizedWidth
import com.sitright.app.detection.rotatedFrameSize
import org.junit.Assert.assertEquals
import org.junit.Test

class FrameGeometryTest {

    @Test
    fun `rotated frame size swaps width and height for 90 and 270 degrees`() {
        assertEquals(640 to 480, rotatedFrameSize(640, 480, 0))
        assertEquals(640 to 480, rotatedFrameSize(640, 480, 180))
        assertEquals(480 to 640, rotatedFrameSize(640, 480, 90))
        assertEquals(480 to 640, rotatedFrameSize(640, 480, 270))
    }

    @Test
    fun `same face width normalizes to the same long-edge ratio in both orientations`() {
        // 640×480 横屏：人脸宽 96 px → 占画面宽 15%，长边归一化后仍为 15%
        assertEquals(0.15f, longEdgeNormalizedWidth(96f / 640f, 640, 480), 0.0001f)
        // 旋转为 480×640 竖屏：同一张脸仍宽 96 px → 占宽 20%，长边归一化后回到 15%
        assertEquals(0.15f, longEdgeNormalizedWidth(96f / 480f, 480, 640), 0.0001f)
    }

    @Test
    fun `normalization also works for other aspect ratios`() {
        // 16:9 横屏 1280×720 与竖屏 720×1280，人脸宽 192 px
        assertEquals(0.15f, longEdgeNormalizedWidth(192f / 1280f, 1280, 720), 0.0001f)
        assertEquals(0.15f, longEdgeNormalizedWidth(192f / 720f, 720, 1280), 0.0001f)
    }
}