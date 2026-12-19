package com.kmworks.kmreader.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Return stack of explicit jumps: one entry per distinct origin, newest last, capped at
 * [EpubPositionHistory.MAX_ENTRIES].
 */
class EpubPositionHistoryTest {

    private fun position(chapter: Int, fraction: Float = 0f) =
        EpubReaderPosition(chapterIndex = chapter, chapterFraction = fraction, chapterTitle = "c$chapter")

    @Test
    fun `push appends and pop returns the newest entry`() {
        var stack = emptyList<EpubReaderPosition>()
        stack = EpubPositionHistory.push(stack, position(1, 0.2f))
        stack = EpubPositionHistory.push(stack, position(4, 0.7f))
        assertEquals(2, stack.size)

        val (afterPop, target) = EpubPositionHistory.pop(stack)
        assertEquals(listOf(position(1, 0.2f)), afterPop)
        assertEquals(position(4, 0.7f), target)
    }

    @Test
    fun `pushing the same place twice keeps one entry`() {
        val stack = EpubPositionHistory.push(
            EpubPositionHistory.push(emptyList(), position(3, 0.5f)),
            // The scroll tick under the tap moved the fraction a hair; it is still the same place
            position(3, 0.502f),
        )
        assertEquals(1, stack.size)
    }

    @Test
    fun `a different page of the same chapter is a new entry`() {
        val stack = EpubPositionHistory.push(
            EpubPositionHistory.push(emptyList(), position(3, 0.5f)),
            position(3, 0.9f),
        )
        assertEquals(2, stack.size)
    }

    @Test
    fun `the stack is capped and drops the oldest entries`() {
        var stack = emptyList<EpubReaderPosition>()
        repeat(EpubPositionHistory.MAX_ENTRIES + 5) { index ->
            stack = EpubPositionHistory.push(stack, position(index, 0f))
        }
        assertEquals(EpubPositionHistory.MAX_ENTRIES, stack.size)
        // The newest is still the last one pushed; the first five fell off
        assertEquals(EpubPositionHistory.MAX_ENTRIES + 4, stack.last().chapterIndex)
        assertEquals(5, stack.first().chapterIndex)
    }

    @Test
    fun `popping an empty stack changes nothing`() {
        val (stack, target) = EpubPositionHistory.pop(emptyList())
        assertTrue(stack.isEmpty())
        assertNull(target)
    }

    @Test
    fun `the third page turn expires the pending return`() {
        val origin = position(2, 0.4f)
        var stack = listOf(origin)
        var pageTurns = 0

        repeat(EpubPositionHistory.AUTO_HIDE_PAGE_TURNS - 1) { index ->
            val update = EpubPositionHistory.afterPageTurn(stack, pageTurns)
            stack = update.first
            pageTurns = update.second
            assertEquals(listOf(origin), stack)
            assertEquals(index + 1, pageTurns)
        }

        val (expiredStack, resetPageTurns) = EpubPositionHistory.afterPageTurn(stack, pageTurns)
        assertTrue(expiredStack.isEmpty())
        assertEquals(0, resetPageTurns)
    }

    @Test
    fun `page turns without a pending return keep the counter reset`() {
        val (stack, pageTurns) = EpubPositionHistory.afterPageTurn(emptyList(), 2)
        assertTrue(stack.isEmpty())
        assertEquals(0, pageTurns)
    }
}

class EpubProgressReportDeduplicatorTest {

    @Test
    fun `the same locator cannot be claimed by the exit flush twice`() {
        val deduplicator = EpubProgressReportDeduplicator()
        assertNotNull(deduplicator.claim("chapter.xhtml", 0.25f, completed = false))
        assertNull(deduplicator.claim("chapter.xhtml", 0.25f, completed = false))
    }

    @Test
    fun `moving to another locator or completing the book is a new report`() {
        val deduplicator = EpubProgressReportDeduplicator()
        assertNotNull(deduplicator.claim("chapter.xhtml", 0.25f, completed = false))
        assertNotNull(deduplicator.claim("chapter.xhtml", 0.50f, completed = false))
        assertNotNull(deduplicator.claim("chapter.xhtml", 1f, completed = true))
    }

    @Test
    fun `a failed report can be retried without clearing a newer claim`() {
        val deduplicator = EpubProgressReportDeduplicator()
        val failed = deduplicator.claim("old.xhtml", 0.25f, completed = false)!!
        assertNotNull(deduplicator.claim("new.xhtml", 0.50f, completed = false))

        deduplicator.releaseIfCurrent(failed)
        assertNull(deduplicator.claim("new.xhtml", 0.50f, completed = false))

        deduplicator.releaseIfCurrent(EpubProgressCheckpoint("new.xhtml", 0.50f, false))
        assertNotNull(deduplicator.claim("new.xhtml", 0.50f, completed = false))
    }

    @Test
    fun `opening another book resets the claim`() {
        val deduplicator = EpubProgressReportDeduplicator()
        assertNotNull(deduplicator.claim("chapter.xhtml", 0.25f, completed = false))
        deduplicator.reset()
        assertNotNull(deduplicator.claim("chapter.xhtml", 0.25f, completed = false))
    }
}
