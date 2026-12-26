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
 * On-device Hybrid Motion + Main Character Auto-Tracking smart reframing processor.
 *
 * Samples video frames at ~3 fps using [MediaMetadataRetriever], downscales each frame to a
 * compact 160x90 grayscale grid, and computes frame-to-frame absolute luminance difference
 * weighted across horizontal columns to locate the center of mass of movement/speed.
 *
 * When motion energy is very low (e.g. talking heads or static scenes), ML Kit Face Detection
 * runs as a secondary boost so subjects remain smoothly locked. Velocity-adaptive EMA smoothing
 * and deadzone hysteresis produce crisp FFmpeg 9:16 crop + Lanczos scale filter expressions.
 */
object SmartReframeProcessor {

    private const val DEFAULT_SAMPLE_INTERVAL_MS = 333L
    private const val DEFAULT_EMA_ALPHA = 0.28f
    private const val MAX_ADAPTIVE_ALPHA = 0.72f
    private const val DEFAULT_DEADZONE = 0.03f
    private const val MOTION_GRID_WIDTH = 160
    private const val MOTION_GRID_HEIGHT = 90
    private const val PIXEL_DIFF_THRESHOLD = 18
    private const val LOW_MOTION_ENERGY_THRESHOLD = 4.5f
    private const val HIGH_VELOCITY_DELTA = 0.18f
    private const val OUTPUT_WIDTH = 1080
    private const val OUTPUT_HEIGHT = 1920

    data class ReframeKeyframe(
        val timeSec: Double,
        val centerX: Float // Normalized horizontal center in [0f..1f]
    )

    private data class MotionEstimate(
        val centerX: Float?,
        val meanEnergy: Float
    )

    /**
     * Backward-compatible alias delegating to [analyzeSubjectMotion].
     */
    suspend fun analyzeFaces(
        videoPath: String,
        sampleIntervalMs: Long = DEFAULT_SAMPLE_INTERVAL_MS,
        emaAlpha: Float = DEFAULT_EMA_ALPHA,
        deadzone: Float = DEFAULT_DEADZONE
    ): List<ReframeKeyframe> = analyzeSubjectMotion(
        videoPath = videoPath,
        sampleIntervalMs = sampleIntervalMs,
        emaAlpha = emaAlpha,
        deadzone = deadzone
    )

    /**
     * Analyzes [videoPath] using hybrid luminance-motion center-of-mass tracking with
     * ML Kit Face Detection as a low-motion secondary boost. Returns smoothed horizontal
     * tracking keyframes sampled at ~3 fps, or an empty list if metadata cannot be read
     * or no meaningful motion/subject is detected.
     */
    suspend fun analyzeSubjectMotion(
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
            val pixels = IntArray(MOTION_GRID_WIDTH * MOTION_GRID_HEIGHT)
            var prevLuma: ByteArray? = null
            var tMs = 0L

            while (tMs <= durationMs) {
                val frame = retriever.getFrameAtTime(
                    tMs * 1000L,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC
                )
                val centerX = if (frame != null) {
                    var scaled: Bitmap? = null
                    try {
                        scaled = Bitmap.createScaledBitmap(
                            frame,
                            MOTION_GRID_WIDTH,
                            MOTION_GRID_HEIGHT,
                            false
                        )
                        val currLuma = extractGrayscaleLuma(scaled, pixels)
                        val prev = prevLuma
                        val motion = if (prev != null) {
                            computeMotionCenterOfMass(prev, currLuma)
                        } else {
                            MotionEstimate(centerX = null, meanEnergy = 0f)
                        }
                        prevLuma = currLuma

                        when {
                            motion.meanEnergy >= LOW_MOTION_ENERGY_THRESHOLD && motion.centerX != null ->
                                motion.centerX
                            else -> detectLargestFaceCenterX(detector, frame) ?: motion.centerX
                        }
                    } finally {
                        if (scaled != null && scaled !== frame && !scaled.isRecycled) {
                            scaled.recycle()
                        }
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

        // Gap-hold + velocity-adaptive EMA smoothing + deadzone hysteresis
        var heldCenterX = firstDetected.coerceIn(0f, 1f)
        var smoothedCenterX = heldCenterX
        var lastEmittedCenterX = heldCenterX
        val baseAlpha = emaAlpha.coerceIn(0.05f, 0.95f)
        val result = mutableListOf<ReframeKeyframe>()

        for ((timeSec, detectedX) in rawSamples) {
            if (detectedX != null) {
                heldCenterX = detectedX.coerceIn(0f, 1f)
            }
            val delta = abs(heldCenterX - smoothedCenterX)
            val velocityFactor = (delta / HIGH_VELOCITY_DELTA).coerceIn(0f, 1f)
            val adaptiveAlpha = baseAlpha + (MAX_ADAPTIVE_ALPHA - baseAlpha) * velocityFactor
            smoothedCenterX += adaptiveAlpha * (heldCenterX - smoothedCenterX)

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
     * Converts a scaled [bitmap] into a flat grayscale luminance array (0..255).
     */
    private fun extractGrayscaleLuma(bitmap: Bitmap, pixelBuffer: IntArray): ByteArray {
        val w = MOTION_GRID_WIDTH
        val h = MOTION_GRID_HEIGHT
        bitmap.getPixels(pixelBuffer, 0, w, 0, 0, w, h)
        val luma = ByteArray(w * h)
        for (i in pixelBuffer.indices) {
            val c = pixelBuffer[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            // Integer approximation of Rec. 601 luma
            luma[i] = ((r * 77 + g * 150 + b * 29) shr 8).toByte()
        }
        return luma
    }

    /**
     * Computes frame-to-frame absolute luminance difference weighted across horizontal columns
     * to find the center of mass of movement.
     */
    private fun computeMotionCenterOfMass(prevLuma: ByteArray, currLuma: ByteArray): MotionEstimate {
        val w = MOTION_GRID_WIDTH
        val h = MOTION_GRID_HEIGHT
        val columnEnergy = FloatArray(w)
        var totalDiff = 0.0
        var activeWeight = 0.0
        var weightedColumnSum = 0.0

        for (y in 0 until h) {
            val rowOffset = y * w
            for (x in 0 until w) {
                val idx = rowOffset + x
                val diff = abs((currLuma[idx].toInt() and 0xFF) - (prevLuma[idx].toInt() and 0xFF))
                totalDiff += diff
                if (diff >= PIXEL_DIFF_THRESHOLD) {
                    columnEnergy[x] += diff.toFloat()
                }
            }
        }

        val meanEnergy = (totalDiff / (w * h)).toFloat()
        for (x in 0 until w) {
            val energy = columnEnergy[x]
            if (energy > 0f) {
                val wVal = energy.toDouble()
                activeWeight += wVal
                weightedColumnSum += wVal * (x + 0.5) / w.toDouble()
            }
        }

        val centerX = if (activeWeight > 0.0 && meanEnergy >= LOW_MOTION_ENERGY_THRESHOLD) {
            (weightedColumnSum / activeWeight).toFloat().coerceIn(0f, 1f)
        } else {
            null
        }
        return MotionEstimate(centerX = centerX, meanEnergy = meanEnergy)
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
        // Map normalized subject center into crop left-edge offset using source width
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
