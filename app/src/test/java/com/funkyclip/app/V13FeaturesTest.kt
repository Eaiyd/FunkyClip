package com.funkyclip.app

import com.funkyclip.app.core.AppUpdateChecker
import com.funkyclip.app.core.CommentTimestampMiner
import com.funkyclip.app.core.SrtHelper
import com.funkyclip.app.core.ViralScorer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class V13FeaturesTest {

    @Test
    fun extractTimestampsFromText_parsesMmSsAndHhMmSs() {
        val times = CommentTimestampMiner.extractTimestampsFromText(
            "Best joke at 4:12 and insane ending at 1:02:05 (ignore 9:99 and 2:10:00)",
            4000L
        )
        assertEquals(listOf(252L, 3725L), times)
    }

    @Test
    fun mineMoments_boostsRepeatedAndHighLikeBuckets() {
        val moments = CommentTimestampMiner.mineMoments(
            comments = listOf(
                CommentTimestampMiner.CommentEntry("4:10 had me dying", likeCount = 100),
                CommentTimestampMiner.CommentEntry("4:12 pure gold", likeCount = 50),
                CommentTimestampMiner.CommentEntry("9:00 is nice", likeCount = 2)
            ),
            videoDurationSeconds = 800L
        )
        assertEquals(250L, moments[0].timestampSeconds)
        assertEquals(2, moments[0].mentionCount)
    }

    @Test
    fun buildCompactTranscript_bucketsAndDeduplicates() {
        val srt = """
            1
            00:00:01,000 --> 00:00:05,000
            Opening line

            2
            00:00:05,000 --> 00:00:10,000
            Opening line

            3
            00:00:20,000 --> 00:00:25,000
            Second bucket line
        """.trimIndent()
        val compact = SrtHelper.buildCompactTranscript(srt, bucketSeconds = 15L)
        assertTrue(compact.contains("[0s] Opening line"))
        assertTrue(compact.contains("[15s] Second bucket line"))
    }

    @Test
    fun parseViralScoreJson_extractsHookTitleAndSubScores() {
        val raw = """[{"start":30,"end":60,"viral_score":91,"hook_score":95,"emotion_score":84,"clarity_score":90,"hook_title":"Nobody expected this plot twist","reason":"Sharp reveal"}]"""
        val clips = ViralScorer.parseViralScoreJson(raw, 300L)
        assertEquals(1, clips.size)
        assertEquals("Nobody expected this plot twist", clips[0].hookTitle)
        assertEquals(95, clips[0].hookScore)
        assertEquals(84, clips[0].emotionScore)
        assertEquals(90, clips[0].clarityScore)
    }

    @Test
    fun appUpdateChecker_comparesSemverCorrectly() {
        assertTrue(AppUpdateChecker.isNewerVersion("v1.3.1", "1.3.0"))
        assertTrue(AppUpdateChecker.isNewerVersion("v2.0.0", "1.9.9"))
        assertFalse(AppUpdateChecker.isNewerVersion("v1.3.0", "1.3.0"))
        assertFalse(AppUpdateChecker.isNewerVersion("v1.2.9", "1.3.0"))
    }

    @Test
    fun appUpdateChecker_parsesReleaseJson() {
        val json = """{"tag_name":"v1.4.0","html_url":"https://github.com/Eaiyd/FunkyClip/releases/tag/v1.4.0","assets":[{"browser_download_url":"https://github.com/Eaiyd/FunkyClip/releases/download/v1.4.0/funkyclip.apk"}]}"""
        val info = AppUpdateChecker.parseLatestReleaseJson(json, "1.3.0")
        assertTrue(info != null && info.hasUpdate)
        assertEquals("1.4.0", info?.latestVersion)
        assertTrue(info?.apkDownloadUrl?.endsWith(".apk") == true)
    }
}
