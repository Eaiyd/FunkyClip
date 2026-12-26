package com.funkyclip.app.data

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * On-device AI Face-Track smart reframing processor.
 *
 * Samples video frames at ~2 fps using [MediaMetadataRetriever], runs ML Kit Face Detection
 * in fast mode, tracks the largest detected face, applies gap-hold + EMA smoothing + deadzone
 * hysteresis, and produces a crisp FFmpeg 9:16 crop + Lanczos scale filter expression.
 */
object SmartReframeProcessor {

    private const val DEFAULT_SAMPLE_INTERVAL_MS = 500L
    private const val DEFAULT_EMA_ALPHA = 0.28f
    private const val DEFAULT_DEADZONE = 0.03f
    private const val OUTPUT_WIDTH = 1080
    private const val OUTPUT_HEIGHT = 1920

    data class ReframeKeyframe(
        val timeSec: Double,
        val centerX: Float // Normalized horizontal center in [0f..1f]
    )

    /**
     * Analyzes [videoPath] and returns smoothed horizontal face-tracking keyframes
     * sampled roughly twice per second. Returns an empty list if no faces are detected
     * or metadata cannot be read.
     */
    suspend fun analyzeFaces(
        videoPath: String,
        sampleIntervalMs: Long = DEFAULT_SAMPLE_INTERVAL_MS,
        emaAlpha: Float = DEFAULT_EMA_ALPHA,
        deadzone: Float = DEFAULT_DEADZONE
    ): List<ReframeKeyframe> = withContext(Dispatchers.IO) {
        val options = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setContourMode(FaceDetectorOptions.CONTOUR_MODE_NONE)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_NONE)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_NONE)
            .build()

        val detector = FaceDetection.getClient(options)
        val retriever = MediaMetadataRetriever()
        val rawSamples = mutableListOf<Pair<Double, Float?>>()

        try {
            retriever.setDataSource(videoPath)
            val durationMs = retriever
                .extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?: return@withContext emptyList()

            if (durationMs <= 0L) return@withContext emptyList()

            val intervalMs = sampleIntervalMs.coerceAtLeast(100L)
            var tMs = 0L
            while (tMs <= durationMs) {
                val frame = retriever.getFrameAtTime(
                    tMs * 1000L,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC
                )
                val centerX = if (frame != null) {
                    try {
                        detectLargestFaceCenterX(detector, frame)
                    } finally {
                        if (!frame.isRecycled) frame.recycle()
                    }
                } else {
                    null
                }
                rawSamples.add((tMs / 1000.0) to centerX)
                tMs += intervalMs
            }
        } catch (_: Exception) {
            return@withContext emptyList()
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
                // Ignore release errors
            }
            try {
                detector.close()
            } catch (_: Exception) {
                // Ignore close errors
            }
        }

        val firstDetected = rawSamples.firstNotNullOfOrNull { it.second }
            ?: return@withContext emptyList()

        // Gap-hold + EMA smoothing + deadzone to eliminate jittery panning
        var heldCenterX = firstDetected.coerceIn(0f, 1f)
        var smoothedCenterX = heldCenterX
        var lastEmittedCenterX = heldCenterX
        val result = mutableListOf<ReframeKeyframe>()

        for ((timeSec, detectedX) in rawSamples) {
            if (detectedX != null) {
                heldCenterX = detectedX.coerceIn(0f, 1f)
            }
            smoothedCenterX += emaAlpha * (heldCenterX - smoothedCenterX)
            if (result.isEmpty() || abs(smoothedCenterX - lastEmittedCenterX) >= deadzone) {
                lastEmittedCenterX = smoothedCenterX.coerceIn(0f, 1f)
                result.add(ReframeKeyframe(timeSec = timeSec, centerX = lastEmittedCenterX))
            }
        }

        // Ensure final timestamp is represented when the last sample moved or stayed held
        val lastRawTime = rawSamples.last().first
        if (result.isNotEmpty() && result.last().timeSec < lastRawTime) {
            result.add(ReframeKeyframe(timeSec = lastRawTime, centerX = lastEmittedCenterX))
        }

        result
    }

    /**
     * Builds a crisp FFmpeg 9:16 crop + Lanczos scale filter string using [keyframes].
     * Falls back cleanly to a centered 9:16 crop if [keyframes] is empty or dimensions are invalid.
     */
    fun buildCropFilter(
        keyframes: List<ReframeKeyframe>,
        sourceWidth: Int,
        sourceHeight: Int
    ): String {
        val scaleFilter = "scale=$OUTPUT_WIDTH:$OUTPUT_HEIGHT:flags=lanczos"
        if (sourceWidth <= 0 || sourceHeight <= 0) {
            return "crop=ih*9/16:ih:(iw-ih*9/16)/2:0,$scaleFilter"
        }

        // Compute target 9:16 crop rectangle within source frame (even dimensions for codecs)
        val targetAspect = 9.0 / 16.0
        val sourceAspect = sourceWidth.toDouble() / sourceHeight.toDouble()

        val cropW: Int
        val cropH: Int
        if (sourceAspect > targetAspect) {
            cropH = makeEven(sourceHeight)
            cropW = makeEven((cropH * targetAspect).roundToInt()).coerceAtMost(sourceWidth)
        } else {
            cropW = makeEven(sourceWidth)
            cropH = makeEven((cropW / targetAspect).roundToInt()).coerceAtMost(sourceHeight)
        }

        val maxOffsetX = (sourceWidth - cropW).coerceAtLeast(0)
        val offsetY = ((sourceHeight - cropH) / 2).coerceAtLeast(0)

        if (maxOffsetX == 0 || keyframes.isEmpty()) {
            val centeredX = maxOffsetX / 2
            return "crop=$cropW:$cropH:$centeredX:$offsetY,$scaleFilter"
        }

        val sorted = keyframes.sortedBy { it.timeSec }
        if (sorted.size == 1) {
            val x = pixelOffsetX(sorted.first().centerX, cropW, maxOffsetX)
            return "crop=$cropW:$cropH:$x:$offsetY,$scaleFilter"
        }

        // Build piecewise linear interpolation expression over t (seconds)
        val expr = buildPiecewiseExpression(sorted, cropW, maxOffsetX)
        return "crop=$cropW:$cropH:'$expr':$offsetY,$scaleFilter"
    }

    private fun buildPiecewiseExpression(
        sorted: List<ReframeKeyframe>,
        cropW: Int,
        maxOffsetX: Int
    ): String {
        val lastIndex = sorted.lastIndex
        var expr = pixelOffsetX(sorted[lastIndex].centerX, cropW, maxOffsetX).toString()

        for (i in lastIndex - 1 downTo 0) {
            val a = sorted[i]
            val b = sorted[i + 1]
            val t0 = formatNum(a.timeSec)
            val t1 = formatNum(b.timeSec)
            val dt = (b.timeSec - a.timeSec).coerceAtLeast(0.001)
            val x0 = pixelOffsetX(a.centerX, cropW, maxOffsetX)
            val x1 = pixelOffsetX(b.centerX, cropW, maxOffsetX)
            val segment = if (x0 == x1) {
                "$x0"
            } else {
                "$x0+(${x1 - x0})*(t-$t0)/${formatNum(dt)}"
            }
            expr = "if(lt(t,$t1),$segment,$expr)"
        }

        val firstT = formatNum(sorted.first().timeSec)
        val firstX = pixelOffsetX(sorted.first().centerX, cropW, maxOffsetX)
        return "clip(if(lt(t,$firstT),$firstX,$expr),0,$maxOffsetX)"
    }

    private fun pixelOffsetX(centerX: Float, cropW: Int, maxOffsetX: Int): Int {
        // Map normalized face center into crop left-edge offset using source width
        val sourceW = maxOffsetX + cropW
        val rawLeft = (centerX.coerceIn(0f, 1f) * sourceW - cropW / 2f).roundToInt()
        return rawLeft.coerceIn(0, maxOffsetX)
    }

    private fun makeEven(value: Int): Int {
        val coerced = value.coerceAtLeast(2)
        return if (coerced % 2 == 0) coerced else coerced - 1
    }

    private fun formatNum(value: Double): String = String.format(Locale.US, "%.3f", value)

    private suspend fun detectLargestFaceCenterX(
        detector: FaceDetector,
        bitmap: Bitmap
    ): Float? = suspendCancellableCoroutine { cont ->
        val image = InputImage.fromBitmap(bitmap, 0)
        val width = bitmap.width.toFloat().coerceAtLeast(1f)

        detector.process(image)
            .addOnSuccessListener { faces ->
                if (!cont.isActive) return@addOnSuccessListener
                val largest = faces.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() }
                val centerX = largest?.boundingBox?.exactCenterX()?.div(width)?.coerceIn(0f, 1f)
                cont.resume(centerX)
            }
            .addOnFailureListener {
                if (cont.isActive) cont.resume(null)
            }
    }
}
