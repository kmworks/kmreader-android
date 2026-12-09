package com.kmworks.kmreader.ui.detail

import com.kmworks.kmreader.core.api.model.BookDto
import com.kmworks.kmreader.core.api.model.BookMetadataDto
import com.kmworks.kmreader.core.api.model.MediaDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BookDetailMetaMappingTest {

    private fun book(releaseDate: String?) = BookDto(
        created = "2020-01-02T03:04:05Z",
        lastModified = "2024-05-06T07:08:09Z",
        media = MediaDto(mediaType = "application/epub+zip"),
        metadata = BookMetadataDto(releaseDate = releaseDate),
        propertySize = "12.3 MB",
        sizeBytes = 12897484L,
    )

    @Test
    fun missingReleaseDateDoesNotBorrowCreatedDate() {
        val meta = book(releaseDate = null).toBookDetailMeta()

        assertNull(meta.releaseDate)
        assertEquals("2020-01-02T03:04:05Z", meta.created)
    }

    @Test
    fun mediaDisplayUsesServerSizeAndFullMimeType() {
        val meta = book(releaseDate = "2024-02-03T10:20:30Z").toBookDetailMeta()

        assertEquals("2024-02-03", meta.releaseDate)
        assertEquals("12.3 MB", meta.sizeLabel)
        assertEquals("APPLICATION/EPUB+ZIP", meta.format)
        assertEquals("2024-05-06T07:08:09Z", meta.lastModified)
    }
}
