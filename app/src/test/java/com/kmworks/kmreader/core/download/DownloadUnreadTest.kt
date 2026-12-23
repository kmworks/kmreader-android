package com.kmworks.kmreader.core.download

import com.kmworks.kmreader.core.api.model.BookDto
import com.kmworks.kmreader.core.api.model.BookMetadataDto
import com.kmworks.kmreader.core.api.model.MediaDto
import com.kmworks.kmreader.core.api.model.ReadProgressDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DownloadUnreadTest {

    @Test
    fun `first unread volume skips completed books and active downloads`() {
        val books = listOf(
            book("read", completed = true),
            book("full"),
            book("queued"),
            book("next"),
        )

        val selected = firstUnreadBookToDownload(books) { id -> id == "full" || id == "queued" }

        assertEquals("next", selected?.id)
    }

    @Test
    fun `an in progress book counts as unread`() {
        val selected = firstUnreadBookToDownload(
            listOf(book("reading", completed = false)),
            isUnavailable = { false },
        )

        assertEquals("reading", selected?.id)
    }

    @Test
    fun `nothing is returned when every book is read or unavailable`() {
        val books = listOf(book("read", completed = true), book("full"))

        assertNull(firstUnreadBookToDownload(books) { true })
    }

    private fun book(id: String, completed: Boolean? = null) = BookDto(
        id = id,
        name = "$id.cbz",
        seriesId = "series",
        seriesTitle = "Series",
        number = 1,
        media = MediaDto(mediaType = "application/zip", pagesCount = 10, status = "READY"),
        metadata = BookMetadataDto(title = id),
        readProgress = completed?.let { ReadProgressDto(page = 10, completed = it) },
    )
}
