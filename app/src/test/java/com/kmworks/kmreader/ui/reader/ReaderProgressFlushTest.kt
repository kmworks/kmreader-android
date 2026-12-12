package com.kmworks.kmreader.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Exit flush contract: a settled dual cell reports its second page, while the UI's `page` state
 * holds its first. On My Device has no SSE echo, so a flush that used the UI value wrote one page
 * backwards and the next open resumed on the wrong side of the pair.
 */
class ReaderProgressFlushTest {

    @Test
    fun `a dual cell is never downgraded to its first page`() {
        val target = ReaderProgressFlush.target(
            settledUnitLastPage = 11,
            uiPage = 10,
            lastReportedPage = 11,
            pageCount = 100,
        )!!
        assertEquals(11, target.page)
        assertTrue(target.alreadyReported)
        assertFalse(target.completed)
        assertEquals(0.11f, target.progress, 0.0001f)
    }

    @Test
    fun `a cell rejected by the recording gate still fixes the flush page`() {
        // The gate can reject every per-page report; the settled cell is known regardless.
        val target = ReaderProgressFlush.target(
            settledUnitLastPage = 11,
            uiPage = 10,
            lastReportedPage = 0,
            pageCount = 100,
        )!!
        assertEquals(11, target.page)
        assertFalse(target.alreadyReported)
    }

    @Test
    fun `the ui page is only a fallback before any cell settles`() {
        val target = ReaderProgressFlush.target(
            settledUnitLastPage = 0,
            uiPage = 7,
            lastReportedPage = 0,
            pageCount = 100,
        )!!
        assertEquals(7, target.page)
        assertFalse(target.alreadyReported)
        assertEquals(0.07f, target.progress, 0.0001f)
    }

    @Test
    fun `completion clamps to the last page and still announces`() {
        val target = ReaderProgressFlush.target(0, 105, 0, 100)!!
        assertEquals(100, target.page)
        assertTrue(target.completed)
        assertEquals(1f, target.progress, 0.0001f)
        val already = ReaderProgressFlush.target(0, 100, 100, 100)!!
        assertTrue(already.alreadyReported)
        assertTrue(already.completed)
    }

    @Test
    fun `no page list or no current page means no flush`() {
        assertNull(ReaderProgressFlush.target(11, 10, 11, 0))
        assertNull(ReaderProgressFlush.target(0, 0, 0, 100))
        assertNull(ReaderProgressFlush.target(0, -1, 0, 100))
    }
}
