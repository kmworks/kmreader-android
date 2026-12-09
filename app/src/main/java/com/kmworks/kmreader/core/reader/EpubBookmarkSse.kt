package com.kmworks.kmreader.core.reader

import com.kmworks.kmreader.core.sse.SseEvent
import java.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What a bookmark event reports; the reader needs it only to recognise the echoes of its own writes. */
enum class EpubBookmarkEventKind { ADDED, CHANGED, DELETED }

/** One kmrs bookmark invalidation. The reader answers it with a full list fetch. */
data class EpubBookmarkSseEvent(
    val bookId: String,
    val bookmarkId: String,
    val modifiedAtMs: Long,
    val kind: EpubBookmarkEventKind,
)

/**
 * kmrs emits EpubBookmarkAdded/Changed/Deleted with only ids and a server timestamp. They are
 * invalidations, not patches: an out-of-order or replayed event can only cost an extra full fetch,
 * never produce a wrong local bookmark list.
 */
object EpubBookmarkSse {

    const val EVENT_PREFIX = "EpubBookmark"

    private val json = Json { ignoreUnknownKeys = true }

    fun parse(event: SseEvent): EpubBookmarkSseEvent? {
        if (!event.name.startsWith(EVENT_PREFIX)) return null
        val kind = when (event.name) {
            "EpubBookmarkAdded" -> EpubBookmarkEventKind.ADDED
            "EpubBookmarkChanged" -> EpubBookmarkEventKind.CHANGED
            "EpubBookmarkDeleted" -> EpubBookmarkEventKind.DELETED
            // An unknown bookmark subtype is not a shape this reader understands; leave it alone
            // rather than guessing that a fetch would help.
            else -> return null
        }
        val payload = runCatching {
            json.decodeFromString<EpubBookmarkSsePayload>(event.data)
        }.getOrNull() ?: return null
        val bookId = payload.bookId?.takeIf { it.isNotBlank() } ?: return null
        return EpubBookmarkSseEvent(
            bookId = bookId,
            bookmarkId = payload.bookmarkId.orEmpty(),
            modifiedAtMs = payload.modifiedAt
                ?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
                ?: event.atMillis,
            kind = kind,
        )
    }

    /**
     * True when the cache already reflects this event, so a list fetch could only confirm it.
     *
     * Every write of this device comes back through SSE; without this check each bookmark toggle
     * would cost a GET. A delete counts as applied once the row is gone, an add or change once the
     * cached row already carries a server time at least as new. Client/server clock skew can only
     * cost an extra fetch or defer to the next event — never produce a wrong list.
     */
    fun alreadyApplied(event: EpubBookmarkSseEvent, cached: List<EpubBookmark>): Boolean {
        val row = cached.firstOrNull { it.id == event.bookmarkId }
        return when (event.kind) {
            EpubBookmarkEventKind.DELETED -> row == null
            EpubBookmarkEventKind.ADDED, EpubBookmarkEventKind.CHANGED ->
                row != null && row.modifiedAtMs >= event.modifiedAtMs
        }
    }
}

@Serializable
private data class EpubBookmarkSsePayload(
    val bookId: String? = null,
    val bookmarkId: String? = null,
    val modifiedAt: String? = null,
)
