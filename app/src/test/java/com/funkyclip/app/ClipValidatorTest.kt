package com.funkyclip.app

import com.funkyclip.app.core.ClipValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun sanitizesOutputFileName() {
        val name = ClipValidator.buildOutputFileName(
            title = "My Cool Video!! / Test: Part 1",
            videoId = "dQw4w9WgXcQ",
            startSeconds = 15,
            endSeconds = 60
        )
        assertTrue(name.startsWith("FunkyClip_"))
        assertTrue(name.endsWith("_00-15_to_01-00.mp4"))
        assertFalse(name.contains("/"))
        assertFalse(name.contains(":"))
    }
}
