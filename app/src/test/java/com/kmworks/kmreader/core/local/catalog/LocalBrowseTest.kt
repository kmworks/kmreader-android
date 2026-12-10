package com.kmworks.kmreader.core.local.catalog

import com.kmworks.kmreader.core.local.db.LocalBookEntity
import com.kmworks.kmreader.core.local.db.LocalSeriesEntity
import com.kmworks.kmreader.core.local.importer.LocalBookMetadata
import com.kmworks.kmreader.data.BrowseOptions
import com.kmworks.kmreader.data.ReadStatus
import com.kmworks.kmreader.data.TriState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The local source answers the same BrowseOptions the server lists use. These cases pin the parts a
 * local catalog can actually honor: ordering over the whole set, read-state membership, one-shot
 * filtering and full-text over the fields an import recovers.
 */
class LocalBrowseTest {

    private fun book(
        id: String,
        title: String,
        seriesId: String? = null,
        number: Float = 1f,
        oneshot: Boolean = false,
        createdAt: Long = 0L,
        page: Int = 0,
        completed: Boolean = false,
        lastReadAt: Long? = null,
        writers: List<String> = emptyList(),
        genres: List<String> = emptyList(),
    ) = LocalBrowse.Row(
        book = LocalBookEntity(
            bookId = id,
            libraryId = "local-default",
            seriesId = seriesId,
            title = title,
            number = number.toString(),
            mediaType = "application/zip",
            pageCount = 20,
            numberSort = number,
            oneshot = oneshot,
            createdAtMs = createdAt,
            lastModifiedAtMs = createdAt,
        ),
        metadata = LocalBookMetadata(
            title = title,
            writers = writers,
            genres = genres,
        ),
        seriesTitle = seriesId.orEmpty(),
        page = page,
        completed = completed,
        lastReadAtMs = lastReadAt,
    )

    private fun series(id: String, title: String, books: List<LocalBrowse.Row>) = LocalBrowse.SeriesRow(
        series = LocalSeriesEntity(
            seriesId = id,
            libraryId = "local-default",
            title = title,
            createdAtMs = 0,
            lastModifiedAtMs = 0,
        ),
        books = books,
    )

    @Test
    fun `default book order keeps volumes of a series in reading order`() {
        val rows = listOf(
            book("b2", "Vol 2", seriesId = "s1", number = 2f),
            book("b10", "Vol 10", seriesId = "s1", number = 10f),
            book("b1", "Vol 1", seriesId = "s1", number = 1f),
        )

        val ordered = LocalBrowse.books(rows, BrowseOptions(sortField = "series"), term = null)

        assertEquals(listOf("b1", "b2", "b10"), ordered.map { it.book.bookId })
    }

    @Test
    fun `read status filter is exclusive and an empty filter keeps everything`() {
        val rows = listOf(
            book("unread", "A"),
            book("reading", "B", page = 3),
            book("read", "C", completed = true, page = 20),
        )

        val reading = LocalBrowse.books(
            rows,
            BrowseOptions(readStatuses = mapOf(ReadStatus.InProgress to TriState.Include)),
            term = null,
        )
        val everything = LocalBrowse.books(rows, BrowseOptions(), term = null)
        val notRead = LocalBrowse.books(
            rows,
            BrowseOptions(readStatuses = mapOf(ReadStatus.Read to TriState.Exclude)),
            term = null,
        )

        assertEquals(listOf("reading"), reading.map { it.book.bookId })
        assertEquals(3, everything.size)
        // Order is the default (series, then id); membership is what this case is about.
        assertEquals(setOf("unread", "reading"), notRead.map { it.book.bookId }.toSet())
    }

    @Test
    fun `oneshot filter narrows both ways`() {
        val rows = listOf(book("one", "One shot", oneshot = true), book("vol", "Volume"))

        val only = LocalBrowse.books(rows, BrowseOptions(oneshot = TriState.Include), term = null)
        val without = LocalBrowse.books(rows, BrowseOptions(oneshot = TriState.Exclude), term = null)

        assertEquals(listOf("one"), only.map { it.book.bookId })
        assertEquals(listOf("vol"), without.map { it.book.bookId })
    }

    @Test
    fun `search matches title author genre and series`() {
        val rows = listOf(
            book("title", "Blue Period", writers = listOf("Tsubasa Yamaguchi")),
            book("genre", "Other", genres = listOf("Slice of Life")),
            book("series", "Vol 3", seriesId = "Blue Lock"),
        )

        assertEquals(listOf("title"), ids(rows, "period"))
        assertEquals(listOf("title"), ids(rows, "yamaguchi"))
        assertEquals(listOf("genre"), ids(rows, "slice"))
        assertEquals(listOf("series"), ids(rows, "blue lock"))
    }

    private fun ids(rows: List<LocalBrowse.Row>, term: String) =
        LocalBrowse.books(rows, null, term).map { it.book.bookId }

    @Test
    fun `read date sort puts the most recent first when descending`() {
        val rows = listOf(
            book("old", "Old", page = 2, lastReadAt = 100),
            book("new", "New", page = 4, lastReadAt = 900),
        )

        val ordered = LocalBrowse.books(
            rows,
            BrowseOptions(sortField = "readProgress.readDate", sortAscending = false),
            term = null,
        )

        assertEquals(listOf("new", "old"), ordered.map { it.book.bookId })
    }

    @Test
    fun `series read state aggregates its volumes`() {
        val read = series("s1", "All read", listOf(book("a", "A", completed = true), book("b", "B", completed = true)))
        val partial = series("s2", "Partial", listOf(book("c", "C", completed = true), book("d", "D")))
        val fresh = series("s3", "Unread", listOf(book("e", "E"), book("f", "F")))

        assertEquals(ReadStatus.Read, read.readState)
        assertEquals(ReadStatus.InProgress, partial.readState)
        assertEquals(ReadStatus.Unread, fresh.readState)
    }

    @Test
    fun `series term search descends into its books`() {
        val row = series("s1", "Blue Period", listOf(book("b1", "Vol 1", writers = listOf("Tsubasa Yamaguchi"))))

        assertTrue(LocalBrowse.series(listOf(row), null, "yamaguchi").isNotEmpty())
        assertTrue(LocalBrowse.series(listOf(row), null, "period").isNotEmpty())
        assertTrue(LocalBrowse.series(listOf(row), null, "nothing").isEmpty())
    }

    @Test
    fun `series order is deterministic for the random token`() {
        val rows = (1..5).map { index ->
            series("s$index", "Series $index", listOf(book("b$index", "Vol $index")))
        }

        val first = LocalBrowse.series(rows, BrowseOptions(sortField = "random"), term = null)
        val second = LocalBrowse.series(rows.reversed(), BrowseOptions(sortField = "random"), term = null)

        // Paging requests the same query repeatedly: a shuffled order would repeat or skip rows.
        assertEquals(first.map { it.series.seriesId }, second.map { it.series.seriesId })
    }
}
