package com.sitright.app.detection

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.SystemClock
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.components.containers.NormalizedLandmark
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import com.sitright.app.model.FaceMetrics
import java.nio.ByteBuffer
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * CameraX ImageAnalysis.Analyzer：使用 MediaPipe Face Landmarker（本地模型 assets/face_landmarker.task）
 * 提取 478 个人脸关键点与面部变换矩阵，输出人脸框度量与头部姿态角（roll / pitch / yaw）。
 * 输入要求 RGBA_8888 输出格式（见 CameraX ImageAnalysis 配置），每帧都会 close ImageProxy。
 */
class FaceAnalyzer(
    context: Context,
    private val clock: () -> Long = { SystemClock.elapsedRealtime() },
    private val onSample: (metrics: FaceMetrics?, timestampElapsed: Long) -> Unit,
) : ImageAnalysis.Analyzer {

    private val appContext = context.applicationContext
    private var landmarker: FaceLandmarker? = null

    override fun analyze(image: ImageProxy) {
        try {
            val lm = landmarker ?: createLandmarker().also { landmarker = it }
            val rotationDegrees = image.imageInfo.rotationDegrees
            // 自行把原始帧旋转到与屏幕方向一致再交给 MediaPipe，避免竖屏/前摄旋转元数据导致
            // 检测不到人脸或头部姿态矩阵仍停留在未旋转坐标系（竖屏始终判成歪头）。
            val bitmap = rotateToUpright(toBitmap(image), rotationDegrees)
            val mpImage = BitmapImageBuilder(bitmap).build()
            val (rotatedWidth, rotatedHeight) = rotatedFrameSize(image.width, image.height, rotationDegrees)
            val result = lm.detect(mpImage)
            val now = clock()
            val faces = result.faceLandmarks()
            if (faces.isEmpty()) {
                onSample(null, now)
                return
            }
            val matrices = result.facialTransformationMatrixes().orElse(null)

            var best: FaceMetrics? = null
            var bestArea = -1f
            for (i in faces.indices) {
                val pts = faces[i]
                if (pts.size < 468) continue
                var minX = Float.MAX_VALUE
                var maxX = -Float.MAX_VALUE
                var minY = Float.MAX_VALUE
                var maxY = -Float.MAX_VALUE
                for (p in pts) {
                    val x = p.x()
                    val y = p.y()
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
                val w = maxX - minX
                val h = maxY - minY
                val area = w * h
                if (area <= bestArea || w <= 0f || h <= 0f) continue

                val angles = headAngles(pts, matrices?.getOrNull(i))
                bestArea = area
                best = FaceMetrics(
                    // w 是相对旋转后画面宽度的占比；统一换算为相对画面长边的占比
                    ratio = longEdgeNormalizedWidth(w, rotatedWidth, rotatedHeight),
                    rollDeg = angles.roll,
                    pitchDeg = angles.pitch,
                    yawDeg = angles.yaw,
                    centerXRatio = (minX + maxX) / 2f,
                    centerYRatio = (minY + maxY) / 2f,
                    heightRatio = h,
                    faceCount = faces.size,
                )
            }
            onSample(best, now)
        } catch (_: Throwable) {
            onSample(null, clock())
        } finally {
            runCatching { image.close() }
        }
    }

    fun close() {
        runCatching { landmarker?.close() }
        landmarker = null
    }

    private fun createLandmarker(): FaceLandmarker {
        val base = BaseOptions.builder()
            .setModelAssetPath(MODEL_ASSET)
            .build()
        val options = FaceLandmarker.FaceLandmarkerOptions.builder()
            .setBaseOptions(base)
            .setRunningMode(RunningMode.IMAGE)
            .setNumFaces(2)
            .setMinFaceDetectionConfidence(0.5f)
            .setMinFacePresenceConfidence(0.5f)
            .setMinTrackingConfidence(0.5f)
            .setOutputFacialTransformationMatrixes(true)
            .build()
        return FaceLandmarker.createFromOptions(appContext, options)
    }

    // ---------- 头部姿态角 ----------

    private data class Angles(val roll: Float, val pitch: Float, val yaw: Float)

    /**
     * 优先使用 MediaPipe 的面部变换矩阵（3D 刚体变换），并保留关键点几何估计作为兜底。
     */
    private fun headAngles(pts: List<NormalizedLandmark>, matrix: FloatArray?): Angles {
        val fallback = anglesFromLandmarks(pts)
        if (matrix == null || matrix.size < 16) return fallback
        return runCatching { anglesFromMatrix(matrix, fallback) }.getOrDefault(fallback)
    }

    /**
     * MediaPipe 变换矩阵按列主序存放 4x4（Eigen 布局）：列 0 = 面部右方向，列 1 = 面部上方向，列 2 = 面部朝向。
     * 提取 roll / pitch / yaw（度）。约定（与标定/判定共用同一引擎，相对基准比较）：
     *  - roll：面部右方向在画面内的倾角（歪头）
     *  - pitch：面部上方向的前后倾角（低头 / 仰头）
     *  - yaw：面部朝向的左右转角（转头）
     */
    private fun anglesFromMatrix(m: FloatArray, fallback: Angles): Angles {
        var xx = m[0]; var xy = m[1]; var xz = m[2]
        var yx = m[4]; var yy = m[5]; var yz = m[6]
        val zx = m[8]; val zz = m[10]
        val nx = sqrt(xx * xx + xy * xy + xz * xz)
        val ny = sqrt(yx * yx + yy * yy + yz * yz)
        if (nx < 1e-6f || ny < 1e-6f) return fallback
        xx /= nx; xy /= nx; xz /= nx
        yx /= ny; yy /= ny; yz /= ny

        // y 轴相对 x 轴正交化
        val dot = xx * yx + xy * yy + xz * yz
        yx -= dot * xx; yy -= dot * xy; yz -= dot * xz
        val ny2 = sqrt(yx * yx + yy * yy + yz * yz)
        if (ny2 < 1e-6f) return fallback
        yx /= ny2; yy /= ny2; yz /= ny2

        val roll = Math.toDegrees(atan2(xy, xx).toDouble()).toFloat()
        val pitch = Math.toDegrees(asin((-yz).coerceIn(-1f, 1f).toDouble())).toFloat()
        val yaw = Math.toDegrees(atan2(-zx, zz).toDouble()).toFloat()
        return Angles(roll = roll, pitch = pitch, yaw = yaw)
    }

    /**
     * 兜底：用 3D 关键点构造面部局部坐标系。
     * 右方向 = 454 - 234，上方向 = 10 - 152；MediaPipe 的 y 向下、z 越近越负，
     * 这里统一转到 x 右 / y 上 / z 朝向相机的坐标系再取角。
     */
    private fun anglesFromLandmarks(pts: List<NormalizedLandmark>): Angles {
        if (pts.size < 468) return Angles(roll = 0f, pitch = 0f, yaw = 0f)
        val r = pts[454]
        val l = pts[234]
        val top = pts[10]
        val chin = pts[152]
        val rx = r.x() - l.x(); val ry = -(r.y() - l.y()); val rz = -(r.z() - l.z())
        val ux = top.x() - chin.x(); val uy = -(top.y() - chin.y()); val uz = -(top.z() - chin.z())
        // 虹膜连线算 roll（468 / 473 为两虹膜中心），更稳定
        val roll = if (pts.size > 473) {
            val a = pts[468]; val b = pts[473]
            val dx = b.x() - a.x()
            val dy = -(b.y() - a.y())
            Math.toDegrees(atan2(dy, dx).toDouble()).toFloat()
        } else {
            Math.toDegrees(atan2(ry, rx).toDouble()).toFloat()
        }
        val rn = sqrt(rx * rx + ry * ry + rz * rz).coerceAtLeast(1e-6f)
        val rxN = rx / rn; val ryN = ry / rn; val rzN = rz / rn
        val un = sqrt(ux * ux + uy * uy + uz * uz).coerceAtLeast(1e-6f)
        var uX = ux / un; var uY = uy / un; var uZ = uz / un
        val d = uX * rxN + uY * ryN + uZ * rzN
        uX -= d * rxN; uY -= d * ryN; uZ -= d * rzN
        val u2 = sqrt(uX * uX + uY * uY + uZ * uZ).coerceAtLeast(1e-6f)
        uX /= u2; uY /= u2; uZ /= u2
        val pitch = Math.toDegrees(asin((-uZ).coerceIn(-1f, 1f).toDouble())).toFloat()
        val yaw = Math.toDegrees(asin((-rzN).coerceIn(-1f, 1f).toDouble())).toFloat()
        return Angles(roll = roll, pitch = pitch, yaw = yaw)
    }

    // ---------- ImageProxy -> Bitmap ----------

    private fun rotateToUpright(src: Bitmap, rotationDegrees: Int): Bitmap {
        val normalized = ((rotationDegrees % 360) + 360) % 360
        if (normalized == 0) return src
        val matrix = Matrix().apply { postRotate(normalized.toFloat()) }
        val rotated = Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
        if (rotated !== src) src.recycle()
        return rotated
    }

    private fun toBitmap(image: ImageProxy): Bitmap {
        val plane = image.planes[0]
        val buffer = plane.buffer
        val width = image.width
        val height = image.height
        val pixelStride = plane.pixelStride.coerceAtLeast(1)
        val rowStride = plane.rowStride
        val rowBytes = width * pixelStride
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        buffer.rewind()
        if (rowStride == rowBytes) {
            bitmap.copyPixelsFromBuffer(buffer)
        } else {
            val tight = ByteArray(rowBytes * height)
            val row = ByteArray(rowStride)
            for (y in 0 until height) {
                buffer.get(row, 0, rowStride)
                System.arraycopy(row, 0, tight, y * rowBytes, rowBytes)
            }
            bitmap.copyPixelsFromBuffer(ByteBuffer.wrap(tight))
        }
        return bitmap
    }

    companion object {
        private const val MODEL_ASSET = "face_landmarker.task"
    }
}