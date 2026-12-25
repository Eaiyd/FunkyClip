package com.funkyclip.app

import com.funkyclip.app.core.ClipSignalsAnalyzer
import com.funkyclip.app.core.ReplayRanker
import com.funkyclip.app.core.SrtHelper
import com.funkyclip.app.core.ViralScorer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FunkyClipV14Test {

    @Test
    fun chunkedTranscriptCoversEntireVideo() {
        val sb = StringBuilder()
        for (i in 0 until 200) {
            val sec = i * 5
            val m = sec / 60
            val s = sec % 60
            val em = (sec + 4) / 60
            val es = (sec + 4) % 60
            sb.append("${i + 1}\n")
            sb.append(String.format("00:%02d:%02d,000 --> 00:%02d:%02d,000\n", m, s, em, es))
            sb.append("This is a sample energetic sentence number $i with great hook value!\n\n")
        }
        val chunks = SrtHelper.buildTranscriptChunks(sb.toString(), bucketSeconds = 15L, chunkMaxChars = 1200, overlapBuckets = 1, maxChunks = 6)
        assertTrue(chunks.size >= 2)
        assertEquals(0L, chunks.first().startSeconds)
        assertTrue(chunks.last().endSeconds > 300L)
    }

    @Test
    fun parsesNeedsContextFromViralJson() {
        val raw = """
            [{"start": 10, "end": 45, "viral_score": 88, "hook_score": 90, "emotion_score": 80, "clarity_score": 92, "needs_context": true, "hook_title": "Crazy Reveal", "reason": "References earlier clip"}]
        """.trimIndent()
        val parsed = ViralScorer.parseViralScoreJson(raw, 600L)
        assertEquals(1, parsed.size)
        assertTrue(parsed[0].needsContext)
        assertEquals(88, parsed[0].viralScore)
    }

    @Test
    fun blendSignalsCombinesAllLayers() {
        val hm = listOf(ReplayRanker.HeatmapPoint(10.0, 20.0, 1.0))
        val cm = listOf(ReplayRanker.HeatmapPoint(10.0, 20.0, 0.8))
        val en = listOf(ReplayRanker.HeatmapPoint(50.0, 60.0, 0.9))
        val blended = ReplayRanker.blendSignals(120L, heatmap = hm, comments = cm, audioEnergy = en)
        assertTrue(blended.isNotEmpty())
        val firstPeak = blended.first { it.startSeconds <= 15.0 && it.endSeconds >= 15.0 }.value
        val secondPeak = blended.first { it.startSeconds <= 55.0 && it.endSeconds >= 55.0 }.value
        assertTrue(firstPeak > secondPeak)
    }

    @Test
    fun deadAirAndSentenceSnapWork() {
        val cues = listOf(
            SrtHelper.SubtitleCue(0L, 4000L, "Hello world."),
            SrtHelper.SubtitleCue(10000L, 14000L, "Whoa what a crazy twist!"),
            SrtHelper.SubtitleCue(14500L, 19000L, "Everyone lost their minds.")
        )
        val dead = ClipSignalsAnalyzer.estimateDeadAirRatio(0L, 20L, cues, gapThresholdMs = 1200L)
        assertTrue(dead > 0.2f)
        val (s, e) = ClipSignalsAnalyzer.snapToSentenceBoundaries(11L, 18L, cues, 60L, maxShiftSeconds = 4L)
        assertEquals(10L, s)
        assertEquals(19L, e)
    }
}
