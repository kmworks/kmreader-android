package com.kmworks.kmreader.core.local.catalog

import com.kmworks.kmreader.core.local.db.LocalBookEntity
import com.kmworks.kmreader.core.local.db.LocalSeriesEntity
import com.kmworks.kmreader.core.local.importer.LocalBookMetadata
import com.kmworks.kmreader.data.BrowseOptions
import com.kmworks.kmreader.data.ReadStatus
import com.kmworks.kmreader.data.TriState

/**
 * Filtering and ordering for the On My Device catalog.
 *
 * The app's list screens all speak [BrowseOptions] (the same sheet the server lists use), so the
 * local source answers that vocabulary instead of inventing its own. A dimension the local catalog
 * cannot know — languages, age ratings, release years, publication status — is ignored rather than
 * silently emptying the list: a shelf that shows everything is honest, a shelf that shows nothing
 * because of an unset filter is not.
 *
 * Ordering is applied over the whole catalog before the page is cut, so "load more" can never
 * repeat or skip a row when the order changes between requests.
 */
internal object LocalBrowse {

    /** One catalog row with everything a list needs, decoded once per query. */
    class Row(
        val book: LocalBookEntity,
        val metadata: LocalBookMetadata,
        val seriesTitle: String,
        val page: Int,
        val completed: Boolean,
        val lastReadAtMs: Long?,
    ) {
        val readState: ReadStatus
            get() = when {
                completed -> ReadStatus.Read
                page > 0 -> ReadStatus.InProgress
                else -> ReadStatus.Unread
            }

        /** Full-text match over the fields a local import can actually recover. */
        fun matches(needle: String): Boolean =
            book.title.lowercase().contains(needle) ||
                metadata.title.lowercase().contains(needle) ||
                seriesTitle.lowercase().contains(needle) ||
                metadata.writers.any { it.lowercase().contains(needle) } ||
                metadata.genres.any { it.lowercase().contains(needle) } ||
                metadata.publisher.lowercase().contains(needle)
    }

    /** A series with its books, so counts and read state are computed once instead of per row. */
    class SeriesRow(
        val series: LocalSeriesEntity,
        val books: List<Row>,
    ) {
        val title: String get() = series.title
        val bookCount: Int get() = books.size
        val readCount: Int get() = books.count { it.completed }
        val inProgressCount: Int get() = books.count { !it.completed && it.page > 0 }
        val oneshot: Boolean get() = books.size == 1 && books.first().book.oneshot
        val lastReadAtMs: Long? get() = books.mapNotNull { it.lastReadAtMs }.maxOrNull()

        /** All books read counts as READ, a partly read series as IN_PROGRESS (Komga's series semantics). */
        val readState: ReadStatus
            get() = when {
                books.isEmpty() -> ReadStatus.Unread
                readCount == books.size -> ReadStatus.Read
                readCount > 0 || inProgressCount > 0 -> ReadStatus.InProgress
                else -> ReadStatus.Unread
            }

        fun matches(needle: String): Boolean =
            series.title.lowercase().contains(needle) ||
                books.any { it.matches(needle) }
    }

    // ---- Books ----

    fun books(
        rows: List<Row>,
        options: BrowseOptions?,
        term: String?,
        seriesId: String? = null,
        libraryIds: Collection<String>? = null,
    ): List<Row> {
        var result = rows
        if (seriesId != null) result = result.filter { it.book.seriesId == seriesId }
        // On My Device now holds more than one library (the managed shelf plus each linked folder),
        // so a scope choice has to filter here too — it is the same dimension the server filters on.
        if (!libraryIds.isNullOrEmpty()) {
            result = result.filter { it.book.libraryId in libraryIds }
        }
        if (options != null) {
            result = result.filter { matchesReadStatus(it.readState, options.readStatuses) }
            result = result.filter { matchesOneshot(it.book.oneshot, options.oneshot) }
            result = result.filter { matchesBookTerms(it, options) }
        }
        val needle = term?.trim()?.lowercase().orEmpty()
        if (needle.isNotEmpty()) result = result.filter { it.matches(needle) }
        return result.sortedWith(bookComparator(options))
    }

    private fun matchesReadStatus(
        state: ReadStatus,
        filter: Map<ReadStatus, TriState>,
    ): Boolean {
        if (filter.isEmpty()) return true
        val excluded = filter.filterValues { it == TriState.Exclude }.keys
        if (state in excluded) return false
        val included = filter.filterValues { it == TriState.Include }.keys
        return included.isEmpty() || state in included
    }

    /** null in the options means "no opinion"; Include/Exclude narrow to one-shot or regular books. */
    private fun matchesOneshot(oneshot: Boolean, filter: TriState): Boolean = when (filter) {
        TriState.Include -> oneshot
        TriState.Exclude -> !oneshot
        TriState.Off -> true
    }

    private fun matchesBookTerms(row: Row, options: BrowseOptions): Boolean {
        if (options.authors.isNotEmpty() &&
            !matchesAny(row.metadata.writers, options.authors, options.authorLogicAnd)
        ) {
            return false
        }
        if (options.tags.isNotEmpty() && !matchesAny(row.metadata.genres, options.tags, options.tagLogicAnd)) {
            return false
        }
        if (options.publishers.isNotEmpty() && row.metadata.publisher !in options.publishers) return false
        if (options.genres.isNotEmpty() && options.genres.none { row.metadata.genres.contains(it) }) return false
        return true
    }

    private fun matchesAny(values: List<String>, wanted: List<String>, all: Boolean): Boolean {
        val hits = wanted.count { it in values }
        return if (all) hits == wanted.size else hits > 0
    }

    private fun bookComparator(options: BrowseOptions?): Comparator<Row> {
        val ascending = options?.sortAscending ?: true
        val primary: Comparator<Row> = when (options?.sortField) {
            // "series" is the sheet's default and keeps a series' volumes in reading order.
            "series" -> compareBy<Row>({ it.seriesTitle.lowercase() }, { it.book.numberSort })
            "createdDate" -> compareBy { it.book.createdAtMs }
            "lastModifiedDate" -> compareBy { it.book.lastModifiedAtMs }
            // Release date is the default of an unordered read list, but a local import only keeps the
            // year: without a secondary key every book of one year would fall through to an id order
            // that means nothing, so same-year books keep the series/volume reading order instead.
            "metadata.releaseDate" -> compareBy<Row>(
                { it.metadata.year ?: 0 },
                { it.seriesTitle.lowercase() },
                { it.book.numberSort },
            )
            "readProgress.readDate" -> compareBy { it.lastReadAtMs ?: 0L }
            "media.pagesCount" -> compareBy { it.book.pageCount }
            // fileSize and name have no separate local column: both resolve to the stored title.
            else -> compareBy { it.book.title.lowercase() }
        }
        // A deterministic tie-break keeps paging stable when the primary key repeats.
        val ordered = primary.thenBy { it.book.bookId }
        return if (ascending) ordered else ordered.reversed()
    }

    // ---- Series ----

    fun series(
        rows: List<SeriesRow>,
        options: BrowseOptions?,
        term: String?,
        excludeOneshot: Boolean = false,
        libraryIds: Collection<String>? = null,
    ): List<SeriesRow> {
        var result = rows
        if (excludeOneshot) result = result.filterNot { it.oneshot }
        if (!libraryIds.isNullOrEmpty()) {
            result = result.filter { it.series.libraryId in libraryIds }
        }
        if (options != null) {
            result = result.filter { matchesReadStatus(it.readState, options.readStatuses) }
            result = result.filter {
                when (options.oneshot) {
                    TriState.Include -> it.oneshot
                    TriState.Exclude -> !it.oneshot
                    TriState.Off -> true
                }
            }
            if (options.publishers.isNotEmpty()) {
                result = result.filter { row ->
                    row.books.any { it.metadata.publisher in options.publishers }
                }
            }
            if (options.genres.isNotEmpty()) {
                result = result.filter { row ->
                    options.genres.any { genre -> row.books.any { genre in it.metadata.genres } }
                }
            }
            if (options.authors.isNotEmpty()) {
                result = result.filter { row ->
                    matchesAny(
                        row.books.flatMap { it.metadata.writers }.distinct(),
                        options.authors,
                        options.authorLogicAnd,
                    )
                }
            }
        }
        val needle = term?.trim()?.lowercase().orEmpty()
        if (needle.isNotEmpty()) result = result.filter { it.matches(needle) }
        return result.sortedWith(seriesComparator(options))
    }

    private fun seriesComparator(options: BrowseOptions?): Comparator<SeriesRow> {
        val ascending = options?.sortAscending ?: true
        val primary: Comparator<SeriesRow> = when (options?.sortField) {
            "createdDate" -> compareBy { it.series.createdAtMs }
            "lastModifiedDate" -> compareBy { it.series.lastModifiedAtMs }
            "readDate" -> compareBy { it.lastReadAtMs ?: 0L }
            "booksCount" -> compareBy { it.bookCount }
            // A series has no release date of its own: its newest book's year stands in, and the title
            // keeps same-year series in a readable order instead of an id order.
            "booksMetadata.releaseDate" -> compareBy<SeriesRow>(
                { row -> row.books.mapNotNull { it.metadata.year }.maxOrNull() ?: 0 },
                { it.series.title.lowercase() },
            )
            // "random" must stay stable within one browse session, so it is derived from the id rather
            // than shuffled: the same catalog yields the same order on every page request.
            "random" -> compareBy { it.series.seriesId.hashCode() }
            else -> compareBy { it.series.title.lowercase() }
        }
        val ordered = primary.thenBy { it.series.seriesId }
        return if (ascending) ordered else ordered.reversed()
    }
}
