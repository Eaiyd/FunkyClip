package com.funkyclip.app

import com.funkyclip.app.core.ErrorClassifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ErrorClassifierTest {

    @Test
    fun detectsCorruptedYtDlpEofError() {
        val trace = """
            File "<frozen zipimport>", line 534, in _get_data
            EOFError: EOF read where not expected
        """.trimIndent()
        val res = ErrorClassifier.classify(trace)
        assertEquals(ErrorClassifier.Kind.CORRUPTED_YTDLP, res.kind)
        assertTrue(res.suggestUpdateYtdlp)
    }

    @Test
    fun detectsYouTubeBotBlock() {
        val res = ErrorClassifier.classify("ERROR: Sign in to confirm you're not a bot")
        assertEquals(ErrorClassifier.Kind.YOUTUBE_SIGN_IN_OR_BOT, res.kind)
        assertTrue(res.suggestUpdateYtdlp)
    }

    @Test
    fun detectsMissingLibCppShared() {
        val res = ErrorClassifier.classify("library \"libc++_shared.so\" not found: needed by librubberband.so")
        assertEquals(ErrorClassifier.Kind.MISSING_LIBCPP_FFMPEG, res.kind)
    }

    @Test
    fun detectsNetworkAndStorageIssues() {
        assertEquals(
            ErrorClassifier.Kind.NETWORK,
            ErrorClassifier.classify("Unable to resolve host www.youtube.com").kind
        )
        assertEquals(
            ErrorClassifier.Kind.LOW_STORAGE,
            ErrorClassifier.classify("ENOSPC: no space left on device").kind
        )
    }
}
