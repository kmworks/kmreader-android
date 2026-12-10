package com.kmworks.kmreader.core.local.catalog

import com.kmworks.kmreader.core.api.model.AuthorDto
import com.kmworks.kmreader.core.api.model.BookDto
import com.kmworks.kmreader.core.api.model.BookMetadataAggregationDto
import com.kmworks.kmreader.core.api.model.BookMetadataDto
import com.kmworks.kmreader.core.api.model.MediaDto
import com.kmworks.kmreader.core.api.model.PageDto
import com.kmworks.kmreader.core.api.model.ReadProgressDto
import com.kmworks.kmreader.core.api.model.SeriesDto
import com.kmworks.kmreader.core.api.model.SeriesMetadataDto
import com.kmworks.kmreader.core.data.LocalCoverRegistry
import com.kmworks.kmreader.core.local.LocalIds
import com.kmworks.kmreader.core.local.content.LocalBookFormat
import com.kmworks.kmreader.core.local.content.LocalPageProvider
import com.kmworks.kmreader.core.local.db.LocalBookEntity
import com.kmworks.kmreader.core.local.db.LocalCatalogDao
import com.kmworks.kmreader.core.local.db.LocalImportJobDao
import com.kmworks.kmreader.core.local.db.LocalImportJobEntity
import com.kmworks.kmreader.core.local.db.LocalReadingProgressEntity
import com.kmworks.kmreader.core.local.db.LocalSeriesEntity
import com.kmworks.kmreader.core.local.importer.LocalBookMetadata
import com.kmworks.kmreader.core.local.importer.LocalMetadataCodec
import com.kmworks.kmreader.core.local.reconcile.LocalLibraryReconciler
import com.kmworks.kmreader.core.local.session.LocalInstance
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The On My Device catalog, projected into the Komga DTOs the app already speaks.
 *
 * This is the whole reason Local Mode needs no second set of screens: a local book is a [BookDto]
 * with a `local-book-` id, so the existing mappers, cover registry, detail page and reader work
 * unchanged. What stays local is the *source*: rows from `kmreader_local.db` instead of a server.
 *
 * Reads are plain queries; every write goes through [LocalLibraryReconciler] so file ownership keeps
 * one owner.
 */
@Singleton
class LocalCatalogRepository @Inject constructor(
    private val dao: LocalCatalogDao,
    private val importJobs: LocalImportJobDao,
    private val pages: LocalPageProvider,
    private val reconciler: LocalLibraryReconciler,
) {

    // ---- Series / books ----

    suspend fun books(libraryId: String? = null): List<BookDto> = withContext(Dispatchers.IO) {
        val rows = if (libraryId == null) dao.allBooks() else dao.books(libraryId, Int.MAX_VALUE, 0)
        rows.mapNotNull { book -> bookDto(book) }
    }

    suspend fun booksOfSeries(seriesId: String): List<BookDto> = withContext(Dispatchers.IO) {
        dao.booksForSeries(seriesId).mapNotNull { book -> bookDto(book) }
    }

    suspend fun book(bookId: String): BookDto? = withContext(Dispatchers.IO) {
        dao.book(bookId)?.let { bookDto(it) }
    }

    suspend fun seriesById(seriesId: String): SeriesDto? = withContext(Dispatchers.IO) {
        val series = dao.series(seriesId) ?: return@withContext null
        val progress = dao.allProgress().associateBy { it.bookId }
        seriesDto(series, dao.booksForSeries(seriesId), progress)
    }

    suspend fun bookCount(): Int = withContext(Dispatchers.IO) { dao.bookCount() }

    suspend fun pages(bookId: String): List<PageDto> = pages.pages(bookId)

    suspend fun progress(bookId: String): LocalReadingProgressEntity? = withContext(Dispatchers.IO) {
        dao.progress(bookId)
    }

    /**
     * Previous/next volume in the same series. A one-shot (or a series of one) has no neighbours, so
     * the end page shows "finished" instead of an empty card.
     */
    suspend fun adjacent(bookId: String): Pair<BookDto?, BookDto?>? = withContext(Dispatchers.IO) {
        val book = dao.book(bookId) ?: return@withContext null
        val seriesId = book.seriesId ?: return@withContext null
        val previous = dao.previousInSeries(seriesId, book.numberSort, book.title)?.let { bookDto(it) }
        val next = dao.nextInSeries(seriesId, book.numberSort, book.title)?.let { bookDto(it) }
        previous to next
    }

    // ---- Writes ----

    /** Reading progress from the reader; the same rows the shelf shows as read/unread. */
    suspend fun updateProgress(bookId: String, page: Int, completed: Boolean): Boolean =
        withContext(Dispatchers.IO) {
            val book = dao.book(bookId) ?: return@withContext false
            val safePage = page.coerceIn(0, book.pageCount.coerceAtLeast(0))
            dao.upsertProgress(
                LocalReadingProgressEntity(
                    bookId = bookId,
                    page = safePage,
                    completed = completed || (book.pageCount > 0 && safePage >= book.pageCount),
                    lastReadAtMs = System.currentTimeMillis(),
                    updatedAtMs = System.currentTimeMillis(),
                ),
            )
            true
        }

    suspend fun setCompleted(bookId: String, completed: Boolean): Boolean = withContext(Dispatchers.IO) {
        val book = dao.book(bookId) ?: return@withContext false
        val existing = dao.progress(bookId)
        dao.upsertProgress(
            LocalReadingProgressEntity(
                bookId = bookId,
                page = if (completed) book.pageCount else 0,
                completed = completed,
                readingTimeSeconds = existing?.readingTimeSeconds ?: 0,
                lastReadAtMs = System.currentTimeMillis(),
                updatedAtMs = System.currentTimeMillis(),
            ),
        )
        true
    }

    /**
     * "Delete from device": the reconciler removes the managed original first and only then the
     * rows, so a failed file deletion can never leave a book the user can no longer reach.
     */
    suspend fun deleteBook(bookId: String): Boolean {
        val deleted = reconciler.deleteManagedBook(bookId)
        if (deleted) {
            pages.deleteDerived(bookId)
            LocalCoverRegistry.remove(bookId)
        }
        return deleted
    }

    suspend fun importJobs(limit: Int = 20): List<LocalImportJobEntity> = withContext(Dispatchers.IO) {
        importJobs.recent(limit)
    }

    // ---- Projection ----

    private suspend fun bookDto(book: LocalBookEntity): BookDto? {
        val metadata = LocalMetadataCodec.decode(book.metadataJson)
        val progress = dao.progress(book.bookId)
        val series = book.seriesId?.let { dao.series(it) }
        val file = dao.fileForBook(book.bookId)
        LocalCoverRegistry.put(book.bookId, pages.coverFile(book.bookId))
        return BookDto(
            id = book.bookId,
            libraryId = book.libraryId,
            seriesId = book.seriesId.orEmpty(),
            seriesTitle = series?.title ?: metadata.seriesTitle,
            name = metadata.title.ifBlank { book.title },
            number = metadata.number.toIntOrNull() ?: book.numberSort.toInt(),
            oneshot = book.oneshot,
            media = MediaDto(
                mediaType = book.mediaType,
                pagesCount = book.pageCount,
                status = book.mediaStatus,
                mediaProfile = if (LocalBookFormat.isPdf(book.mediaType)) "PDF" else "DIVINA",
            ),
            metadata = metadata.toBookMetadataDto(),
            readProgress = progress?.toReadProgressDto(),
            sizeBytes = file?.sizeBytes ?: 0L,
            created = iso(book.createdAtMs),
            lastModified = iso(book.lastModifiedAtMs),
            fileLastModified = iso(book.lastModifiedAtMs),
            fileHash = file?.fullHash.orEmpty(),
        )
    }

    private suspend fun seriesDto(
        series: LocalSeriesEntity,
        books: List<LocalBookEntity>,
        progress: Map<String, LocalReadingProgressEntity>,
    ): SeriesDto {
        val read = books.count { progress[it.bookId]?.completed == true }
        val inProgress = books.count { row ->
            val p = progress[row.bookId]
            p != null && !p.completed && p.page > 0
        }
        val metadata = books.map { LocalMetadataCodec.decode(it.metadataJson) }
        val authors = metadata.flatMap { it.writers }.distinct().map { AuthorDto(name = it, role = "writer") }
        val tags = metadata.flatMap { it.genres }.distinct().toSet()
        val first = metadata.firstOrNull()
        LocalCoverRegistry.put(series.seriesId, pages.seriesCoverFile(series.seriesId))
        return SeriesDto(
            id = series.seriesId,
            libraryId = series.libraryId,
            name = series.title,
            oneshot = books.size == 1 && books.first().oneshot,
            booksCount = books.size,
            booksReadCount = read,
            booksInProgressCount = inProgress,
            booksUnreadCount = (books.size - read).coerceAtLeast(0),
            created = iso(series.createdAtMs),
            lastModified = iso(series.lastModifiedAtMs),
            fileLastModified = iso(series.lastModifiedAtMs),
            metadata = SeriesMetadataDto(
                title = series.title,
                readingDirection = series.readDirection ?: "LEFT_TO_RIGHT",
                summary = first?.summary.orEmpty(),
                publisher = first?.publisher.orEmpty(),
                genres = tags,
                status = "ONGOING",
                totalBookCount = books.size,
            ),
            booksMetadata = BookMetadataAggregationDto(
                authors = authors,
                summary = first?.summary.orEmpty(),
                tags = tags,
            ),
        )
    }

    private fun LocalBookMetadata.toBookMetadataDto(): BookMetadataDto = BookMetadataDto(
        title = title,
        number = number,
        numberSort = number.toFloatOrNull() ?: 0f,
        summary = summary,
        authors = writers.map { AuthorDto(name = it, role = "writer") },
        tags = genres.toSet(),
        releaseDate = year?.let { "$it-01-01" },
    )

    private fun LocalReadingProgressEntity.toReadProgressDto(): ReadProgressDto = ReadProgressDto(
        page = page,
        completed = completed,
        readDate = lastReadAtMs?.let(::iso).orEmpty(),
        lastModified = iso(updatedAtMs),
        created = iso(updatedAtMs),
    )

    private fun iso(epochMs: Long): String = Instant.ofEpochMilli(epochMs).toString()

    private companion object {
        const val MANAGED_LIBRARY_NAME = "On My Device"
    }
}

/** True when a DTO id names a local book (the dispatch test used by the repositories). */
fun String?.isLocalBookId(): Boolean = LocalIds.isBook(this)

fun String?.isLocalSeriesId(): Boolean = LocalIds.isSeries(this)
