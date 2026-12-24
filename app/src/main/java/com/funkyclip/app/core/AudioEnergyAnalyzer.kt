package com.funkyclip.app.core

/**
 * Pure-JVM parser converting FFmpeg per-second RMS loudness metadata into normalized
 * [ReplayRanker.HeatmapPoint] values so videos without YouTube "Most replayed" data
 * still highlight energetic moments.
 */
object AudioEnergyAnalyzer {

    private val rmsRegex = Regex("RMS_level=([-+]?[0-9]+(?:\\.[0-9]+)?|-inf)", RegexOption.IGNORE_CASE)
    private val timeRegex = Regex("pts_time:([0-9]+(?:\\.[0-9]+)?)", RegexOption.IGNORE_CASE)

    /**
     * Parses FFmpeg `ametadata=print:key=lavfi.astats.Overall.RMS_level` output into
     * 1-second normalized energy points in [0.0, 1.0].
     */
    fun parseRmsMetadata(
        ffmpegOutput: String,
        fallbackDurationSeconds: Long = 0L
    ): List<ReplayRanker.HeatmapPoint> {
        val rawSamples = mutableListOf<Pair<Double, Double>>() // (timeSec, dB)
        var currentTime = -1.0

        for (line in ffmpegOutput.lineSequence()) {
            val tMatch = timeRegex.find(line)
            if (tMatch != null) {
                currentTime = tMatch.groupValues[1].toDoubleOrNull() ?: currentTime
            }
            val rMatch = rmsRegex.find(line)
            if (rMatch != null) {
                val rawVal = rMatch.groupValues[1]
                val db = if (rawVal.equals("-inf", ignoreCase = true)) {
                    -70.0
                } else {
                    (rawVal.toDoubleOrNull() ?: -70.0).coerceIn(-70.0, 0.0)
                }
                val ts = if (currentTime >= 0.0) currentTime else rawSamples.size.toDouble()
                rawSamples.add(ts to db)
                currentTime = -1.0
            }
        }

        if (rawSamples.isEmpty()) return emptyList()

        val dbs = rawSamples.map { it.second }
        val minDb = dbs.minOrNull() ?: -70.0
        val maxDb = dbs.maxOrNull() ?: 0.0
        val span = (maxDb - minDb).coerceAtLeast(1.0)

        val points = mutableListOf<ReplayRanker.HeatmapPoint>()
        for (i in rawSamples.indices) {
            val start = rawSamples[i].first.coerceAtLeast(0.0)
            val nextStart = if (i + 1 < rawSamples.size) {
                rawSamples[i + 1].first
            } else {
                maxOf(start + 1.0, fallbackDurationSeconds.toDouble())
            }
            val end = maxOf(start + 0.5, nextStart)
            val normalized = ((rawSamples[i].second - minDb) / span).coerceIn(0.0, 1.0)
            points.add(
                ReplayRanker.HeatmapPoint(
                    startSeconds = start,
                    endSeconds = end,
                    value = normalized
                )
            )
        }
        return points
    }
}
