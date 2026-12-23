package com.funkyclip.app.core

/**
 * Pure-JVM sliding-window ranker for YouTube "Most replayed" heatmap data.
 *
 * Algorithm:
 * 1. Sample/integrate heatmap intensity into 1-second buckets covering [0, durationSeconds).
 * 2. Use a prefix sum array so any window average [s, s + clipLength) computes in O(1).
 * 3. Repeatedly pick the highest-average window that does not overlap any chosen range,
 *    block that range, and continue until `requestedCount` clips are selected or no space remains.
 */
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

    /**
     * Computes the maximum number of non-overlapping clips of `clipLengthSeconds`
     * that can fit inside a video of `videoDurationSeconds`.
     */
    fun maxClipsThatFit(videoDurationSeconds: Long, clipLengthSeconds: Long): Int {
        if (videoDurationSeconds <= 0L || clipLengthSeconds <= 0L) return 0
        return (videoDurationSeconds / clipLengthSeconds).toInt()
    }

    /**
     * Builds a beginner-friendly warning string if fewer clips fit than requested.
     */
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

        // Fill per-second replay intensity buckets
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
            if (weights[i] > 1) {
                buckets[i] /= weights[i].toDouble()
            }
        }

        // Prefix sum for O(1) window average calculation
        val prefix = DoubleArray(durationInt + 1)
        for (i in 0 until durationInt) {
            prefix[i + 1] = prefix[i] + buckets[i]
        }

        val blocked = BooleanArray(durationInt)
        val chosen = mutableListOf<RankedWindow>()
        val lastStart = durationInt - lengthInt

        while (chosen.size < safeRequested) {
            var bestStart = -1
            var bestAvg = -1.0

            var s = 0
            while (s <= lastStart) {
                // Fast check for overlap with any blocked second inside [s, s + lengthInt)
                var blockedAt = -1
                for (i in s until (s + lengthInt)) {
                    if (blocked[i]) {
                        blockedAt = i
                        break
                    }
                }
                if (blockedAt != -1) {
                    // Jump directly past the blocked second
                    s = blockedAt + 1
                    continue
                }

                val sum = prefix[s + lengthInt] - prefix[s]
                val avg = sum / lengthInt.toDouble()
                if (avg > bestAvg) {
                    bestAvg = avg
                    bestStart = s
                }
                s++
            }

            if (bestStart == -1) break

            for (i in bestStart until (bestStart + lengthInt)) {
                blocked[i] = true
            }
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

        // Sort chronologically so the clip list matches timeline order left-to-right
        return RankingResult(
            windows = chosen.sortedBy { it.startSeconds },
            maxPossibleClips = maxFit,
            capacityWarning = warning
        )
    }

    /**
     * Generates evenly spaced fallback clips when a video has no replay heatmap data.
     */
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
        } else {
            0L
        }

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
            capacityWarning = buildCapacityWarning(
                requestedCount = safeRequested,
                actualCount = windows.size,
                clipLengthSeconds = safeLength,
                videoDurationSeconds = videoDurationSeconds
            )
        )
    }
}
