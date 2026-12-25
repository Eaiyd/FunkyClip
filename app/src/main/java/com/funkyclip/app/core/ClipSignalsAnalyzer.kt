package com.funkyclip.app.core

/**
 * Pure-JVM analyzer for 0-token viral editing signals:
 * - Speaking pace (words per second) + passion punctuation (? / !)
 * - Sentence-boundary snapping so clips never cut mid-word
 * - Dead-air ratio detection from caption gaps
 */
object ClipSignalsAnalyzer {

    private val sentenceEndRegex = Regex("[.!?।？！][\"'”’)]*$")

    /**
     * Converts caption speaking pace & punctuation intensity into 0..1 HeatmapPoints.
     */
    fun buildSpeakingPaceSignal(
        cues: List<SrtHelper.SubtitleCue>,
        videoDurationSeconds: Long
    ): List<ReplayRanker.HeatmapPoint> {
        if (cues.isEmpty() || videoDurationSeconds <= 0L) return emptyList()
        val durationInt = videoDurationSeconds.toInt().coerceAtLeast(1)
        val raw = DoubleArray(durationInt)

        for (cue in cues) {
            val startSec = (cue.startMs / 1000L).toInt().coerceIn(0, durationInt - 1)
            val endSec = ((cue.endMs + 999L) / 1000L).toInt().coerceIn(startSec + 1, durationInt)
            val words = cue.text.split(Regex("\\s+")).count { it.isNotBlank() }
            val spanSec = (endSec - startSec).coerceAtLeast(1).toDouble()
            val wps = words.toDouble() / spanSec
            val passionBonus = (cue.text.count { it == '!' || it == '?' || it == '？' }) * 0.45
            val score = wps + passionBonus
            for (i in startSec until endSec) {
                raw[i] = maxOf(raw[i], score)
            }
        }

        val maxVal = raw.maxOrNull()?.takeIf { it > 0.0 } ?: return emptyList()
        val out = mutableListOf<ReplayRanker.HeatmapPoint>()
        val step = (durationInt / 120).coerceAtLeast(1)
        var i = 0
        while (i < durationInt) {
            val end = (i + step).coerceAtMost(durationInt)
            var sum = 0.0
            for (j in i until end) sum += raw[j]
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

    /**
     * Gently snaps [startSeconds, endSeconds] to the nearest clean subtitle boundary
     * within `maxShiftSeconds` so clips begin and end on complete thoughts.
     */
    fun snapToSentenceBoundaries(
        startSeconds: Long,
        endSeconds: Long,
        cues: List<SrtHelper.SubtitleCue>,
        videoDurationSeconds: Long,
        maxShiftSeconds: Long = 5L
    ): Pair<Long, Long> {
        if (cues.isEmpty() || endSeconds <= startSeconds) return startSeconds to endSeconds
        val safeStartMs = startSeconds * 1000L
        val safeEndMs = endSeconds * 1000L
        val shiftMs = maxShiftSeconds * 1000L

        val startCandidates = cues.filter { kotlin.math.abs(it.startMs - safeStartMs) <= shiftMs }
        val snappedStartSec = startCandidates
            .minByOrNull { cue ->
                val dist = kotlin.math.abs(cue.startMs - safeStartMs)
                // Prefer cues right after a sentence end or a pause
                val prevCue = cues.getOrNull(cues.indexOf(cue) - 1)
                val cleanBreak = prevCue == null ||
                    (cue.startMs - prevCue.endMs) >= 350L ||
                    sentenceEndRegex.containsMatchIn(prevCue.text.trim())
                if (cleanBreak) dist / 2L else dist
            }
            ?.let { it.startMs / 1000L }
            ?: startSeconds

        val endCandidates = cues.filter { kotlin.math.abs(it.endMs - safeEndMs) <= shiftMs }
        val snappedEndSec = endCandidates
            .minByOrNull { cue ->
                val dist = kotlin.math.abs(cue.endMs - safeEndMs)
                val endsSentence = sentenceEndRegex.containsMatchIn(cue.text.trim())
                if (endsSentence) dist / 2L else dist
            }
            ?.let { (it.endMs + 400L) / 1000L }
            ?: endSeconds

        var finalStart = snappedStartSec.coerceIn(0L, (videoDurationSeconds - ClipValidator.MIN_CLIP_SECONDS).coerceAtLeast(0L))
        var finalEnd = snappedEndSec.coerceIn(finalStart + ClipValidator.MIN_CLIP_SECONDS, videoDurationSeconds.coerceAtLeast(finalStart + ClipValidator.MIN_CLIP_SECONDS))
        if (finalEnd - finalStart > ClipValidator.MAX_CLIP_SECONDS) {
            finalEnd = finalStart + ClipValidator.MAX_CLIP_SECONDS
        }
        if (finalStart > finalEnd - ClipValidator.MIN_CLIP_SECONDS) {
            finalStart = startSeconds
            finalEnd = endSeconds
        }
        return finalStart to finalEnd
    }

    /**
     * Estimates fraction of dead air (silent gaps >= 1.2s between captions) inside [startSeconds, endSeconds].
     */
    fun estimateDeadAirRatio(
        startSeconds: Long,
        endSeconds: Long,
        cues: List<SrtHelper.SubtitleCue>,
        gapThresholdMs: Long = 1200L
    ): Float {
        if (cues.isEmpty() || endSeconds <= startSeconds) return 0f
        val startMs = startSeconds * 1000L
        val endMs = endSeconds * 1000L
        val totalMs = (endMs - startMs).coerceAtLeast(1L)
        val inWindow = cues.filter { it.endMs > startMs && it.startMs < endMs }
            .sortedBy { it.startMs }
        if (inWindow.isEmpty()) return 0f

        var deadMs = 0L
        var cursor = startMs
        for (cue in inWindow) {
            val cs = cue.startMs.coerceAtLeast(startMs)
            val ce = cue.endMs.coerceAtMost(endMs)
            val gap = cs - cursor
            if (gap >= gapThresholdMs) deadMs += gap
            cursor = maxOf(cursor, ce)
        }
        val tailGap = endMs - cursor
        if (tailGap >= gapThresholdMs) deadMs += tailGap

        return (deadMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
    }
}
