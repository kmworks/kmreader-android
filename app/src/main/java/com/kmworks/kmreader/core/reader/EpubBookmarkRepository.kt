package com.kmworks.kmreader.core.reader

import com.kmworks.kmreader.core.epub.EpubBookmarkDto
import com.kmworks.kmreader.core.epub.EpubBookmarkLocationDto
import com.kmworks.kmreader.core.epub.EpubBookmarkRemoteResult
import com.kmworks.kmreader.core.epub.EpubChapter
import com.kmworks.kmreader.core.epub.EpubHref
import com.kmworks.kmreader.core.epub.EpubRepository
import com.kmworks.kmreader.core.logging.AppLog
import com.kmworks.kmreader.core.network.ServerReachability
import com.kmworks.kmreader.core.network.SessionManager
import com.kmworks.kmreader.core.server.ServerFeature
import com.kmworks.kmreader.core.server.ServerProfileStore
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Pure mapping/merge rules kept separate so the network-free cases stay unit-testable. */
internal object EpubBookmarkMapping {

    /** kmrs validates UTF-8 byte counts, not characters. */
    private const val MAX_HREF_BYTES = 8192
    private const val MAX_TITLE_BYTES = 4096

    fun fromDto(dto: EpubBookmarkDto, nowMs: Long = System.currentTimeMillis()): EpubBookmark {
        val createdAt = parseMillis(dto.createdAt, nowMs)
        return EpubBookmark(
            id = dto.id,
            chapterIndex = dto.chapterIndex,
            chapterFraction = dto.chapterFraction.toFloat().coerceIn(0f, 1f),
            totalProgression = dto.totalProgression.toFloat().coerceIn(0f, 1f),
            chapterTitle = dto.chapterTitle.orEmpty(),
            createdAtMs = createdAt,
            chapterHref = EpubHref.normalize(dto.chapterHref),
            modifiedAtMs = parseMillis(dto.modifiedAt, createdAt),
        )
    }

    /**
     * Null when the row cannot be uploaded: the server rejects a blank href and refuses one over
     * 8 KiB. Requesting it anyway would be a permanent rejection that drops the write.
     */
    fun toLocation(bookmark: EpubBookmark, nowMs: Long = System.currentTimeMillis()): EpubBookmarkLocationDto? {
        val href = EpubHref.normalize(bookmark.chapterHref)
        if (href.isEmpty() || href.utf8Size() > MAX_HREF_BYTES) return null
        return EpubBookmarkLocationDto(
            chapterIndex = bookmark.chapterIndex.coerceAtLeast(0),
            chapterHref = href,
            chapterFraction = bookmark.chapterFraction.toDouble().coerceIn(0.0, 1.0),
            totalProgression = bookmark.totalProgression.toDouble().coerceIn(0.0, 1.0),
            chapterTitle = bookmark.chapterTitle
                .takeIf { it.isNotBlank() }
                ?.truncateUtf8(MAX_TITLE_BYTES),
            createdAt = Instant.ofEpochMilli(
                bookmark.createdAtMs.takeIf { it > 0 } ?: nowMs,
            ).toString(),
        )
    }

    /**
     * The first merge uploads the rows the server does not have yet, backfilling the hrefs that
     * legacy local rows never stored.
     *
     * Matching is by id only. A position match within 1% of a chapter would also skip a bookmark a
     * user deliberately placed beside a synced one, and a duplicate is easy to delete; a silently
     * dropped bookmark is not. The row is offered again only once, because seeding is one-shot.
     */
    fun localMissingFromRemote(
        local: List<EpubBookmark>,
        remote: List<EpubBookmark>,
        chapters: List<EpubChapter>,
    ): List<EpubBookmark> {
        val remoteIds = remote.mapTo(mutableSetOf()) { it.id }
        return local.mapNotNull { bookmark ->
            if (bookmark.id in remoteIds) return@mapNotNull null
            val href = EpubHref.normalize(
                bookmark.chapterHref.ifBlank { chapters.getOrNull(bookmark.chapterIndex)?.href.orEmpty() },
            )
            if (href.isEmpty()) return@mapNotNull null
            bookmark.copy(chapterHref = href)
        }
    }

    fun parseMillis(value: String, fallback: Long): Long =
        value.takeIf { it.isNotBlank() }
            ?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
            ?: fallback

    private fun String.utf8Size(): Int = toByteArray(Charsets.UTF_8).size

    /** Truncates on a code-point boundary so a surrogate pair is never split into invalid UTF-8. */
    private fun String.truncateUtf8(maxBytes: Int): String {
        if (utf8Size() <= maxBytes) return this
        var end = 0
        var bytes = 0
        while (end < length) {
            val codePoint = codePointAt(end)
            val size = codePoint.utf8Size()
            if (bytes + size > maxBytes) break
            bytes += size
            end += Character.charCount(codePoint)
        }
        return substring(0, end)
    }

    private fun Int.utf8Size(): Int = when {
        this < 0x80 -> 1
        this < 0x800 -> 2
        this < 0x10000 -> 3
        else -> 4
    }
}

/**
 * EPUB bookmark synchronization policy.
 *
 * The kmrs bookmark API returns one full list per book, so the server is authoritative: a successful
 * fetch replaces a namespace's cache once every local write has been replayed. While offline the
 * cache remains readable and every mutation is queued durably, so an action never has to fail just
 * because the network does. Stock Komga and kmrs before v0.27.6 never enter this path.
 */
@Singleton
class EpubBookmarkRepository @Inject constructor(
    private val sessionManager: SessionManager,
    private val reachability: ServerReachability,
    private val serverProfileStore: ServerProfileStore,
    private val epubRepository: EpubRepository,
    private val store: EpubBookmarkStore,
) {

    /**
     * One lock per book so a sync for one book never blocks a write or sync in another. Without it,
     * replaying a long queue for one book would hold up the reader of a different book.
     */
    private val bookMutexes = ConcurrentHashMap<String, Mutex>()

    fun currentCacheNamespace(): String? = sessionManager.clients.value?.cacheNamespace

    fun supportsRemote(cacheNamespace: String): Boolean =
        cacheNamespace.isNotBlank() &&
            sessionManager.clients.value?.cacheNamespace == cacheNamespace &&
            serverProfileStore.hasFeature(ServerFeature.EpubBookmarks)

    fun bookmarks(cacheNamespace: String, bookDtoId: String): Flow<List<EpubBookmark>> =
        store.bookmarks(cacheNamespace, bookDtoId)

    /** Optimistic local save; a supported server gets a durable pending upsert and an immediate push. */
    suspend fun save(cacheNamespace: String, bookDtoId: String, bookmark: EpubBookmark) {
        val remote = supportsRemote(cacheNamespace)
        store.save(cacheNamespace, bookDtoId, bookmark, queueRemote = remote)
        if (!remote) return
        bookMutex(cacheNamespace, bookDtoId).withLock {
            pushUpsert(cacheNamespace, bookDtoId, bookmark.id)
        }
    }

    /** Optimistic local delete with the same remote/pending semantics as [save]. */
    suspend fun delete(cacheNamespace: String, bookDtoId: String, bookmarkId: String) {
        val remote = supportsRemote(cacheNamespace)
        store.delete(cacheNamespace, bookDtoId, bookmarkId, queueRemote = remote)
        if (!remote) return
        bookMutex(cacheNamespace, bookDtoId).withLock {
            pushDelete(cacheNamespace, bookDtoId, bookmarkId)
        }
    }

    /**
     * Full reconciliation for one book:
     * 1. first time only, upload local rows absent from the server (backfilling legacy hrefs);
     * 2. replay the durable queue;
     * 3. fetch again and replace the cache only when the queue drained completely.
     *
     * A failed or rejected replay skips the replacement: the server state does not include our
     * write yet, so replacing would quietly delete the bookmark the user just made.
     */
    suspend fun sync(
        cacheNamespace: String,
        bookDtoId: String,
        chapters: List<EpubChapter>,
    ): Boolean {
        if (reachability.offline.value || !supportsRemote(cacheNamespace)) return false
        return bookMutex(cacheNamespace, bookDtoId).withLock {
            var snapshot = store.snapshot(cacheNamespace, bookDtoId)
            if (!snapshot.migrated) {
                val remote = fetchRemote(bookDtoId) ?: return@withLock false
                store.enqueueUpserts(
                    cacheNamespace,
                    bookDtoId,
                    EpubBookmarkMapping.localMissingFromRemote(
                        snapshot.bookmarks,
                        remote,
                        chapters,
                    ),
                )
                snapshot = store.snapshot(cacheNamespace, bookDtoId)
            }

            if (!flushPending(cacheNamespace, bookDtoId, snapshot.pending)) {
                return@withLock false
            }
            snapshot = store.snapshot(cacheNamespace, bookDtoId)
            if (snapshot.pending.isNotEmpty()) return@withLock false

            val remote = fetchRemote(bookDtoId) ?: return@withLock false
            store.replaceFromRemote(cacheNamespace, bookDtoId, remote)
        }
    }

    /**
     * Drains every queued write for the account, for books that will not be opened soon.
     *
     * Opening a book and its SSE events only cover the book on screen, so a bookmark saved offline
     * outlives the reader session that made it. Startup, sign-in and returning to the foreground
     * replay the rest; an empty queue costs one DataStore read and no request.
     */
    suspend fun replayAllPending(cacheNamespace: String): Int {
        if (reachability.offline.value || !supportsRemote(cacheNamespace)) return 0
        val bookIds = store.pendingSyncBookIds(cacheNamespace)
        if (bookIds.isEmpty()) return 0
        AppLog.i(TAG, "replaying queued bookmarks for ${bookIds.size} book(s)")
        bookIds.forEach { bookId ->
            // Only seeded books are listed, so the merge input the reader normally supplies is unused.
            sync(cacheNamespace, bookId, emptyList())
        }
        return bookIds.size
    }

    private suspend fun fetchRemote(bookDtoId: String): List<EpubBookmark>? =
        when (val result = epubRepository.bookmarks(bookDtoId)) {
            is EpubBookmarkRemoteResult.Success ->
                result.value.map { EpubBookmarkMapping.fromDto(it) }
            EpubBookmarkRemoteResult.Rejected -> {
                AppLog.w(TAG, "bookmark list rejected for book $bookDtoId")
                null
            }
            EpubBookmarkRemoteResult.Failure -> null
        }

    /**
     * Replays the queue in id order. A transient failure keeps every remaining row for next time;
     * a permanent rejection drops just that intent but still suppresses the replacement, because
     * the local row it described never reached the server.
     */
    private suspend fun flushPending(
        cacheNamespace: String,
        bookDtoId: String,
        pending: Map<String, EpubBookmarkPending>,
    ): Boolean {
        var allAccepted = true
        for (bookmarkId in pending.keys.sorted()) {
            val sent = pending.getValue(bookmarkId)
            val current = store.snapshot(cacheNamespace, bookDtoId).pending[bookmarkId] ?: continue
            // A newer intent owns this id now; it is replayed by the next pass.
            if (current != sent) continue

            val bookmark = sent.bookmark
            if (bookmark != null) {
                val location = EpubBookmarkMapping.toLocation(bookmark)
                if (location == null) {
                    // Old local row whose chapter could not be resolved: keep it local rather than
                    // retrying a request the server is guaranteed to reject.
                    store.acknowledge(cacheNamespace, bookDtoId, bookmarkId, sent)
                    allAccepted = false
                    continue
                }
                when (epubRepository.saveBookmark(bookDtoId, bookmarkId, location)) {
                    is EpubBookmarkRemoteResult.Success ->
                        store.acknowledge(cacheNamespace, bookDtoId, bookmarkId, sent)
                    EpubBookmarkRemoteResult.Rejected -> {
                        AppLog.w(TAG, "bookmark $bookmarkId rejected; dropping queued upsert")
                        store.acknowledge(cacheNamespace, bookDtoId, bookmarkId, sent)
                        allAccepted = false
                    }
                    EpubBookmarkRemoteResult.Failure -> return false
                }
            } else {
                when (epubRepository.deleteBookmark(bookDtoId, bookmarkId)) {
                    is EpubBookmarkRemoteResult.Success ->
                        store.acknowledge(cacheNamespace, bookDtoId, bookmarkId, sent)
                    EpubBookmarkRemoteResult.Rejected -> {
                        AppLog.w(TAG, "bookmark $bookmarkId delete rejected; dropping queued delete")
                        store.acknowledge(cacheNamespace, bookDtoId, bookmarkId, sent)
                        allAccepted = false
                    }
                    EpubBookmarkRemoteResult.Failure -> return false
                }
            }
        }
        return allAccepted
    }

    private suspend fun pushUpsert(
        cacheNamespace: String,
        bookDtoId: String,
        bookmarkId: String,
    ) {
        val sent = store.snapshot(cacheNamespace, bookDtoId).pending[bookmarkId] ?: return
        val bookmark = sent.bookmark ?: return
        val location = EpubBookmarkMapping.toLocation(bookmark) ?: return
        when (epubRepository.saveBookmark(bookDtoId, bookmarkId, location)) {
            is EpubBookmarkRemoteResult.Success ->
                store.acknowledge(cacheNamespace, bookDtoId, bookmarkId, sent)
            EpubBookmarkRemoteResult.Rejected -> {
                AppLog.w(TAG, "bookmark $bookmarkId rejected; dropping queued upsert")
                store.acknowledge(cacheNamespace, bookDtoId, bookmarkId, sent)
            }
            EpubBookmarkRemoteResult.Failure -> Unit
        }
    }

    private suspend fun pushDelete(
        cacheNamespace: String,
        bookDtoId: String,
        bookmarkId: String,
    ) {
        val sent = store.snapshot(cacheNamespace, bookDtoId).pending[bookmarkId] ?: return
        if (sent.bookmark != null) return
        when (epubRepository.deleteBookmark(bookDtoId, bookmarkId)) {
            is EpubBookmarkRemoteResult.Success ->
                store.acknowledge(cacheNamespace, bookDtoId, bookmarkId, sent)
            EpubBookmarkRemoteResult.Rejected -> {
                AppLog.w(TAG, "bookmark $bookmarkId delete rejected; dropping queued delete")
                store.acknowledge(cacheNamespace, bookDtoId, bookmarkId, sent)
            }
            EpubBookmarkRemoteResult.Failure -> Unit
        }
    }

    private fun bookMutex(cacheNamespace: String, bookDtoId: String): Mutex =
        bookMutexes.computeIfAbsent("$cacheNamespace|$bookDtoId") { Mutex() }

    private companion object {
        const val TAG = "EpubBookmarkSync"
    }
}
