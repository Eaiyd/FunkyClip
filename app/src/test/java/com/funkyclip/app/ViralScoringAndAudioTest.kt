package com.funkyclip.app

import com.funkyclip.app.core.AudioEnergyAnalyzer
import com.funkyclip.app.core.SrtHelper
import com.funkyclip.app.core.ViralScorer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ViralScoringAndAudioTest {

    @Test
    fun normalizeBaseUrl_addsV1WhenMissing() {
        assertEquals("https://api.deepseek.com/v1", ViralScorer.normalizeBaseUrl("https://api.deepseek.com"))
        assertEquals("https://api.deepseek.com/v1", ViralScorer.normalizeBaseUrl("https://api.deepseek.com/v1/"))
        assertEquals("https://openrouter.ai/api/v1", ViralScorer.normalizeBaseUrl("https://openrouter.ai/api/v1"))
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/openai",
            ViralScorer.normalizeBaseUrl("https://generativelanguage.googleapis.com/v1beta/openai")
        )
    }

    @Test
    fun parseModelsResponse_extractsSortedDistinctIds() {
        val json = """{"data":[{"id":"deepseek-reasoner"},{"id":"deepseek-chat"},{"id":"deepseek-chat"}]}"""
        val models = ViralScorer.parseModelsResponse(json)
        assertEquals(listOf("deepseek-chat", "deepseek-reasoner"), models)
    }

    @Test
    fun parseViralScoreJson_handlesMarkdownFenceAndSortsByScore() {
        val raw = """
            ```json
            [
              {"start": 10, "end": 40, "viral_score": 72, "reason": "Nice story"},
              {"start": 90, "end": 120, "viral_score": 94, "reason": "Strong opening hook"}
            ]
            ```
        """.trimIndent()
        val clips = ViralScorer.parseViralScoreJson(raw, 300L)
        assertEquals(2, clips.size)
        assertEquals(94, clips[0].viralScore)
        assertEquals(90L, clips[0].startSeconds)
        assertEquals(72, clips[1].viralScore)
    }

    @Test
    fun parseRmsMetadata_normalizesValuesBetweenZeroAndOne() {
        val output = """
            frame:0    pts:0       pts_time:0
            lavfi.astats.Overall.RMS_level=-40.0
            frame:1    pts:8000    pts_time:1
            lavfi.astats.Overall.RMS_level=-20.0
            frame:2    pts:16000   pts_time:2
            lavfi.astats.Overall.RMS_level=-10.0
        """.trimIndent()
        val pts = AudioEnergyAnalyzer.parseRmsMetadata(output, 3L)
        assertEquals(3, pts.size)
        assertEquals(0.0, pts[0].value, 0.001)
        assertEquals(1.0, pts[2].value, 0.001)
        assertTrue(pts[1].value in 0.6..0.7)
    }

    @Test
    fun extractWindowText_deduplicatesAndFiltersByWindow() {
        val srt = """
            1
            00:00:05,000 --> 00:00:10,000
            Outside before

            2
            00:00:20,000 --> 00:00:25,000
            Hello everyone

            3
            00:00:25,000 --> 00:00:30,000
            Hello everyone

            4
            00:00:30,000 --> 00:00:35,000
            Big reveal here

            5
            00:01:20,000 --> 00:01:25,000
            Outside after
        """.trimIndent()
        val text = SrtHelper.extractWindowText(srt, 18L, 40L)
        assertEquals("Hello everyone Big reveal here", text)
    }
}
