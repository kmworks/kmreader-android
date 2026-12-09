package com.kmworks.kmreader.core.reader

import com.kmworks.kmreader.core.sse.SseEvent
import java.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** One kmrs bookmark invalidation. The reader answers it with a full list fetch. */
data class EpubBookmarkSseEvent(
    val bookId: String,
    val bookmarkId: String,
    val modifiedAtMs: Long,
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
        )
    }
}

@Serializable
private data class EpubBookmarkSsePayload(
    val bookId: String? = null,
    val bookmarkId: String? = null,
    val modifiedAt: String? = null,
)
