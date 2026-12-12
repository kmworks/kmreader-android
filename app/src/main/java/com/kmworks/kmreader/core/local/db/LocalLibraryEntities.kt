package com.kmworks.kmreader.core.local.db

import androidx.room.Entity
import androidx.room.Index

/**
 * Durable Local Mode catalog. Unlike `kmreader_cache.db`, nothing here is a disposable server
 * cache: a schema upgrade must migrate these rows, and no server cache cleanup may touch them.
 *
 * Every id is a stable string. Compose's in-process Int stable ids are session-local hashes and
 * must never enter this schema.
 */

/** managed = copied into app storage; linked = read in place through SAF. */
object LocalSourceKind {
    const val MANAGED = "managed"
    const val LINKED = "linked"
}

object LocalSourceScanState {
    const val IDLE = "idle"
    const val SCANNING = "scanning"
    const val FAILED = "failed"
}

@Entity(
    tableName = "local_sources",
    primaryKeys = ["libraryId"],
    indices = [Index("kind")],
)
data class LocalSourceEntity(
    val libraryId: String,
    val kind: String,
    val displayName: String,
    /** SAF tree URI for linked folders; null for the managed library. */
    val treeUri: String? = null,
    /**
     * Treat every file in a linked folder as its own one-shot book, instead of reading a first-level
     * sub-directory as a series. Off by default, which is the folder rule a linked library starts
     * with; the managed library ignores it (an import carries its own grouping).
     */
    val oneshotLibrary: Boolean = false,
    val createdAtMs: Long,
    val lastScanAtMs: Long? = null,
    val scanState: String = LocalSourceScanState.IDLE,
    val scanError: String? = null,
)

@Entity(
    tableName = "local_series",
    primaryKeys = ["seriesId"],
    indices = [
        Index("libraryId"),
        Index(value = ["libraryId", "title"]),
    ],
)
data class LocalSeriesEntity(
    val seriesId: String,
    val libraryId: String,
    val title: String,
    /** DIVINA reading direction ("LEFT_TO_RIGHT" / "RIGHT_TO_LEFT" / "WEBTOON") when known. */
    val readDirection: String? = null,
    val bookCount: Int = 0,
    val unreadCount: Int = 0,
    val createdAtMs: Long,
    val lastModifiedAtMs: Long,
    val metadataJson: String = "{}",
    val metadataParserVersion: Int = 0,
    /** The user edited this metadata on device: a rescan must not overwrite it with the file's. */
    val metadataEdited: Boolean = false,
)

@Entity(
    tableName = "local_books",
    primaryKeys = ["bookId"],
    indices = [
        Index("libraryId"),
        Index("seriesId"),
        Index(value = ["libraryId", "numberSort"]),
    ],
)
data class LocalBookEntity(
    val bookId: String,
    val libraryId: String,
    val seriesId: String? = null,
    val title: String,
    val number: String,
    /** CBZ / CBR / ZIP / RAR / EPUB / PDF, or the media type the reader will use. */
    val mediaType: String,
    val pageCount: Int,
    val numberSort: Float,
    val oneshot: Boolean,
    val mediaStatus: String = "UNKNOWN",
    /** null = not analysed yet; false must not be treated as "analysed and incompatible". */
    val epubDivinaCompatible: Boolean? = null,
    /**
     * A comic EPUB's page list (`[{"href":"OEBPS/images/1.jpg","mediaType":"image/jpeg"}]`).
     * null = not analysed yet; `"[]"` = analysed and not a comic. Persisted so the reader and the
     * routing flag come from one detection pass (iOS stores `book.pages`, Komga stores `media.pages`).
     */
    val comicPagesJson: String? = null,
    val createdAtMs: Long,
    val lastModifiedAtMs: Long,
    val metadataJson: String = "{}",
    val metadataParserVersion: Int = 0,
    /** The user edited this metadata on device: a rescan must not overwrite it with the file's. */
    val metadataEdited: Boolean = false,
)

/**
 * The source file of a book. `ownsSourceFile` is intentionally absent: a local source is never
 * owned by the cache, and deletion is always an explicit user action by the reconciler.
 */
@Entity(
    tableName = "local_book_files",
    primaryKeys = ["libraryId", "locationKey"],
    indices = [
        Index("bookId"),
        Index(value = ["libraryId", "fullHash"]),
    ],
)
data class LocalBookFileEntity(
    val libraryId: String,
    val locationKey: String,
    val bookId: String,
    val sourceKind: String,
    /** SAF document id when linked; null for managed private files. */
    val documentId: String? = null,
    val displayPath: String? = null,
    val displayName: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val partialHash: String? = null,
    val fullHash: String? = null,
    val metadataParserVersion: Int = 0,
    val recordedAtMs: Long,
)

/** Stable source key for folder-derived series and EPUB metadata series (rename/move safe). */
@Entity(
    tableName = "local_series_sources",
    primaryKeys = ["libraryId", "sourceKey"],
    indices = [Index("seriesId")],
)
data class LocalSeriesSourceEntity(
    val libraryId: String,
    val sourceKey: String,
    val seriesId: String,
    /** folder / epub-metadata / comicinfo, so a later parser can re-evaluate only its own rows. */
    val sourceKind: String,
    val updatedAtMs: Long,
)

/** Scalar projection of searchable metadata; avoids `json_extract` scans over the whole catalog. */
@Entity(
    tableName = "local_metadata_index",
    primaryKeys = ["bookId", "kind", "value"],
    indices = [
        Index("bookId"),
        Index(value = ["kind", "value"]),
    ],
)
data class LocalMetadataIndexEntity(
    val bookId: String,
    val kind: String,
    val value: String,
    val normalizedValue: String,
)

@Entity(tableName = "local_reading_progress", primaryKeys = ["bookId"])
data class LocalReadingProgressEntity(
    val bookId: String,
    val page: Int,
    val completed: Boolean,
    val readingTimeSeconds: Long = 0,
    val lastReadAtMs: Long? = null,
    val updatedAtMs: Long,
)

@Entity(tableName = "local_epub_positions", primaryKeys = ["bookId"])
data class LocalEpubPositionEntity(
    val bookId: String,
    val locatorJson: String,
    val totalProgression: Float,
    val updatedAtMs: Long,
)

@Entity(
    tableName = "local_epub_bookmarks",
    primaryKeys = ["bookmarkId"],
    indices = [Index("bookId")],
)
data class LocalEpubBookmarkEntity(
    val bookmarkId: String,
    val bookId: String,
    val chapterHref: String,
    val chapterIndex: Int,
    val chapterFraction: Float,
    val totalProgression: Float,
    val chapterTitle: String,
    val createdAtMs: Long,
    val modifiedAtMs: Long,
)

/** What declared a list: a ComicInfo field, or the user creating it on the device. */
object LocalListSourceKind {
    const val SERIES_GROUP = "series-group"
    const val ALTERNATE_SERIES = "alternate-series"
    const val STORY_ARC = "story-arc"
    const val MANUAL = "manual"
}

/**
 * Who owns a list row: the file that declares it, or the user.
 *
 * A derived row is re-computed on every scan; a `user` row is intent and must survive it — that is
 * how "put this series in the collection" and "rename this ComicInfo collection" outlive a rescan
 * that would otherwise re-derive the file's version.
 */
object LocalListOrigin {
    const val DERIVED = "derived"
    const val USER = "user"
}

/**
 * A collection. Komga's collections hold *series*, not books, so membership is a series id even
 * though a ComicInfo `<SeriesGroup>` is read from one volume's metadata.
 *
 * Lists are catalog-wide rather than per library: Komga keys an imported list on its name, and the
 * same name in two linked folders is one collection there too.
 *
 * The row outlives a scan in two ways ([origin], [deleted]): a renamed ComicInfo collection keeps its
 * name, and a deleted one stays a tombstone so the next derivation cannot bring it back.
 */
@Entity(
    tableName = "local_collections",
    primaryKeys = ["collectionId"],
    indices = [Index("name")],
)
data class LocalCollectionEntity(
    val collectionId: String,
    val name: String,
    val ordered: Boolean = false,
    val sourceKind: String = LocalListSourceKind.SERIES_GROUP,
    val createdAtMs: Long,
    val lastModifiedAtMs: Long,
    val origin: String = LocalListOrigin.DERIVED,
    /** Deleted by the user: hidden from every read, kept so a scan does not re-create the list. */
    val deleted: Boolean = false,
)

/**
 * One collection member. [origin] says who put it there; [removed] is the user taking a member out
 * of a **derived** collection — a tombstone, because the declaration would otherwise add it back on
 * the next scan. A user-added member is removed by deleting the row instead.
 */
@Entity(
    tableName = "local_collection_series",
    primaryKeys = ["collectionId", "seriesId"],
    indices = [Index("seriesId")],
)
data class LocalCollectionSeriesEntity(
    val collectionId: String,
    val seriesId: String,
    /** Position inside an ordered collection; 0 for the unordered ones ComicInfo produces. */
    val sortNumber: Float = 0f,
    val origin: String = LocalListOrigin.DERIVED,
    val removed: Boolean = false,
)

/** A read list; holds books, in order. See [LocalCollectionEntity] for [origin] and [deleted]. */
@Entity(
    tableName = "local_read_lists",
    primaryKeys = ["readListId"],
    indices = [Index("name")],
)
data class LocalReadListEntity(
    val readListId: String,
    val name: String,
    val summary: String = "",
    val ordered: Boolean = true,
    val sourceKind: String = LocalListSourceKind.ALTERNATE_SERIES,
    val createdAtMs: Long,
    val lastModifiedAtMs: Long,
    val origin: String = LocalListOrigin.DERIVED,
    val deleted: Boolean = false,
)

@Entity(
    tableName = "local_read_list_books",
    primaryKeys = ["readListId", "bookId"],
    indices = [Index("bookId")],
)
data class LocalReadListBookEntity(
    val readListId: String,
    val bookId: String,
    /** `<AlternateNumber>` / `<StoryArcNumber>`: the list's own order, not the series number. */
    val sortNumber: Float = 0f,
    val origin: String = LocalListOrigin.DERIVED,
    val removed: Boolean = false,
)

object LocalImportState {
    const val QUEUED = "queued"
    const val COPYING = "copying"
    const val VALIDATING = "validating"
    const val COMMITTING = "committing"
    const val COMPLETED = "completed"
    const val FAILED = "failed"
    const val CANCELLED = "cancelled"
}

/**
 * Durable import queue. It outlives the process on purpose: a staging file plus this row is enough
 * to resume an import after a kill, and an unresumable source must become an explicit failure
 * rather than silently disappearing.
 */
@Entity(
    tableName = "local_import_jobs",
    primaryKeys = ["jobId"],
    indices = [
        Index("state"),
        Index("requestedAtMs"),
    ],
)
data class LocalImportJobEntity(
    val jobId: String,
    val libraryId: String? = null,
    /** content:// URI or a managed staging reference; never a file path the UI can mutate. */
    val sourceUri: String,
    val displayName: String,
    val stagingPath: String? = null,
    val state: String = LocalImportState.QUEUED,
    val attempt: Int = 0,
    val errorCode: String? = null,
    val errorMessage: String? = null,
    val requestedAtMs: Long,
    val startedAtMs: Long? = null,
    val finishedAtMs: Long? = null,
)
