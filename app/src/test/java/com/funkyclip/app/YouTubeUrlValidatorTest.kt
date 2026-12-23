package com.funkyclip.app

import com.funkyclip.app.core.YouTubeUrlValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YouTubeUrlValidatorTest {

    @Test
    fun extractsVideoIdFromStandardWatchUrl() {
        val url = "https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=42s"
        assertEquals("dQw4w9WgXcQ", YouTubeUrlValidator.extractVideoId(url))
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", YouTubeUrlValidator.toCanonicalUrl(url))
    }

    @Test
    fun extractsVideoIdFromShortAndMobileUrls() {
        assertEquals("dQw4w9WgXcQ", YouTubeUrlValidator.extractVideoId("https://youtu.be/dQw4w9WgXcQ?si=abc"))
        assertEquals("dQw4w9WgXcQ", YouTubeUrlValidator.extractVideoId("https://m.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", YouTubeUrlValidator.extractVideoId("https://www.youtube.com/shorts/dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", YouTubeUrlValidator.extractVideoId("youtu.be/dQw4w9WgXcQ"))
    }

    @Test
    fun extractsFirstYouTubeUrlFromShareSheetText() {
        val shared = "Check out this video! https://youtu.be/dQw4w9WgXcQ?si=xyz123, it is awesome."
        val extracted = YouTubeUrlValidator.extractFirstYouTubeUrl(shared)
        assertEquals("https://youtu.be/dQw4w9WgXcQ?si=xyz123", extracted)
    }

    @Test
    fun rejectsInvalidOrNonYouTubeUrls() {
        assertFalse(YouTubeUrlValidator.isValid(""))
        assertFalse(YouTubeUrlValidator.isValid("https://vimeo.com/123456789"))
        assertFalse(YouTubeUrlValidator.isValid("https://www.youtube.com/watch?v=short"))
        assertFalse(YouTubeUrlValidator.isValid("not a url at all"))
        assertNull(YouTubeUrlValidator.toCanonicalUrl("https://example.com/watch?v=dQw4w9WgXcQ"))
    }
}
