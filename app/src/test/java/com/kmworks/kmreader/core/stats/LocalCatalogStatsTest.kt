package com.kmworks.kmreader.core.stats

import com.kmworks.kmreader.core.local.db.LocalBookEntity
import com.kmworks.kmreader.core.local.db.LocalReadingProgressEntity
import com.kmworks.kmreader.core.local.importer.LocalBookMetadata
import com.kmworks.kmreader.core.local.importer.LocalMetadataCodec
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The numbers On My Device reports for itself.
 *
 * Every case fixes the zone and "today", because the whole result is date-shaped: the heatmap days,
 * both streaks and the weekday/hourly slots all depend on them, and a test that ran at a different
 * hour would otherwise assert something else. Nothing here touches Room, a network or a clock.
 */
class LocalCatalogStatsTest {

    private val zone = ZoneId.of("UTC")
    private val today = LocalDate.parse("2026-03-10")

    private fun book(
        id: String,
        libraryId: String = "local-default",
        seriesId: String? = null,
        pageCount: Int = 100,
        oneshot: Boolean = false,
        metadata: LocalBookMetadata = LocalBookMetadata(),
    ) = LocalBookEntity(
        bookId = id,
        libraryId = libraryId,
        seriesId = seriesId,
        title = metadata.title.ifBlank { id },
        number = metadata.number,
        mediaType = "application/zip",
        pageCount = pageCount,
        numberSort = 1f,
        oneshot = oneshot,
        createdAtMs = 0L,
        lastModifiedAtMs = 0L,
        metadataJson = LocalMetadataCodec.encode(metadata),
    )

    private fun progress(
        bookId: String,
        page: Int = 0,
        completed: Boolean = false,
        readingSeconds: Long = 0,
        lastReadAt: String? = null,
    ) = LocalReadingProgressEntity(
        bookId = bookId,
        page = page,
        completed = completed,
        readingTimeSeconds = readingSeconds,
        lastReadAtMs = lastReadAt?.let { Instant.parse(it).toEpochMilli() },
        updatedAtMs = 0L,
    )

    private fun aggregate(
        books: List<LocalBookEntity>,
        progress: Map<String, LocalReadingProgressEntity> = emptyMap(),
        libraryIds: Collection<String>? = null,
    ) = LocalCatalogStats.aggregate(
        books = books,
        progress = progress,
        libraryIds = libraryIds,
        zone = zone,
        today = today,
    )

    @Test
    fun `an empty catalog has nothing to report`() {
        assertNull(aggregate(emptyList()))
    }

    @Test
    fun `a library scope that matches nothing has nothing to report`() {
        val books = listOf(book("a", libraryId = "local-default"))
        assertNull(aggregate(books, libraryIds = listOf("local-linked-other")))
    }

    @Test
    fun `started completed and pages follow the progress rows`() {
        val books = listOf(book("a", pageCount = 40), book("b", pageCount = 60), book("c"))
        val payload = aggregate(
            books,
            mapOf(
                "a" to progress("a", page = 10, lastReadAt = "2026-03-09T20:00:00Z"),
                "b" to progress("b", completed = true, lastReadAt = "2026-03-08T20:00:00Z"),
            ),
        ) ?: error("expected a payload")
        assertEquals(3, payload.summary.totalBooks)
        assertEquals(2, payload.summary.booksStarted)
        assertEquals(1, payload.summary.booksCompleted)
        // 10 reported pages plus the whole 60-page book it finished.
        assertEquals(70, payload.summary.pagesRead)
        assertEquals(35, payload.summary.averagePagesPerBook)
        assertEquals(2, payload.summary.readingDays)
        assertEquals(listOf(1.0, 1.0, 1.0), payload.summary.statusDistribution?.map { it.value })
        assertEquals(listOf("read", "inProgress", "unread"), payload.summary.statusDistribution?.map { it.name })
    }

    @Test
    fun `a shelf nobody has opened reports no average and no streak`() {
        val payload = aggregate(listOf(book("a"), book("b"))) ?: error("expected a payload")
        assertEquals(0, payload.summary.booksStarted)
        assertEquals(0, payload.summary.pagesRead)
        assertEquals(0, payload.summary.averagePagesPerBook)
        assertEquals(0, payload.summary.currentStreakDays)
        assertEquals(0, payload.summary.longestStreakDays)
        assertEquals(null, payload.summary.lastReadAt)
        assertEquals(0, payload.readingMinutes)
    }

    @Test
    fun `reading minutes come from the seconds the reader accumulated`() {
        val payload = aggregate(
            listOf(book("a"), book("b")),
            mapOf(
                "a" to progress("a", page = 5, readingSeconds = 90, lastReadAt = "2026-03-09T10:00:00Z"),
                "b" to progress("b", page = 5, readingSeconds = 150, lastReadAt = "2026-03-09T11:00:00Z"),
            ),
        ) ?: error("expected a payload")
        assertEquals(4, payload.readingMinutes)
    }

    @Test
    fun `a streak that ends yesterday is still running`() {
        val payload = aggregate(
            listOf(book("a"), book("b")),
            mapOf(
                "a" to progress("a", page = 1, lastReadAt = "2026-03-09T22:00:00Z"),
                "b" to progress("b", page = 1, lastReadAt = "2026-03-08T22:00:00Z"),
            ),
        ) ?: error("expected a payload")
        assertEquals(2, payload.summary.currentStreakDays)
        assertEquals(2, payload.summary.longestStreakDays)
    }

    @Test
    fun `a streak that stopped two days ago is over`() {
        val payload = aggregate(
            listOf(book("a"), book("b")),
            mapOf(
                "a" to progress("a", page = 1, lastReadAt = "2026-03-08T22:00:00Z"),
                "b" to progress("b", page = 1, lastReadAt = "2026-03-07T22:00:00Z"),
            ),
        ) ?: error("expected a payload")
        assertEquals(0, payload.summary.currentStreakDays)
        assertEquals(2, payload.summary.longestStreakDays)
    }

    @Test
    fun `activity uses the local date and the server's weekday slots`() {
        // 2026-03-09 is a Monday: slot 1 (index 0 = Sunday), hour 21.
        val payload = aggregate(
            listOf(book("a", pageCount = 30)),
            mapOf("a" to progress("a", page = 30, completed = true, lastReadAt = "2026-03-09T21:30:00Z")),
        ) ?: error("expected a payload")
        assertEquals(1, payload.activity.weekdayDistribution?.get(1))
        assertEquals(0, payload.activity.weekdayDistribution?.get(0))
        assertEquals(1, payload.activity.hourlyDistribution?.get(21))
        val point = payload.activity.readingTimeSeries?.single() ?: error("expected one day")
        assertEquals("2026-03-09", point.date)
        assertEquals(30.0, point.pagesRead)
        assertEquals(1.0, point.booksCompleted)
    }

    @Test
    fun `a genre counts once per completed series, not once per volume`() {
        val metadata = LocalBookMetadata(title = "Saga 1", writers = listOf("Brian K. Vaughan"), genres = listOf("Space"))
        val payload = aggregate(
            listOf(
                book("a", seriesId = "s1", metadata = metadata),
                book("b", seriesId = "s1", metadata = metadata.copy(title = "Saga 2")),
                book("c", seriesId = "s2", metadata = metadata.copy(title = "Other", genres = listOf("Crime"))),
            ),
            mapOf(
                "a" to progress("a", completed = true, lastReadAt = "2026-03-09T10:00:00Z"),
                "b" to progress("b", completed = true, lastReadAt = "2026-03-09T10:00:00Z"),
                // Series s2 has not been read, so its genre is not counted.
                "c" to progress("c", page = 1, lastReadAt = "2026-03-09T10:00:00Z"),
            ),
        ) ?: error("expected a payload")
        assertEquals(listOf("Space"), payload.tops.topGenres?.map { it.name })
        assertEquals(listOf(1.0), payload.tops.topGenres?.map { it.value })
        // Authors are ranked over the whole shelf, read or not: three books carry the same writer.
        assertEquals(3.0, payload.tops.topAuthors?.single { it.name == "Brian K. Vaughan" }?.value)
        assertTrue(payload.tops.topTags.isNullOrEmpty())
        assertTrue(payload.tops.tagDistribution.isNullOrEmpty())
    }

    @Test
    fun `a completed one-shot counts as its own group`() {
        val payload = aggregate(
            listOf(book("a", oneshot = true, metadata = LocalBookMetadata(title = "One", genres = listOf("Drama")))),
            mapOf("a" to progress("a", completed = true, lastReadAt = "2026-03-09T10:00:00Z")),
        ) ?: error("expected a payload")
        assertEquals(listOf("Drama"), payload.tops.topGenres?.map { it.name })
    }

    @Test
    fun `rows without metadata leave the rankings empty`() {
        val payload = aggregate(
            listOf(book("a"), book("b")),
            mapOf(
                "a" to progress("a", completed = true, lastReadAt = "2026-03-09T10:00:00Z"),
                "b" to progress("b", page = 2, lastReadAt = "2026-03-09T10:00:00Z"),
            ),
        ) ?: error("expected a payload")
        assertTrue(payload.tops.topAuthors.isNullOrEmpty())
        assertTrue(payload.tops.topGenres.isNullOrEmpty())
        assertTrue(payload.tops.genreDistribution.isNullOrEmpty())
    }

    @Test
    fun `a library filter keeps the numbers of the other library out`() {
        val books = listOf(
            book("a", libraryId = "local-default", pageCount = 40),
            book("b", libraryId = "local-linked-x", pageCount = 90),
        )
        val progress = mapOf(
            "a" to progress("a", page = 40, completed = true, readingSeconds = 600, lastReadAt = "2026-03-09T10:00:00Z"),
            "b" to progress("b", page = 10, readingSeconds = 60, lastReadAt = "2026-03-09T10:00:00Z"),
        )
        val scoped = aggregate(books, progress, libraryIds = listOf("local-linked-x"))
            ?: error("expected a payload")
        assertEquals(1, scoped.summary.totalBooks)
        assertEquals(10, scoped.summary.pagesRead)
        assertEquals(1, scoped.readingMinutes)

        val all = aggregate(books, progress) ?: error("expected a payload")
        assertEquals(2, all.summary.totalBooks)
        assertEquals(50, all.summary.pagesRead)
        assertEquals(11, all.readingMinutes)
    }
}
