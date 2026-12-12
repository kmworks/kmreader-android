package com.kmworks.kmreader.core.download

import com.kmworks.kmreader.core.api.model.AuthorDto
import com.kmworks.kmreader.core.api.model.BookDto
import com.kmworks.kmreader.core.api.model.BookMetadataDto
import com.kmworks.kmreader.core.api.model.MediaDto
import com.kmworks.kmreader.core.api.model.ReadProgressDto
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The cached `BookDto` is what the detail page paints while the server is unreachable, so it has to
 * round-trip the fields that page shows: title, summary, authors, page count and read progress.
 */
class DownloadedBookSnapshotTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private fun book(progress: ReadProgressDto? = ReadProgressDto(page = 12, lastModified = "2026-12-12T10:00:00Z")) =
        BookDto(
            id = "book-1",
            name = "book.cbz",
            seriesId = "series-1",
            seriesTitle = "Series",
            number = 2,
            media = MediaDto(mediaType = "application/zip", pagesCount = 142, status = "READY"),
            metadata = BookMetadataDto(
                title = "Title",
                summary = "Summary",
                authors = listOf(AuthorDto(name = "Author", role = "Writer")),
            ),
            readProgress = progress,
        )

    @Test
    fun `snapshot round trips the fields the detail page shows`() {
        val dir = temporaryFolder.newFolder()

        assertTrue(DownloadedBookSnapshot.write(dir, book()))

        val restored = DownloadedBookSnapshot.read(dir)
        assertNotNull(restored)
        assertEquals("book-1", restored?.id)
        assertEquals("Series", restored?.seriesTitle)
        assertEquals(142, restored?.media?.pagesCount)
        assertEquals("Title", restored?.metadata?.title)
        assertEquals("Summary", restored?.metadata?.summary)
        assertEquals("Author", restored?.metadata?.authors?.first()?.name)
        assertEquals(12, restored?.readProgress?.page)
    }

    @Test
    fun `unchanged metadata is not rewritten`() {
        val dir = temporaryFolder.newFolder()

        assertTrue(DownloadedBookSnapshot.write(dir, book()))
        assertFalse(DownloadedBookSnapshot.write(dir, book()))
        // A changed answer does replace the cached copy.
        assertTrue(DownloadedBookSnapshot.write(dir, book(progress = ReadProgressDto(page = 30))))
        assertEquals(30, DownloadedBookSnapshot.read(dir)?.readProgress?.page)
    }

    @Test
    fun `missing or unreadable snapshot is treated as no cache`() {
        val dir = temporaryFolder.newFolder()

        assertNull(DownloadedBookSnapshot.read(dir))
        File(dir, DownloadMeta.SNAPSHOT_FILE).writeText("{not json")
        assertNull(DownloadedBookSnapshot.read(dir))
    }

    @Test
    fun `snapshot is not counted as a page`() {
        val dir = temporaryFolder.newFolder()
        File(dir, "001.jpg").writeText("page")
        DownloadedBookSnapshot.write(dir, book())
        val meta = DownloadMeta(
            title = "Book",
            pageCount = 1,
            kind = DownloadKind.Pages,
            format = DownloadSpec.FORMAT_IMAGES,
        )

        assertEquals(1, meta.pageFiles(dir).size)
        assertEquals(1, DownloadMeta.pageFileCount(dir))
        assertTrue(meta.isComplete(dir))
    }
}
