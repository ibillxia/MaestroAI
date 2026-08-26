package com.maestro.ai.ai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.YuvImage
import android.os.SystemClock
import android.util.Log
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import java.io.ByteArrayOutputStream
import kotlin.math.abs

/**
 * Scene analyzer - CameraX ImageAnalysis.Analyzer implementation.
 * Reused from VisionAI-Companion's VisionAnalyzer.
 *
 * Optimization:
 * 1. Extract 16x16 grayscale thumbnail from Y-plane for scene change detection (very low overhead)
 * 2. Only do full YUV->Bitmap conversion when scene actually changes
 * 3. stride-aware YUV->NV21 conversion
 * 4. Reuse ByteArrayOutputStream to reduce GC pressure
 */
class SceneAnalyzer(
    private val onFrameReady: (Bitmap) -> Unit
) : ImageAnalysis.Analyzer {

    companion object {
        private const val TAG = "SceneAnalyzer"
        private const val THUMB_SIZE = 16
        private const val CHANGE_THRESHOLD = 10.0
        private const val PIXEL_CHANGE_THR = 22
        private const val CHANGE_RATIO_THR = 0.15
        private const val MAX_BITMAP_DIM = 512
    }

    @Volatile var minIntervalMs = 2000L
    /** Force a frame through even when the scene looks static (periodic refresh). */
    @Volatile var idleRefreshMs = 8000L
    @Volatile var forceNextFrame = true

    private var lastThumb: IntArray? = null
    private var lastFullFrameMs = 0L
    private val jpegStream = ByteArrayOutputStream(65536)
    private var nv21Cache: ByteArray? = null

    @androidx.annotation.OptIn(androidx.camera.core.ExperimentalGetImage::class)
    override fun analyze(imageProxy: ImageProxy) {
        try {
            val image = imageProxy.image ?: return

            val thumb = extractYThumbnail(imageProxy)
            val now = SystemClock.elapsedRealtime()
            val timeSinceLast = now - lastFullFrameMs
            val timeOk = timeSinceLast >= minIntervalMs
            val force = forceNextFrame
            val prev = lastThumb
            val idleTooLong = timeSinceLast >= idleRefreshMs
            val sceneChanged = force || prev == null || isSceneChanged(prev, thumb)

            if (!sceneChanged && !idleTooLong) return
            if (!timeOk && !force) return

            val bitmap = imageProxyToBitmap(imageProxy)
            if (bitmap != null) {
                forceNextFrame = false
                lastThumb = thumb
                lastFullFrameMs = now
                onFrameReady(bitmap)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Frame analysis error: ${e.message}")
        } finally {
            imageProxy.close()
        }
    }

    private fun extractYThumbnail(imageProxy: ImageProxy): IntArray {
        val yPlane = imageProxy.planes[0]
        val yBuf = yPlane.buffer
        val rowStride = yPlane.rowStride
        val w = imageProxy.width
        val h = imageProxy.height
        val pixels = IntArray(THUMB_SIZE * THUMB_SIZE)
        for (ty in 0 until THUMB_SIZE) {
            val srcY = ty * h / THUMB_SIZE
            for (tx in 0 until THUMB_SIZE) {
                val srcX = tx * w / THUMB_SIZE
                val pos = srcY * rowStride + srcX
                pixels[ty * THUMB_SIZE + tx] =
                    if (pos < yBuf.limit()) yBuf.get(pos).toInt() and 0xFF else 0
            }
        }
        return pixels
    }

    private fun isSceneChanged(prev: IntArray, curr: IntArray): Boolean {
        if (prev.size != curr.size) return true
        var totalDiff = 0L
        var changed = 0
        for (i in prev.indices) {
            val d = abs(prev[i] - curr[i])
            totalDiff += d
            if (d >= PIXEL_CHANGE_THR) changed++
        }
        val avgDiff = totalDiff.toDouble() / prev.size
        val ratio = changed.toDouble() / prev.size
        return avgDiff >= CHANGE_THRESHOLD || ratio >= CHANGE_RATIO_THR
    }

    @androidx.annotation.OptIn(androidx.camera.core.ExperimentalGetImage::class)
    private fun imageProxyToBitmap(imageProxy: ImageProxy): Bitmap? {
        val image = imageProxy.image ?: return null
        val w = image.width
        val h = image.height

        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]

        val yBuf = yPlane.buffer
        val uBuf = uPlane.buffer
        val vBuf = vPlane.buffer

        val yRowStride = yPlane.rowStride
        val uvRowStride = uPlane.rowStride
        val uvPixelStride = uPlane.pixelStride

        val nv21Size = w * h * 3 / 2
        val nv21 = nv21Cache?.takeIf { it.size >= nv21Size } ?: ByteArray(nv21Size)
        nv21Cache = nv21

        var offset = 0
        if (yRowStride == w) {
            yBuf.position(0)
            yBuf.get(nv21, 0, w * h)
            offset = w * h
        } else {
            for (row in 0 until h) {
                for (col in 0 until w) {
                    nv21[offset++] = yBuf.get(row * yRowStride + col)
                }
            }
        }

        val uvH = h / 2
        val uvW = w / 2
        if (uvPixelStride == 2 && uvRowStride == w) {
            vBuf.position(0)
            val copyLen = minOf(uvH * w, vBuf.remaining())
            vBuf.get(nv21, offset, copyLen)
        } else {
            for (row in 0 until uvH) {
                for (col in 0 until uvW) {
                    val uvIdx = row * uvRowStride + col * uvPixelStride
                    nv21[offset++] = vBuf.get(uvIdx)
                    nv21[offset++] = uBuf.get(uvIdx)
                }
            }
        }

        val yuvImage = YuvImage(nv21, ImageFormat.NV21, w, h, null)
        jpegStream.reset()
        yuvImage.compressToJpeg(Rect(0, 0, w, h), 70, jpegStream)

        // Decode with inSampleSize so we never materialize the full-res bitmap
        val maxDim = maxOf(w, h)
        var inSample = 1
        while (maxDim / (inSample * 2) >= MAX_BITMAP_DIM) inSample *= 2
        val opts = BitmapFactory.Options().apply { this.inSampleSize = inSample }
        var bitmap = BitmapFactory.decodeByteArray(
            jpegStream.toByteArray(), 0, jpegStream.size(), opts
        ) ?: return null

        val rotation = imageProxy.imageInfo.rotationDegrees
        if (rotation != 0) {
            val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
            val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (rotated != bitmap) bitmap.recycle()
            bitmap = rotated
        }

        if (bitmap.width > MAX_BITMAP_DIM || bitmap.height > MAX_BITMAP_DIM) {
            val scale = MAX_BITMAP_DIM.toFloat() / maxOf(bitmap.width, bitmap.height)
            val scaled = Bitmap.createScaledBitmap(
                bitmap, (bitmap.width * scale).toInt(), (bitmap.height * scale).toInt(), true
            )
            if (scaled != bitmap) bitmap.recycle()
            bitmap = scaled
        }

        return bitmap
    }
}
