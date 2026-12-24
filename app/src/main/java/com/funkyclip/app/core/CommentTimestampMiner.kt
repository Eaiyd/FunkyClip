package com.funkyclip.app.core

import kotlin.math.ln

/**
 * Pure-JVM miner that extracts YouTube comment timestamps (e.g. "4:12", "1:05:30")
 * and converts them into weighted heatmap boost points (0 tokens).
 */
object CommentTimestampMiner {

    data class CommentEntry(
        val text: String,
        val likeCount: Long = 0L
    )

    data class MinedMoment(
        val timestampSeconds: Long,
        val weight: Double,
        val mentionCount: Int
    )

    private val timestampRegex = Regex("\\b(?:(\\d{1,2}):)?(\\d{1,2}):(\\d{2})\\b")

    fun extractTimestampsFromText(text: String, videoDurationSeconds: Long): List<Long> {
        if (text.isBlank()) return emptyList()
        return timestampRegex.findAll(text).mapNotNull { match ->
            val h = match.groupValues[1].toLongOrNull() ?: 0L
            val m = match.groupValues[2].toLongOrNull() ?: return@mapNotNull null
            val s = match.groupValues[3].toLongOrNull() ?: return@mapNotNull null
            if (s >= 60L || (h > 0L && m >= 60L)) return@mapNotNull null
            val total = h * 3600L + m * 60L + s
            if (videoDurationSeconds > 0L && total >= videoDurationSeconds) null else total
        }.distinct().toList()
    }

    fun mineMoments(
        comments: List<CommentEntry>,
        videoDurationSeconds: Long
    ): List<MinedMoment> {
        if (comments.isEmpty()) return emptyList()
        // Group timestamps into 10-second buckets so "4:10" and "4:14" reinforce each other
        val bucketWeight = mutableMapOf<Long, Double>()
        val bucketCount = mutableMapOf<Long, Int>()

        for (comment in comments) {
            val times = extractTimestampsFromText(comment.text, videoDurationSeconds)
            if (times.isEmpty()) continue
            val weight = 1.0 + ln((comment.likeCount.coerceAtLeast(0L) + 2L).toDouble())
            for (ts in times) {
                val bucket = (ts / 10L) * 10L
                bucketWeight[bucket] = (bucketWeight[bucket] ?: 0.0) + weight
                bucketCount[bucket] = (bucketCount[bucket] ?: 0) + 1
            }
        }

        return bucketWeight.entries
            .map { (ts, w) ->
                MinedMoment(
                    timestampSeconds = ts,
                    weight = w,
                    mentionCount = bucketCount[ts] ?: 1
                )
            }
            .sortedByDescending { it.weight }
    }

    fun toHeatmapPoints(
        moments: List<MinedMoment>,
        videoDurationSeconds: Long,
        clipLengthSeconds: Long
    ): List<ReplayRanker.HeatmapPoint> {
        if (moments.isEmpty() || videoDurationSeconds <= 0L) return emptyList()
        val maxWeight = moments.maxOfOrNull { it.weight }?.coerceAtLeast(0.001) ?: 1.0
        val winLen = clipLengthSeconds.coerceIn(15L, 90L)
        return moments.map { m ->
            val start = (m.timestampSeconds - 5L).coerceAtLeast(0L).toDouble()
            val end = (start + winLen).coerceAtMost(videoDurationSeconds.toDouble())
            ReplayRanker.HeatmapPoint(
                startSeconds = start,
                endSeconds = maxOf(start + 1.0, end),
                value = (m.weight / maxWeight).coerceIn(0.0, 1.0)
            )
        }
    }

    /**
     * Merges a base signal (Most Replayed heatmap or FFmpeg audio energy) with
     * comment-timestamp boost points into a single unified ranking signal.
     */
    fun mergeSignals(
        base: List<ReplayRanker.HeatmapPoint>,
        commentBoost: List<ReplayRanker.HeatmapPoint>,
        videoDurationSeconds: Long,
        boostWeight: Double = 0.45
    ): List<ReplayRanker.HeatmapPoint> {
        if (base.isEmpty()) return commentBoost
        if (commentBoost.isEmpty()) return base
        val durationInt = videoDurationSeconds.toInt().coerceAtLeast(1)
        val arr = DoubleArray(durationInt)

        for (p in base) {
            val s = p.startSeconds.toInt().coerceIn(0, durationInt - 1)
            val e = kotlin.math.ceil(p.endSeconds).toInt().coerceIn(s + 1, durationInt)
            for (i in s until e) {
                arr[i] = maxOf(arr[i], p.value.coerceIn(0.0, 1.0))
            }
        }
        for (p in commentBoost) {
            val s = p.startSeconds.toInt().coerceIn(0, durationInt - 1)
            val e = kotlin.math.ceil(p.endSeconds).toInt().coerceIn(s + 1, durationInt)
            for (i in s until e) {
                arr[i] = (arr[i] + p.value.coerceIn(0.0, 1.0) * boostWeight).coerceAtMost(1.5)
            }
        }
        val maxVal = arr.maxOrNull()?.coerceAtLeast(1.0) ?: 1.0
        val out = mutableListOf<ReplayRanker.HeatmapPoint>()
        var i = 0
        val step = (durationInt / 120).coerceAtLeast(1)
        while (i < durationInt) {
            val end = (i + step).coerceAtMost(durationInt)
            var sum = 0.0
            for (j in i until end) sum += arr[j]
            out.add(
                ReplayRanker.HeatmapPoint(
                    startSeconds = i.toDouble(),
                    endSeconds = end.toDouble(),
                    value = (sum / (end - i) / maxVal).coerceIn(0.0, 1.0)
                )
            )
            i = end
        }
        return out
    }
}
