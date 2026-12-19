package com.kmworks.kmreader.ui.detail

import com.kmworks.kmreader.data.Book
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SeriesBookContinuationTest {
    @Test
    fun `first in-progress book wins over earlier unread books`() {
        val books = listOf(book(1, null), book(2, 1f), book(3, 0.35f), book(4, 0.5f))

        assertEquals(3, continueReadingBook(books)?.id)
    }

    @Test
    fun `zero progress still represents an in-progress book`() {
        val books = listOf(book(1, null), book(2, 0f))

        assertEquals(2, continueReadingBook(books)?.id)
    }

    @Test
    fun `first unread is the fallback when no book is in progress`() {
        val books = listOf(book(1, 1f), book(2, null), book(3, null))

        assertEquals(2, continueReadingBook(books)?.id)
    }

    @Test
    fun `first book remains the target when all books are read`() {
        val books = listOf(book(1, 1f), book(2, 1f))

        assertEquals(1, continueReadingBook(books)?.id)
    }

    @Test
    fun `empty series has no reading target`() {
        assertNull(continueReadingBook(emptyList()))
    }

    private fun book(id: Int, progress: Float?) = Book(
        id = id,
        number = id.toString(),
        title = "Book $id",
        seriesTitle = "Series",
        hue = 0f,
        pageCount = 100,
        progress = progress,
    )
}
