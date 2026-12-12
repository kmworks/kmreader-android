package com.kmworks.kmreader.core.local.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert

@Dao
abstract class LocalCatalogDao {

    @Query("SELECT * FROM local_sources ORDER BY createdAtMs")
    abstract suspend fun sources(): List<LocalSourceEntity>

    @Query("SELECT * FROM local_sources WHERE libraryId = :libraryId")
    abstract suspend fun source(libraryId: String): LocalSourceEntity?

    @Upsert
    abstract suspend fun upsertSource(source: LocalSourceEntity)

    @Query("SELECT * FROM local_series WHERE libraryId = :libraryId ORDER BY title")
    abstract suspend fun seriesForLibrary(libraryId: String): List<LocalSeriesEntity>

    /** Every series row, across the managed library and each linked folder. */
    @Query("SELECT * FROM local_series ORDER BY title")
    abstract suspend fun allSeries(): List<LocalSeriesEntity>

    @Query("SELECT * FROM local_series WHERE seriesId = :seriesId")
    abstract suspend fun series(seriesId: String): LocalSeriesEntity?

    @Upsert
    abstract suspend fun upsertSeries(series: LocalSeriesEntity)

    @Query("SELECT * FROM local_books WHERE bookId = :bookId")
    abstract suspend fun book(bookId: String): LocalBookEntity?

    @Query(
        """
        SELECT * FROM local_books
        WHERE libraryId = :libraryId
        ORDER BY numberSort, title
        LIMIT :limit OFFSET :offset
        """,
    )
    abstract suspend fun books(
        libraryId: String,
        limit: Int,
        offset: Int,
    ): List<LocalBookEntity>

    @Query("SELECT * FROM local_books WHERE seriesId = :seriesId ORDER BY numberSort, title")
    abstract suspend fun booksForSeries(seriesId: String): List<LocalBookEntity>

    @Query("SELECT * FROM local_books WHERE libraryId = :libraryId ORDER BY numberSort, title")
    abstract suspend fun booksForLibrary(libraryId: String): List<LocalBookEntity>

    /** Whole catalog in reading order; the shelf groups it in memory (the catalog is one device's library). */
    @Query("SELECT * FROM local_books ORDER BY numberSort, title")
    abstract suspend fun allBooks(): List<LocalBookEntity>

    /**
     * Rows the one-time backfill must re-read: an EPUB whose comic page list was never stored
     * (`comicPagesJson IS NULL`), or any row parsed by an older build — the parser may now read a
     * field the row does not carry (the file's reading direction). Both checks terminate: the
     * backfill writes the answer (`"[]"` for a non-comic) and the current parser version.
     */
    @Query(
        """
        SELECT * FROM local_books
        WHERE (mediaType = :epubMediaType AND comicPagesJson IS NULL)
           OR metadataParserVersion < :parserVersion
        """,
    )
    abstract suspend fun booksNeedingBackfill(
        epubMediaType: String,
        parserVersion: Int,
    ): List<LocalBookEntity>

    @Query("SELECT COUNT(*) FROM local_books")
    abstract suspend fun bookCount(): Int

    /** Size of one library (managed shelf or a linked folder), for the local-libraries page. */
    @Query("SELECT COUNT(*) FROM local_books WHERE libraryId = :libraryId")
    abstract suspend fun bookCountForLibrary(libraryId: String): Int

    /** Next/previous volume inside a series, used by the reader's end page. */
    @Query(
        """
        SELECT * FROM local_books
        WHERE seriesId = :seriesId AND (numberSort > :numberSort OR (numberSort = :numberSort AND title > :title))
        ORDER BY numberSort, title
        LIMIT 1
        """,
    )
    abstract suspend fun nextInSeries(seriesId: String, numberSort: Float, title: String): LocalBookEntity?

    @Query(
        """
        SELECT * FROM local_books
        WHERE seriesId = :seriesId AND (numberSort < :numberSort OR (numberSort = :numberSort AND title < :title))
        ORDER BY numberSort DESC, title DESC
        LIMIT 1
        """,
    )
    abstract suspend fun previousInSeries(seriesId: String, numberSort: Float, title: String): LocalBookEntity?

    @Upsert
    abstract suspend fun upsertBook(book: LocalBookEntity)

    @Query("SELECT * FROM local_book_files WHERE libraryId = :libraryId AND locationKey = :locationKey")
    abstract suspend fun file(libraryId: String, locationKey: String): LocalBookFileEntity?

    @Query("SELECT * FROM local_book_files WHERE bookId = :bookId LIMIT 1")
    abstract suspend fun fileForBook(bookId: String): LocalBookFileEntity?

    /** Every source row of one library, used by a scan to decide what is still there. */
    @Query("SELECT * FROM local_book_files WHERE libraryId = :libraryId")
    abstract suspend fun filesForLibrary(libraryId: String): List<LocalBookFileEntity>

    @Query("SELECT * FROM local_book_files WHERE libraryId = :libraryId AND fullHash = :fullHash LIMIT 1")
    abstract suspend fun fileByFullHash(libraryId: String, fullHash: String): LocalBookFileEntity?

    @Upsert
    abstract suspend fun upsertFile(file: LocalBookFileEntity)

    /** Drops one source row without touching the book; used when a moved file adopts its old row. */
    @Query("DELETE FROM local_book_files WHERE libraryId = :libraryId AND locationKey = :locationKey")
    abstract suspend fun deleteFileRow(libraryId: String, locationKey: String)

    @Upsert
    abstract suspend fun upsertSeriesSource(source: LocalSeriesSourceEntity)

    @Upsert
    abstract suspend fun upsertMetadata(entries: List<LocalMetadataIndexEntity>)

    @Upsert
    abstract suspend fun upsertProgress(progress: LocalReadingProgressEntity)

    @Query("SELECT * FROM local_reading_progress WHERE bookId = :bookId")
    abstract suspend fun progress(bookId: String): LocalReadingProgressEntity?

    @Query("SELECT * FROM local_reading_progress")
    abstract suspend fun allProgress(): List<LocalReadingProgressEntity>

    @Upsert
    abstract suspend fun upsertEpubPosition(position: LocalEpubPositionEntity)

    @Query("SELECT * FROM local_epub_positions WHERE bookId = :bookId")
    abstract suspend fun epubPosition(bookId: String): LocalEpubPositionEntity?

    @Upsert
    abstract suspend fun upsertEpubBookmark(bookmark: LocalEpubBookmarkEntity)

    @Query(
        """
        SELECT * FROM local_epub_bookmarks
        WHERE bookId = :bookId
        ORDER BY chapterIndex, chapterFraction, createdAtMs
        """,
    )
    abstract suspend fun epubBookmarks(bookId: String): List<LocalEpubBookmarkEntity>

    @Query("DELETE FROM local_books WHERE bookId = :bookId")
    abstract suspend fun deleteBookRow(bookId: String)

    @Query("DELETE FROM local_book_files WHERE bookId = :bookId")
    abstract suspend fun deleteBookFiles(bookId: String)

    @Query("DELETE FROM local_metadata_index WHERE bookId = :bookId")
    abstract suspend fun deleteBookMetadata(bookId: String)

    @Query("DELETE FROM local_reading_progress WHERE bookId = :bookId")
    abstract suspend fun deleteBookProgress(bookId: String)

    @Query("DELETE FROM local_epub_positions WHERE bookId = :bookId")
    abstract suspend fun deleteBookPosition(bookId: String)

    @Query("DELETE FROM local_epub_bookmarks WHERE bookId = :bookId")
    abstract suspend fun deleteBookBookmarks(bookId: String)

    @Query("DELETE FROM local_series WHERE seriesId = :seriesId")
    abstract suspend fun deleteSeriesRow(seriesId: String)

    @Query("DELETE FROM local_series_sources WHERE libraryId = :libraryId")
    abstract suspend fun deleteSeriesSourcesForLibrary(libraryId: String)

    /**
     * One kind of series source only. A grouping change rewrites the folder-derived rows and must
     * keep the `epub-metadata` / `comicinfo` ones: those record what a file declared, not where it
     * sat.
     */
    @Query("DELETE FROM local_series_sources WHERE libraryId = :libraryId AND sourceKind = :kind")
    abstract suspend fun deleteSeriesSourcesForLibrary(libraryId: String, kind: String)

    @Query("DELETE FROM local_series WHERE libraryId = :libraryId")
    abstract suspend fun deleteSeriesForLibrary(libraryId: String)

    @Query("DELETE FROM local_sources WHERE libraryId = :libraryId")
    abstract suspend fun deleteSourceRow(libraryId: String)

    // ---- Derived lists (ComicInfo SeriesGroup / AlternateSeries / StoryArc) ----

    @Query("SELECT * FROM local_collections ORDER BY name")
    abstract suspend fun collections(): List<LocalCollectionEntity>

    @Query("SELECT * FROM local_collections WHERE collectionId = :collectionId")
    abstract suspend fun collection(collectionId: String): LocalCollectionEntity?

    @Query("SELECT * FROM local_collection_series")
    abstract suspend fun allCollectionSeries(): List<LocalCollectionSeriesEntity>

    @Query("SELECT * FROM local_collection_series WHERE collectionId = :collectionId")
    abstract suspend fun collectionSeriesFor(collectionId: String): List<LocalCollectionSeriesEntity>

    @Query("SELECT * FROM local_collection_series WHERE seriesId = :seriesId")
    abstract suspend fun collectionSeriesForSeries(seriesId: String): List<LocalCollectionSeriesEntity>

    @Query("SELECT * FROM local_read_list_books WHERE readListId = :readListId")
    abstract suspend fun readListBooksFor(readListId: String): List<LocalReadListBookEntity>

    @Query("SELECT * FROM local_read_list_books WHERE bookId = :bookId")
    abstract suspend fun readListBooksForBook(bookId: String): List<LocalReadListBookEntity>

    @Query("SELECT * FROM local_collections WHERE name = :name")
    abstract suspend fun collectionByName(name: String): LocalCollectionEntity?

    @Query("SELECT * FROM local_read_lists ORDER BY name")
    abstract suspend fun readLists(): List<LocalReadListEntity>

    @Query("SELECT * FROM local_read_lists WHERE readListId = :readListId")
    abstract suspend fun readList(readListId: String): LocalReadListEntity?

    @Query("SELECT * FROM local_read_lists WHERE name = :name")
    abstract suspend fun readListByName(name: String): LocalReadListEntity?

    @Query("SELECT * FROM local_read_list_books")
    abstract suspend fun allReadListBooks(): List<LocalReadListBookEntity>

    @Upsert
    abstract suspend fun upsertCollection(collection: LocalCollectionEntity)

    @Upsert
    abstract suspend fun upsertCollectionSeries(entries: List<LocalCollectionSeriesEntity>)

    @Upsert
    abstract suspend fun upsertReadList(readList: LocalReadListEntity)

    @Upsert
    abstract suspend fun upsertReadListBooks(entries: List<LocalReadListBookEntity>)

    @Query("DELETE FROM local_collections")
    abstract suspend fun deleteAllCollections()

    @Query("DELETE FROM local_collection_series")
    abstract suspend fun deleteAllCollectionSeries()

    @Query("DELETE FROM local_read_lists")
    abstract suspend fun deleteAllReadLists()

    @Query("DELETE FROM local_read_list_books")
    abstract suspend fun deleteAllReadListBooks()

    /** One collection membership row; used when a book's declared groups change. */
    @Query("DELETE FROM local_collection_series WHERE collectionId = :collectionId")
    abstract suspend fun deleteCollectionSeries(collectionId: String)

    @Query("DELETE FROM local_collection_series WHERE collectionId = :collectionId AND seriesId = :seriesId")
    abstract suspend fun deleteCollectionSeriesRow(collectionId: String, seriesId: String)

    @Query("DELETE FROM local_read_list_books WHERE readListId = :readListId")
    abstract suspend fun deleteReadListBooks(readListId: String)

    @Query("DELETE FROM local_read_list_books WHERE readListId = :readListId AND bookId = :bookId")
    abstract suspend fun deleteReadListBookRow(readListId: String, bookId: String)

    /** Last position in a list, so a member added from the UI lands after the ones already there. */
    @Query("SELECT MAX(sortNumber) FROM local_collection_series WHERE collectionId = :collectionId")
    abstract suspend fun maxCollectionSeriesSort(collectionId: String): Float?

    @Query("SELECT MAX(sortNumber) FROM local_read_list_books WHERE readListId = :readListId")
    abstract suspend fun maxReadListBookSort(readListId: String): Float?

    /** Drop a derived list that no file declares any more. */
    @Query("DELETE FROM local_collections WHERE collectionId = :collectionId")
    abstract suspend fun deleteCollectionRow(collectionId: String)

    @Query("DELETE FROM local_read_lists WHERE readListId = :readListId")
    abstract suspend fun deleteReadListRow(readListId: String)

    /**
     * Remove every row owned by one book in a single transaction. The caller deletes the original
     * file first: a failure there must leave the catalog row intact for the next safe reconcile.
     */
    @Transaction
    open suspend fun deleteBookCascade(bookId: String) {
        deleteBookFiles(bookId)
        deleteBookMetadata(bookId)
        deleteBookProgress(bookId)
        deleteBookPosition(bookId)
        deleteBookBookmarks(bookId)
        deleteBookRow(bookId)
    }
}

@Dao
abstract class LocalImportJobDao {

    @Query("SELECT * FROM local_import_jobs WHERE state IN (:states) ORDER BY requestedAtMs")
    abstract suspend fun jobsInStates(states: List<String>): List<LocalImportJobEntity>

    @Query("SELECT * FROM local_import_jobs WHERE jobId = :jobId")
    abstract suspend fun job(jobId: String): LocalImportJobEntity?

    /** Recent jobs for the import sheet, newest first. */
    @Query("SELECT * FROM local_import_jobs ORDER BY requestedAtMs DESC LIMIT :limit")
    abstract suspend fun recent(limit: Int): List<LocalImportJobEntity>

    @Upsert
    abstract suspend fun upsert(job: LocalImportJobEntity)

    @Query("DELETE FROM local_import_jobs WHERE jobId = :jobId")
    abstract suspend fun delete(jobId: String)
}
