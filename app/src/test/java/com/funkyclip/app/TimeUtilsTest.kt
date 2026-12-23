package com.funkyclip.app

import com.funkyclip.app.core.TimeUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TimeUtilsTest {

    @Test
    fun formatsMinutesAndHoursCorrectly() {
        assertEquals("00:00", TimeUtils.formatTimestamp(0))
        assertEquals("01:05", TimeUtils.formatTimestamp(65))
        assertEquals("1:02:03", TimeUtils.formatTimestamp(3723))
    }

    @Test
    fun parsesValidTimestamps() {
        assertEquals(90L, TimeUtils.parseTimestamp("01:30"))
        assertEquals(90L, TimeUtils.parseTimestamp("90"))
        assertEquals(3723L, TimeUtils.parseTimestamp("1:02:03"))
    }

    @Test
    fun rejectsMalformedTimestamps() {
        assertNull(TimeUtils.parseTimestamp(""))
        assertNull(TimeUtils.parseTimestamp("01:60"))
        assertNull(TimeUtils.parseTimestamp("1:2:3:4"))
        assertNull(TimeUtils.parseTimestamp("abc"))
    }

    @Test
    fun buildsYtDlpSectionArg() {
        assertEquals("*01:15-02:00", TimeUtils.toDownloadSectionArg(75, 120))
    }
}
