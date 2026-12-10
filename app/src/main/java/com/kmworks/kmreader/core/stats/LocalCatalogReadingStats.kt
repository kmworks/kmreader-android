package com.kmworks.kmreader.core.stats

import com.kmworks.kmreader.core.local.db.LocalBookEntity
import com.kmworks.kmreader.core.local.db.LocalCatalogDao
import com.kmworks.kmreader.core.local.db.LocalReadingProgressEntity
import com.kmworks.kmreader.core.local.importer.LocalBookMetadata
import com.kmworks.kmreader.core.local.importer.LocalMetadataCodec
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Reading statistics for On My Device, aggregated from `kmreader_local.db`.
 *
 * This is the *local catalog* counterpart of [LocalReadingStats]: that one reconstructs server
 * numbers from the disposable cache when a Komga server cannot answer, while this one answers for a
 * library that only exists here. It reads the durable catalog, never the network, and it knows the
 * library dimension the cache rows lack — so the picker keeps working in Local Mode.
 *
 * It also reports what a server cannot: minutes read. `LocalReadingProgressEntity.readingTimeSeconds`
 * accumulates the reader's own report gaps (see `LocalCatalogRepository.updateProgress`), so a local
 * session has a real reading-time total instead of the server's missing estimate.
 *
 * Shapes are the server's ([ReadingStatsSummaryResponse] and friends), so the stats screen renders
 * one way for both instances. The aggregation itself lives in [LocalCatalogStats], which takes rows
 * and a clock instead of a database, so the numbers are unit-testable without Room.
 */
@Singleton
class LocalCatalogReadingStats @Inject constructor(
    private val dao: LocalCatalogDao,
) {

    /** Everything the stats page shows, in one pass over the catalog. Null when it holds no books. */
    suspend fun payload(libraryIds: Collection<String>? = null): LocalCatalogStatsPayload? =
        withContext(Dispatchers.IO) {
            LocalCatalogStats.aggregate(
                books = dao.allBooks(),
                progress = dao.allProgress().associateBy { it.bookId },
                libraryIds = libraryIds,
            )
        }

    /** True when this device holds a catalog, so the page can tell "nothing yet" from "no session". */
    suspend fun hasData(): Boolean = withContext(Dispatchers.IO) { dao.bookCount() > 0 }
}

/**
 * The aggregation behind [LocalCatalogReadingStats], as a pure function of the rows.
 *
 * [zone] and [today] are parameters because every date in the result — the heatmap days, the
 * streaks, the weekday/hourly slots — depends on them; a test fixes both instead of depending on
 * when it runs.
 */
object LocalCatalogStats {

    fun aggregate(
        books: List<LocalBookEntity>,
        progress: Map<String, LocalReadingProgressEntity>,
        libraryIds: Collection<String>? = null,
        zone: ZoneId = ZoneId.systemDefault(),
        today: LocalDate = LocalDate.now(zone),
    ): LocalCatalogStatsPayload? {
        val scoped = books.filter { libraryIds.isNullOrEmpty() || it.libraryId in libraryIds }
        if (scoped.isEmpty()) return null
        val read = scoped.map { book -> book to progress[book.bookId] }
        return LocalCatalogStatsPayload(
            summary = summary(read, zone, today),
            activity = activity(read, zone),
            tops = tops(read),
            readingMinutes = (read.sumOf { (_, row) -> row?.readingTimeSeconds ?: 0L } / 60).toInt(),
        )
    }

    private fun summary(
        read: List<Pair<LocalBookEntity, LocalReadingProgressEntity?>>,
        zone: ZoneId,
        today: LocalDate,
    ): ReadingStatsSummaryResponse {
        val started = read.count { (_, row) -> row != null && (row.page > 0 || row.completed) }
        val completed = read.count { (_, row) -> row?.completed == true }
        val pages = read.sumOf { (book, row) -> pagesFor(book, row) }
        val days = readingDays(read, zone)
        return ReadingStatsSummaryResponse(
            totalBooks = read.size,
            booksStarted = started,
            booksCompleted = completed,
            pagesRead = pages,
            averagePagesPerBook = if (started == 0) 0 else pages / started,
            readingDays = days.size,
            lastReadAt = read.mapNotNull { (_, row) -> row?.lastReadAtMs }.maxOrNull()
                ?.let { Instant.ofEpochMilli(it).toString() },
            currentStreakDays = currentStreak(days, today),
            longestStreakDays = longestStreak(days),
            statusDistribution = listOf(
                ReadingStatsItemDto("read", completed.toDouble()),
                ReadingStatsItemDto("inProgress", (started - completed).coerceAtLeast(0).toDouble()),
                ReadingStatsItemDto("unread", (read.size - started).coerceAtLeast(0).toDouble()),
            ),
            generatedAt = Instant.now().toString(),
        )
    }

    /**
     * The heatmap series and the two distributions.
     *
     * A local catalog has one row per book, so the "activity" is the last-read date of each book
     * rather than a per-day event log: a book read across three days contributes to the day it was
     * last open. That is the same approximation [LocalReadingStats] makes from the cache.
     */
    private fun activity(
        read: List<Pair<LocalBookEntity, LocalReadingProgressEntity?>>,
        zone: ZoneId,
    ): ReadingStatsActivityResponse {
        val weekday = IntArray(7)
        val hourly = IntArray(24)
        read.forEach { (_, row) ->
            // Js weekday index 0 = Sunday, matching the server's weekdayDistribution slots.
            val time = row?.lastReadAtMs?.let { Instant.ofEpochMilli(it).atZone(zone) } ?: return@forEach
            weekday[time.dayOfWeek.value % 7] += 1
            hourly[time.hour] += 1
        }
        val points = read
            .mapNotNull { (book, row) ->
                val date = row?.lastReadAtMs?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
                    ?: return@mapNotNull null
                date to (book to row)
            }
            .groupBy({ it.first }, { it.second })
            .toSortedMap()
            .map { (date, dayBooks) ->
                ReadingStatsTimePointDto(
                    date = date.toString(),
                    pagesRead = dayBooks.sumOf { (book, row) -> pagesFor(book, row) }.toDouble(),
                    booksCompleted = dayBooks.count { (_, row) -> row?.completed == true }.toDouble(),
                )
            }
        return ReadingStatsActivityResponse(
            weekdayDistribution = weekday.toList(),
            hourlyDistribution = hourly.toList(),
            readingTimeSeries = points,
            generatedAt = Instant.now().toString(),
        )
    }

    /**
     * Rankings. Genres follow the server's rule — counted once per *series* that holds a completed
     * book — because a local series is the only grouping the catalog has; a one-shot counts as its
     * own series. No request is involved: the metadata is already in the rows.
     */
    private fun tops(
        read: List<Pair<LocalBookEntity, LocalReadingProgressEntity?>>,
    ): ReadingStatsTopsResponse {
        val authors = read
            .flatMap { (book, _) -> metadataOf(book).writers }
            .filter { it.isNotBlank() }
            .groupingBy { it }
            .eachCount()
        val completedGroups = read
            .filter { (_, row) -> row?.completed == true }
            .groupBy { (book, _) -> book.seriesId ?: book.bookId }
        val genres = countOncePerGroup(completedGroups) { entry -> entry.genres }
        return ReadingStatsTopsResponse(
            topAuthors = ranked(authors, TOP_LIMIT),
            topGenres = ranked(genres, TOP_LIMIT),
            // A local catalog has no tag field of its own — the importer records ComicInfo genres
            // and EPUB subjects as genres — so the tag rankings stay empty instead of mirroring them.
            topTags = emptyList(),
            genreDistribution = withOther(genres, DISTRIBUTION_LIMIT),
            tagDistribution = emptyList(),
            generatedAt = Instant.now().toString(),
        )
    }

    private fun metadataOf(book: LocalBookEntity): LocalBookMetadata =
        LocalMetadataCodec.decode(book.metadataJson)

    private fun countOncePerGroup(
        groups: Map<String, List<Pair<LocalBookEntity, LocalReadingProgressEntity?>>>,
        names: (LocalBookMetadata) -> List<String>,
    ): List<Pair<String, Int>> {
        val counts = mutableMapOf<String, Int>()
        groups.values.forEach { volumes ->
            volumes
                .flatMap { (book, _) -> names(metadataOf(book)) }
                .filter { it.isNotBlank() }
                .distinct()
                .forEach { name -> counts[name] = (counts[name] ?: 0) + 1 }
        }
        return counts.entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .map { it.key to it.value }
    }

    private fun ranked(counts: Map<String, Int>, limit: Int): List<ReadingStatsItemDto> =
        counts.entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .take(limit)
            .map { ReadingStatsItemDto(it.key, it.value.toDouble()) }

    private fun ranked(counts: List<Pair<String, Int>>, limit: Int): List<ReadingStatsItemDto> =
        counts.take(limit).map { ReadingStatsItemDto(it.first, it.second.toDouble()) }

    /** Same shape as the server: first `limit` entries plus an "Other" bucket summing the rest. */
    private fun withOther(counts: List<Pair<String, Int>>, limit: Int): List<ReadingStatsItemDto> {
        if (counts.size <= limit) return ranked(counts, limit)
        val head = ranked(counts, limit)
        val rest = counts.drop(limit).sumOf { it.second }
        return head + ReadingStatsItemDto(OTHER_LABEL, rest.toDouble())
    }

    /** Pages read for one book: its whole page count once completed, the reported page before that. */
    private fun pagesFor(book: LocalBookEntity, row: LocalReadingProgressEntity?): Int {
        if (book.pageCount <= 0 || row == null) return 0
        if (row.completed) return book.pageCount
        return row.page.coerceIn(0, book.pageCount)
    }

    private fun readingDays(
        read: List<Pair<LocalBookEntity, LocalReadingProgressEntity?>>,
        zone: ZoneId,
    ): List<LocalDate> = read
        .mapNotNull { (_, row) ->
            row?.lastReadAtMs?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
        }
        .distinct()
        .sorted()

    private fun longestStreak(days: List<LocalDate>): Int {
        if (days.isEmpty()) return 0
        var longest = 1
        var run = 1
        for (index in 1 until days.size) {
            run = if (ChronoUnit.DAYS.between(days[index - 1], days[index]) == 1L) run + 1 else 1
            if (run > longest) longest = run
        }
        return longest
    }

    /** Streak ending today or yesterday (a day still in progress keeps yesterday's run alive). */
    private fun currentStreak(days: List<LocalDate>, today: LocalDate): Int {
        if (days.isEmpty()) return 0
        val last = days.last()
        if (ChronoUnit.DAYS.between(last, today) > 1L) return 0
        var streak = 1
        for (index in days.size - 1 downTo 1) {
            if (ChronoUnit.DAYS.between(days[index - 1], days[index]) != 1L) break
            streak++
        }
        return streak
    }

    private const val TOP_LIMIT = 10

    /** Mirrors the server's distribution cutoff (first N entries, then an "Other" bucket). */
    private const val DISTRIBUTION_LIMIT = 17

    /** Stand-in for the server's "Other" bucket label (same literal it returns). */
    private const val OTHER_LABEL = "Other"
}

/** The four number sets the stats page draws, aggregated from one pass over the local catalog. */
data class LocalCatalogStatsPayload(
    val summary: ReadingStatsSummaryResponse,
    val activity: ReadingStatsActivityResponse,
    val tops: ReadingStatsTopsResponse,
    val readingMinutes: Int,
)
