package com.kmworks.kmreader.core.sse

import com.kmworks.kmreader.core.data.ContentChange
import com.kmworks.kmreader.core.data.ContentChangeKind
import com.kmworks.kmreader.core.data.booksChanged
import com.kmworks.kmreader.core.data.collectionsChanged
import com.kmworks.kmreader.core.data.librariesChanged
import com.kmworks.kmreader.core.data.readListsChanged
import com.kmworks.kmreader.core.data.seriesChanged
import com.kmworks.kmreader.core.data.smartListsChanged
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * One SSE event turned into something a screen can act on.
 *
 * [change] is null for events that need no reaction (task queue, session, keep-alives). [coverDtoIds] names the
 * entities whose cover cache must be dropped; a cover is fetched again by URL, so the payload only says "this
 * picture changed", never what it looks like now.
 */
data class ParsedSseChange(
    val change: ContentChange?,
    val coverDtoIds: Set<String> = emptySet(),
)

/**
 * Turns SSE payloads into [ContentChange]s.
 *
 * Komga's payloads are deliberately thin — ids only, no field values (`{"bookId": "...", "seriesId": "..."}`) — so
 * nothing here can fabricate a value-level patch. The event name says what happened to the id: added, deleted, or
 * merely "changed". "Changed" becomes [ContentChangeKind.Touched]: screens re-read just the rows they show, one
 * request per row, and patch them. Nothing here reaches the network.
 *
 * Payloads that fail to decode and event names this app does not model become [ContentChange.Unknown], which every
 * screen handles by re-reading its query once (debounced) instead of guessing.
 */
@Singleton
class SseChangeParser @Inject constructor() {

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Progress events carry only an id, but the offline progress mirror needs to know *which* book
     * to re-read so another client's change is visible on the next offline resume. Returned
     * separately from [parse], whose [ContentChange] deliberately carries no values.
     */
    fun readProgressEntity(event: SseEvent): Pair<String, String>? {
        if (event.name !in PROGRESS_EVENTS) return null
        val id = when (event.name) {
            "ReadProgressChanged", "ReadProgressDeleted" ->
                runCatching { json.decodeFromString<BookPayload>(event.data).bookId }.getOrNull()
            else ->
                runCatching { json.decodeFromString<SeriesPayload>(event.data).seriesId }.getOrNull()
        } ?: return null
        return event.name to id
    }

    fun parse(event: SseEvent): ParsedSseChange? {
        val name = event.name
        // Nothing to act on: the long connection's keep-alive, the task queue counter and the session expiry
        // (RootViewModel logs out on that one). The queue counter is not dropped, it is read by [parseTaskQueue].
        if (name.startsWith("Task") || name == "SessionExpired") return null
        if (CONTENT_EVENT_PREFIXES.none { name.startsWith(it) }) return null

        return when (name) {
            // Libraries --------------------------------------------------------------------------------------
            // Not a row: a screen that shows library lists or library-scoped menus re-reads them, and a screen that
            // observes changes reloads on anything it cannot patch. These used to be dropped here (the prefix
            // filter excluded "Library"), so a library added, renamed or removed on another device never reached
            // the Browse scope, the download filters, the stats or the media-management screens.
            "LibraryAdded" -> decodable<LibraryPayload>(event.data) { payload ->
                payload.libraryId?.let { ParsedSseChange(librariesChanged(listOf(it), ContentChangeKind.Created)) }
            }

            "LibraryDeleted" -> decodable<LibraryPayload>(event.data) { payload ->
                payload.libraryId?.let { ParsedSseChange(librariesChanged(listOf(it), ContentChangeKind.Deleted)) }
            }

            "LibraryChanged" -> decodable<LibraryPayload>(event.data) { payload ->
                payload.libraryId?.let { ParsedSseChange(librariesChanged(listOf(it), ContentChangeKind.MetadataChanged)) }
            }

            // Books ------------------------------------------------------------------------------------------
            "BookAdded", "BookImported" -> decodable<BookPayload>(event.data) { payload ->
                payload.bookId?.let { ParsedSseChange(booksChanged(listOf(it), ContentChangeKind.Created, libraryId = payload.libraryId)) }
            }

            "BookDeleted" -> decodable<BookPayload>(event.data) { payload ->
                payload.bookId?.let { ParsedSseChange(booksChanged(listOf(it), ContentChangeKind.Deleted, libraryId = payload.libraryId)) }
            }

            "BookChanged" -> decodable<BookPayload>(event.data) { payload ->
                payload.bookId?.let { ParsedSseChange(booksChanged(listOf(it), ContentChangeKind.Touched, libraryId = payload.libraryId)) }
            }

            "ThumbnailBookAdded", "ThumbnailBookDeleted" -> decodable<BookPayload>(event.data) { payload ->
                payload.bookId?.let {
                    // Cover-only: the row itself did not change, so no screen needs to re-read it.
                    ParsedSseChange(change = null, coverDtoIds = setOf(it))
                }
            }

            // Series -----------------------------------------------------------------------------------------
            "SeriesAdded" -> decodable<SeriesPayload>(event.data) { payload ->
                payload.seriesId?.let { ParsedSseChange(seriesChanged(listOf(it), ContentChangeKind.Created, libraryId = payload.libraryId)) }
            }

            "SeriesDeleted" -> decodable<SeriesPayload>(event.data) { payload ->
                payload.seriesId?.let { ParsedSseChange(seriesChanged(listOf(it), ContentChangeKind.Deleted, libraryId = payload.libraryId)) }
            }

            "SeriesChanged" -> decodable<SeriesPayload>(event.data) { payload ->
                payload.seriesId?.let { ParsedSseChange(seriesChanged(listOf(it), ContentChangeKind.Touched, libraryId = payload.libraryId)) }
            }

            "ThumbnailSeriesAdded", "ThumbnailSeriesDeleted" -> decodable<SeriesPayload>(event.data) { payload ->
                payload.seriesId?.let {
                    ParsedSseChange(change = null, coverDtoIds = setOf(it))
                }
            }

            // Reading progress -------------------------------------------------------------------------------
            "ReadProgressChanged" -> decodable<BookPayload>(event.data) { payload ->
                payload.bookId?.let { ParsedSseChange(booksChanged(listOf(it), ContentChangeKind.Touched, libraryId = payload.libraryId)) }
            }

            "ReadProgressDeleted" -> decodable<BookPayload>(event.data) { payload ->
                payload.bookId?.let {
                    ParsedSseChange(
                        booksChanged(
                            listOf(it), ContentChangeKind.ReadStateChanged, read = false, libraryId = payload.libraryId,
                        ),
                    )
                }
            }

            "ReadProgressSeriesChanged", "ReadProgressSeriesDeleted" ->
                decodable<SeriesPayload>(event.data) { payload ->
                    payload.seriesId?.let { ParsedSseChange(seriesChanged(listOf(it), ContentChangeKind.Touched, libraryId = payload.libraryId)) }
                }

            // Collections ------------------------------------------------------------------------------------
            "CollectionAdded" -> decodable<CollectionPayload>(event.data) { payload ->
                payload.collectionId?.let {
                    ParsedSseChange(collectionsChanged(listOf(it), ContentChangeKind.Created))
                }
            }

            "CollectionDeleted" -> decodable<CollectionPayload>(event.data) { payload ->
                payload.collectionId?.let {
                    ParsedSseChange(collectionsChanged(listOf(it), ContentChangeKind.Deleted))
                }
            }

            "CollectionChanged" -> decodable<CollectionPayload>(event.data) { payload ->
                payload.collectionId?.let {
                    ParsedSseChange(collectionsChanged(listOf(it), ContentChangeKind.Touched))
                }
            }

            "ThumbnailSeriesCollectionAdded", "ThumbnailSeriesCollectionDeleted" ->
                decodable<CollectionPayload>(event.data) { payload ->
                    payload.collectionId?.let {
                        ParsedSseChange(change = null, coverDtoIds = setOf(it))
                    }
                }

            // Read lists -------------------------------------------------------------------------------------
            "ReadListAdded" -> decodable<ReadListPayload>(event.data) { payload ->
                payload.readListId?.let { ParsedSseChange(readListsChanged(listOf(it), ContentChangeKind.Created)) }
            }

            "ReadListDeleted" -> decodable<ReadListPayload>(event.data) { payload ->
                payload.readListId?.let { ParsedSseChange(readListsChanged(listOf(it), ContentChangeKind.Deleted)) }
            }

            "ReadListChanged" -> decodable<ReadListPayload>(event.data) { payload ->
                payload.readListId?.let { ParsedSseChange(readListsChanged(listOf(it), ContentChangeKind.Touched)) }
            }

            "ThumbnailReadListAdded", "ThumbnailReadListDeleted" -> decodable<ReadListPayload>(event.data) { payload ->
                payload.readListId?.let {
                    ParsedSseChange(change = null, coverDtoIds = setOf(it))
                }
            }

            // Smart lists ------------------------------------------------------------------------------------
            "SmartListAdded" -> decodable<SmartListPayload>(event.data) { payload ->
                payload.smartListId?.let {
                    ParsedSseChange(smartListsChanged(listOf(it), ContentChangeKind.Created))
                }
            }

            "SmartListDeleted" -> decodable<SmartListPayload>(event.data) { payload ->
                payload.smartListId?.let {
                    ParsedSseChange(smartListsChanged(listOf(it), ContentChangeKind.Deleted))
                }
            }

            "SmartListChanged" -> decodable<SmartListPayload>(event.data) { payload ->
                payload.smartListId?.let {
                    ParsedSseChange(smartListsChanged(listOf(it), ContentChangeKind.Touched))
                }
            }

            "SmartListThumbnailChanged" -> decodable<SmartListPayload>(event.data) { payload ->
                payload.smartListId?.let { ParsedSseChange(change = null, coverDtoIds = setOf(it)) }
            }

            else -> ParsedSseChange(ContentChange.Unknown)
        }
    }

    /**
     * The `TaskQueueStatus` frame: the server's whole queue (`count` plus per-type counts), re-sent every 10 s while
     * tasks run. It is not a content delta — no row changed — so it does not travel through [parse], and its
     * consumer is [TaskQueueStore] rather than the change bus.
     */
    fun parseTaskQueue(data: String): TaskQueueStore.Snapshot? =
        runCatching { json.decodeFromString<TaskQueuePayload>(data) }.getOrNull()?.let { payload ->
            TaskQueueStore.Snapshot(
                count = payload.count.coerceAtLeast(0),
                countByType = payload.countByType.filterValues { it > 0 },
            )
        }

    /** Decode [data], or fall back to "reload everything" when the payload is not what we expect. */
    private inline fun <reified T> decodable(data: String, consume: (T) -> ParsedSseChange?): ParsedSseChange =
        runCatching { json.decodeFromString<T>(data) }.getOrNull()?.let(consume)
            ?: ParsedSseChange(ContentChange.Unknown)

    private companion object {
        /** Event names whose payload this class understands; anything else is a keep-alive or a category we skip. */
        val CONTENT_EVENT_PREFIXES = setOf(
            "Library", "Book", "Series", "ReadProgress", "Collection", "ReadList", "SmartList", "Thumbnail",
        )

        val PROGRESS_EVENTS = setOf(
            "ReadProgressChanged", "ReadProgressDeleted",
            "ReadProgressSeriesChanged", "ReadProgressSeriesDeleted",
        )
    }
}

@Serializable
private data class LibraryPayload(
    val libraryId: String? = null,
)

@Serializable
private data class BookPayload(
    val bookId: String? = null,
    val seriesId: String? = null,
    val libraryId: String? = null,
)

@Serializable
private data class SeriesPayload(
    val seriesId: String? = null,
    val libraryId: String? = null,
)

@Serializable
private data class CollectionPayload(
    val collectionId: String? = null,
    val seriesIds: List<String> = emptyList(),
)

@Serializable
private data class ReadListPayload(
    val readListId: String? = null,
    val bookIds: List<String> = emptyList(),
)

@Serializable
private data class SmartListPayload(
    val smartListId: String? = null,
)

/**
 * `TaskQueueStatus` payload (Komga `TaskQueueStatus`): the queued total and its split by task class. Both fields
 * default so a future server that adds keys keeps working; unknown keys are ignored by the parser's `Json`.
 */
@Serializable
private data class TaskQueuePayload(
    val count: Int = 0,
    val countByType: Map<String, Int> = emptyMap(),
)
