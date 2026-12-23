package com.funkyclip.app

import com.funkyclip.app.core.SrtHelper
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SrtHelperTest {
    @Test
    fun trimSrt_shiftsAndFiltersCues() {
        val sample = """
            1
            00:00:05,000 --> 00:00:09,000
            Before clip

            2
            00:00:32,000 --> 00:00:35,500
            Inside clip

            3
            00:01:10,000 --> 00:01:15,000
            After clip
        """.trimIndent()

        val result = SrtHelper.trimSrt(sample, startSeconds = 30L, endSeconds = 60L)
        assertFalse(result.contains("Before clip"))
        assertFalse(result.contains("After clip"))
        assertTrue(result.contains("Inside clip"))
        assertTrue(result.contains("00:00:02,000 --> 00:00:05,500"))
    }
}
