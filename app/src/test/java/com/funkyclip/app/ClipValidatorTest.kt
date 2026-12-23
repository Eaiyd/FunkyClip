package com.funkyclip.app

import com.funkyclip.app.core.ClipValidator
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipValidatorTest {

    @Test
    fun acceptsValidClipRange() {
        val result = ClipValidator.validateRange(startSeconds = 10, endSeconds = 40, videoDurationSeconds = 120)
        assertTrue(result.isValid)
    }

    @Test
    fun rejectsInvalidRanges() {
        assertFalse(ClipValidator.validateRange(30, 30, 120).isValid)
        assertFalse(ClipValidator.validateRange(50, 20, 120).isValid)
        assertFalse(ClipValidator.validateRange(100, 130, 120).isValid)
        assertFalse(ClipValidator.validateRange(0, 10, 120).isValid)
        assertFalse(ClipValidator.validateRange(0, 100, 120).isValid)
    }

    @Test
    fun detectsOverlapsInMultiClipList() {
        val clips = listOf(
            ClipValidator.RangeEntry("a", 1, 10, 40),
            ClipValidator.RangeEntry("b", 2, 35, 65),
            ClipValidator.RangeEntry("c", 3, 100, 130)
        )
        val errors = ClipValidator.validateClipList(clips, 200)
        assertNotNull(errors["a"])
        assertNotNull(errors["b"])
        assertNull(errors["c"])
        assertTrue(errors["a"]!!.contains("Clip #2"))
    }

    @Test
    fun findsNextFreeSlotWithoutOverlap() {
        val clips = listOf(
            ClipValidator.RangeEntry("a", 1, 0, 30),
            ClipValidator.RangeEntry("b", 2, 60, 90)
        )
        val slot = ClipValidator.findNextFreeSlot(clips, 200, preferredLength = 30)
        assertNotNull(slot)
        assertTrue(slot!!.first == 30L && slot.second == 60L)
    }

    @Test
    fun sanitizesOutputFileNameWithRatioTag() {
        val name = ClipValidator.buildOutputFileName(
            title = "My Cool Video!! / Test: Part 1",
            videoId = "dQw4w9WgXcQ",
            clipNumber = 2,
            startSeconds = 15,
            endSeconds = 60,
            isVerticalCrop = true
        )
        assertTrue(name.startsWith("FunkyClip_2_"))
        assertTrue(name.endsWith("_9x16.mp4"))
        assertFalse(name.contains("/"))
        assertFalse(name.contains(":"))
    }
}
