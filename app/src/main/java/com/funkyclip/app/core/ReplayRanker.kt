package com.funkyclip.app.core

object ReplayRanker {

    data class HeatmapPoint(
        val startSeconds: Double,
        val endSeconds: Double,
        val value: Double
    )

    data class RankedWindow(
        val startSeconds: Long,
        val endSeconds: Long,
        val averageScore: Double
    )

    data class RankingResult(
        val windows: List<RankedWindow>,
        val maxPossibleClips: Int,
        val capacityWarning: String?
    )

    fun maxClipsThatFit(videoDurationSeconds: Long, clipLengthSeconds: Long): Int {
        if (videoDurationSeconds <= 0L || clipLengthSeconds <= 0L) return 0
        return (videoDurationSeconds / clipLengthSeconds).toInt()
    }

    fun buildCapacityWarning(
        requestedCount: Int,
        actualCount: Int,
        clipLengthSeconds: Long,
        videoDurationSeconds: Long
    ): String? {
        if (requestedCount <= 0 || actualCount >= requestedCount) return null
        val formattedVideoLen = TimeUtils.formatTimestamp(videoDurationSeconds)
        return if (actualCount == 0) {
            "This $formattedVideoLen video is shorter than ${clipLengthSeconds}s. Choose a shorter clip length."
        } else {
            "Only $actualCount non-overlapping ${clipLengthSeconds}s clip${if (actualCount == 1) "" else "s"} fit in this $formattedVideoLen video. Showing $actualCount instead of $requestedCount."
        }
    }

    /**
     * Blends Heatmap, Comments, Audio Energy, and Speaking Pace into one normalized 0..1 curve.
     */
    fun blendSignals(
        videoDurationSeconds: Long,
        heatmap: List<HeatmapPoint> = emptyList(),
        comments: List<HeatmapPoint> = emptyList(),
        audioEnergy: List<HeatmapPoint> = emptyList(),
        speakingPace: List<HeatmapPoint> = emptyList()
    ): List<HeatmapPoint> {
        if (videoDurationSeconds <= 0L) return emptyList()
        if (heatmap.isEmpty() && comments.isEmpty() && audioEnergy.isEmpty() && speakingPace.isEmpty()) {
            return emptyList()
        }
        val durationInt = videoDurationSeconds.toInt().coerceAtLeast(1)
        val arr = DoubleArray(durationInt)

        fun addLayer(points: List<HeatmapPoint>, weight: Double) {
            if (points.isEmpty() || weight <= 0.0) return
            for (p in points) {
                val s = p.startSeconds.toInt().coerceIn(0, durationInt - 1)
                val e = kotlin.math.ceil(p.endSeconds).toInt().coerceIn(s + 1, durationInt)
                val v = p.value.coerceIn(0.0, 1.0) * weight
                for (i in s until e) {
                    arr[i] += v
                }
            }
        }

        addLayer(heatmap, 0.50)
        addLayer(comments, 0.30)
        addLayer(audioEnergy, 0.20)
        addLayer(speakingPace, 0.15)

        val maxVal = arr.maxOrNull()?.takeIf { it > 0.0 } ?: return emptyList()
        val out = mutableListOf<HeatmapPoint>()
        val step = (durationInt / 120).coerceAtLeast(1)
        var i = 0
        while (i < durationInt) {
            val end = (i + step).coerceAtMost(durationInt)
            var sum = 0.0
            for (j in i until end) sum += arr[j]
            out.add(
                HeatmapPoint(
                    startSeconds = i.toDouble(),
                    endSeconds = end.toDouble(),
                    value = (sum / (end - i) / maxVal).coerceIn(0.0, 1.0)
                )
            )
            i = end
        }
        return out
    }

    fun rankTopWindows(
        heatmap: List<HeatmapPoint>,
        videoDurationSeconds: Long,
        requestedCount: Int,
        clipLengthSeconds: Long
    ): RankingResult {
        val safeRequested = requestedCount.coerceAtLeast(1)
        val safeLength = clipLengthSeconds.coerceIn(
            ClipValidator.MIN_CLIP_SECONDS,
            ClipValidator.MAX_CLIP_SECONDS
        )
        val maxFit = maxClipsThatFit(videoDurationSeconds, safeLength)

        if (videoDurationSeconds < safeLength) {
            return RankingResult(
                windows = emptyList(),
                maxPossibleClips = 0,
                capacityWarning = buildCapacityWarning(safeRequested, 0, safeLength, videoDurationSeconds)
            )
        }

        if (heatmap.isEmpty()) {
            return RankingResult(
                windows = emptyList(),
                maxPossibleClips = maxFit,
                capacityWarning = null
            )
        }

        val durationInt = videoDurationSeconds.toInt()
        val lengthInt = safeLength.toInt()

        val buckets = DoubleArray(durationInt)
        val weights = IntArray(durationInt)
        for (point in heatmap) {
            val startIdx = point.startSeconds.toInt().coerceIn(0, durationInt - 1)
            val endIdx = kotlin.math.ceil(point.endSeconds).toInt().coerceIn(startIdx + 1, durationInt)
            val score = point.value.coerceAtLeast(0.0)
            for (i in startIdx until endIdx) {
                buckets[i] += score
                weights[i] += 1
            }
        }
        for (i in 0 until durationInt) {
            if (weights[i] > 1) buckets[i] /= weights[i].toDouble()
        }

        val prefix = DoubleArray(durationInt + 1)
        for (i in 0 until durationInt) prefix[i + 1] = prefix[i] + buckets[i]

        val blocked = BooleanArray(durationInt)
        val chosen = mutableListOf<RankedWindow>()
        val lastStart = durationInt - lengthInt

        while (chosen.size < safeRequested) {
            var bestStart = -1
            var bestAvg = -1.0

            var s = 0
            while (s <= lastStart) {
                var blockedAt = -1
                for (i in s until (s + lengthInt)) {
                    if (blocked[i]) {
                        blockedAt = i
                        break
                    }
                }
                if (blockedAt != -1) {
                    s = blockedAt + 1
                    continue
                }

                val avg = (prefix[s + lengthInt] - prefix[s]) / lengthInt.toDouble()
                if (avg > bestAvg) {
                    bestAvg = avg
                    bestStart = s
                }
                s++
            }

            if (bestStart == -1) break
            for (i in bestStart until (bestStart + lengthInt)) blocked[i] = true
            chosen.add(
                RankedWindow(
                    startSeconds = bestStart.toLong(),
                    endSeconds = (bestStart + lengthInt).toLong(),
                    averageScore = bestAvg.coerceAtLeast(0.0)
                )
            )
        }

        val warning = buildCapacityWarning(
            requestedCount = safeRequested,
            actualCount = chosen.size,
            clipLengthSeconds = safeLength,
            videoDurationSeconds = videoDurationSeconds
        )

        return RankingResult(
            windows = chosen.sortedBy { it.startSeconds },
            maxPossibleClips = maxFit,
            capacityWarning = warning
        )
    }

    fun generateManualStarterWindows(
        videoDurationSeconds: Long,
        requestedCount: Int,
        clipLengthSeconds: Long
    ): RankingResult {
        val safeRequested = requestedCount.coerceAtLeast(1)
        val safeLength = clipLengthSeconds.coerceIn(
            ClipValidator.MIN_CLIP_SECONDS,
            ClipValidator.MAX_CLIP_SECONDS
        )
        val maxFit = maxClipsThatFit(videoDurationSeconds, safeLength)
        val targetCount = minOf(safeRequested, maxFit)

        if (targetCount <= 0) {
            return RankingResult(
                windows = emptyList(),
                maxPossibleClips = 0,
                capacityWarning = buildCapacityWarning(safeRequested, 0, safeLength, videoDurationSeconds)
            )
        }

        val gap = if (targetCount > 1) {
            (videoDurationSeconds - targetCount * safeLength) / (targetCount + 1)
        } else 0L

        val windows = mutableListOf<RankedWindow>()
        var cursor = gap.coerceAtLeast(0L)
        for (i in 0 until targetCount) {
            val end = (cursor + safeLength).coerceAtMost(videoDurationSeconds)
            if (end - cursor >= ClipValidator.MIN_CLIP_SECONDS) {
                windows.add(RankedWindow(cursor, end, 0.0))
            }
            cursor = end + gap.coerceAtLeast(0L)
        }

        return RankingResult(
            windows = windows,
            maxPossibleClips = maxFit,
            capacityWarning = buildCapacityWarning(safeRequested, windows.size, safeLength, videoDurationSeconds)
        )
    }
}
