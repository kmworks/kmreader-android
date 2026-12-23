package com.kmworks.kmreader.core.download

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadFailurePolicyTest {

    @Test
    fun `an unavailable server keeps even a 404 pending`() {
        assertFalse(DownloadFailurePolicy.isPermanentBookFailure(404, serverAnswers = false))
        assertFalse(DownloadFailurePolicy.isPermanentBookFailure(403, serverAnswers = false))
        assertFalse(DownloadFailurePolicy.isPermanentBookFailure(null, serverAnswers = false))
    }

    @Test
    fun `a real book error fails only after the server answers`() {
        assertTrue(DownloadFailurePolicy.isPermanentBookFailure(404, serverAnswers = true))
        assertTrue(DownloadFailurePolicy.isPermanentBookFailure(403, serverAnswers = true))
        assertTrue(DownloadFailurePolicy.isPermanentBookFailure(422, serverAnswers = true))
    }

    @Test
    fun `authentication timeout throttling and server errors stay pending`() {
        listOf(401, 408, 429, 500, 502, 503).forEach { code ->
            assertFalse("HTTP $code", DownloadFailurePolicy.isPermanentBookFailure(code, serverAnswers = true))
        }
        assertFalse(DownloadFailurePolicy.isPermanentBookFailure(null, serverAnswers = true))
    }
}
