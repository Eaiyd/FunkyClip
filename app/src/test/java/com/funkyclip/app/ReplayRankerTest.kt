package com.funkyclip.app

import com.funkyclip.app.core.ReplayRanker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplayRankerTest {

    private fun buildSyntheticHeatmap(durationSec: Long, peaks: List<Long>): List<ReplayRanker.HeatmapPoint> {
        val points = mutableListOf<ReplayRanker.HeatmapPoint>()
        var t = 0.0
        val step = 10.0
        while (t < durationSec) {
            val end = (t + step).coerceAtMost(durationSec.toDouble())
            val center = (t + end) / 2.0
            val score = peaks.maxOfOrNull { p ->
                val dist = kotlin.math.abs(center - p)
                (1.0 - dist / 45.0).coerceAtLeast(0.05)
            } ?: 0.1
            points.add(ReplayRanker.HeatmapPoint(t, end, score))
            t = end
        }
        return points
    }

    private fun assertNoOverlaps(windows: List<ReplayRanker.RankedWindow>) {
        val sorted = windows.sortedBy { it.startSeconds }
        for (i in 0 until sorted.size - 1) {
            assertTrue(
                "Overlap detected between ${sorted[i]} and ${sorted[i + 1]}",
                sorted[i].endSeconds <= sorted[i + 1].startSeconds
            )
        }
    }

    @Test
    fun ranks3ClipsWithoutOverlaps() {
        val heatmap = buildSyntheticHeatmap(600, listOf(120, 300, 480))
        val res = ReplayRanker.rankTopWindows(heatmap, 600, requestedCount = 3, clipLengthSeconds = 30)
        assertEquals(3, res.windows.size)
        assertNull(res.capacityWarning)
        assertNoOverlaps(res.windows)
    }

    @Test
    fun ranks7ClipsWithoutOverlaps() {
        val heatmap = buildSyntheticHeatmap(900, listOf(90, 210, 330, 450, 570, 690, 810))
        val res = ReplayRanker.rankTopWindows(heatmap, 900, requestedCount = 7, clipLengthSeconds = 45)
        assertEquals(7, res.windows.size)
        assertNull(res.capacityWarning)
        assertNoOverlaps(res.windows)
    }

    @Test
    fun ranks15ClipsWithoutOverlaps() {
        val peaks = (1..15).map { it * 110L }
        val heatmap = buildSyntheticHeatmap(1800, peaks)
        val res = ReplayRanker.rankTopWindows(heatmap, 1800, requestedCount = 15, clipLengthSeconds = 30)
        assertEquals(15, res.windows.size)
        assertNull(res.capacityWarning)
        assertNoOverlaps(res.windows)
    }

    @Test
    fun reportsCapacityWarningWhenFewerClipsFit() {
        val heatmap = buildSyntheticHeatmap(400, listOf(60, 200, 320))
        val res = ReplayRanker.rankTopWindows(heatmap, 400, requestedCount = 10, clipLengthSeconds = 60)
        assertTrue(res.windows.size <= 6)
        assertNotNull(res.capacityWarning)
        assertTrue(res.capacityWarning!!.contains("instead of 10"))
        assertNoOverlaps(res.windows)
    }

    @Test
    fun handlesEmptyHeatmapGracefully() {
        val res = ReplayRanker.rankTopWindows(emptyList(), 300, requestedCount = 3, clipLengthSeconds = 30)
        assertTrue(res.windows.isEmpty())
        assertEquals(10, res.maxPossibleClips)
    }
}
