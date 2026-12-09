package com.kmworks.kmreader.core.reader

import com.kmworks.kmreader.core.epub.EpubBookmarkDto
import com.kmworks.kmreader.core.epub.EpubBookmarkLocationDto
import com.kmworks.kmreader.core.epub.EpubBookmarkRemoteResult
import com.kmworks.kmreader.core.epub.EpubChapter
import com.kmworks.kmreader.core.epub.EpubHref
import com.kmworks.kmreader.core.epub.EpubRepository
import com.kmworks.kmreader.core.logging.AppLog
import com.kmworks.kmreader.core.network.SessionManager
import com.kmworks.kmreader.core.server.ServerFeature
import com.kmworks.kmreader.core.server.ServerProfileStore
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Pure mapping/merge rules kept separate so the network-free cases stay unit-testable. */
internal object EpubBookmarkMapping {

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

    /** Null means the row cannot be uploaded yet: the server rejects a blank href. */
    fun toLocation(bookmark: EpubBookmark, nowMs: Long = System.currentTimeMillis()): EpubBookmarkLocationDto? {
        val href = EpubHref.normalize(bookmark.chapterHref)
        if (href.isEmpty()) return null
        return EpubBookmarkLocationDto(
            chapterIndex = bookmark.chapterIndex.coerceAtLeast(0),
            chapterHref = href,
            chapterFraction = bookmark.chapterFraction.toDouble().coerceIn(0.0, 1.0),
            totalProgression = bookmark.totalProgression.toDouble().coerceIn(0.0, 1.0),
            chapterTitle = bookmark.chapterTitle.takeIf { it.isNotBlank() },
            createdAt = Instant.ofEpochMilli(
                bookmark.createdAtMs.takeIf { it > 0 } ?: nowMs,
            ).toString(),
        )
    }

    /**
     * Backfills the href old local rows never stored, then returns only rows the server does not
     * already have. Matching uses the same id first and a 1%-of-chapter position otherwise, which
     * is the tolerance the reader already uses to recognise "the bookmark on this page".
     */
    fun localMissingFromRemote(
        local: List<EpubBookmark>,
        remote: List<EpubBookmark>,
        chapters: List<EpubChapter>,
    ): List<EpubBookmark> = local.mapNotNull { bookmark ->
        val href = EpubHref.normalize(
            bookmark.chapterHref.ifBlank { chapters.getOrNull(bookmark.chapterIndex)?.href.orEmpty() },
        )
        if (href.isEmpty()) return@mapNotNull null
        val backfilled = bookmark.copy(chapterHref = href)
        backfilled.takeUnless { candidate ->
            remote.any { existing -> sameLocation(candidate, existing) }
        }
    }

    fun sameLocation(first: EpubBookmark, second: EpubBookmark): Boolean {
        if (first.id == second.id) return true
        if (!EpubHref.matches(first.chapterHref, second.chapterHref)) return false
        return abs(first.chapterFraction - second.chapterFraction) <= POSITION_TOLERANCE
    }

    fun parseMillis(value: String, fallback: Long): Long =
        value.takeIf { it.isNotBlank() }
            ?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
            ?: fallback

    private const val POSITION_TOLERANCE = 0.01f
}

/**
 * EPUB bookmark synchronization policy.
 *
 * The kmrs bookmark API returns one full list per book, so the server is authoritative: a successful
 * fetch replaces a namespace's cache once every local write has been replayed. While offline the
 * cache remains readable and every mutation is queued durably, so an action never has to fail just
 * because the network did. Stock Komga and kmrs before v0.27.6 never enter this path.
 */
@Singleton
class EpubBookmarkRepository @Inject constructor(
    private val sessionManager: SessionManager,
    private val serverProfileStore: ServerProfileStore,
    private val epubRepository: EpubRepository,
    private val store: EpubBookmarkStore,
) {

    /** Serializes remote mutations/syncs; local DataStore writes stay responsive outside it. */
    private val remoteMutex = Mutex()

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
        remoteMutex.withLock {
            pushUpsert(cacheNamespace, bookDtoId, bookmark.id)
        }
    }

    /** Optimistic local delete with the same remote/pending semantics as [save]. */
    suspend fun delete(cacheNamespace: String, bookDtoId: String, bookmarkId: String) {
        val remote = supportsRemote(cacheNamespace)
        store.delete(cacheNamespace, bookDtoId, bookmarkId, queueRemote = remote)
        if (!remote) return
        remoteMutex.withLock {
            pushDelete(cacheNamespace, bookDtoId, bookmarkId)
        }
    }

    /**
     * Full reconciliation for one book:
     * 1. first time only, upload local rows absent from the server (backfilling legacy hrefs);
     * 2. replay the durable queue;
     * 3. fetch again and replace the cache only when no local write raced the request.
     */
    suspend fun sync(
        cacheNamespace: String,
        bookDtoId: String,
        chapters: List<EpubChapter>,
    ): Boolean {
        if (!supportsRemote(cacheNamespace)) return false
        return remoteMutex.withLock {
            var snapshot = store.snapshot(cacheNamespace, bookDtoId)
            if (!snapshot.migrated) {
                val remote = fetchRemote(bookDtoId) ?: return@withLock false
                val uploads = EpubBookmarkMapping.localMissingFromRemote(
                    snapshot.bookmarks,
                    remote,
                    chapters,
                )
                store.enqueueUpserts(cacheNamespace, bookDtoId, uploads)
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

    /** Replays the queue in id order; a transient failure keeps the remaining rows for next time. */
    private suspend fun flushPending(
        cacheNamespace: String,
        bookDtoId: String,
        pending: Map<String, EpubBookmarkPending>,
    ): Boolean {
        for (bookmarkId in pending.keys.sorted()) {
            val current = store.snapshot(cacheNamespace, bookDtoId).pending[bookmarkId] ?: continue
            val bookmark = current.bookmark
            if (bookmark != null) {
                val location = EpubBookmarkMapping.toLocation(bookmark)
                if (location == null) {
                    // Old local row whose chapter could not be resolved: keep it local rather than
                    // retrying a request the server is guaranteed to reject.
                    store.clearPendingUpsert(cacheNamespace, bookDtoId, bookmarkId)
                    continue
                }
                when (epubRepository.saveBookmark(bookDtoId, bookmarkId, location)) {
                    is EpubBookmarkRemoteResult.Success -> {
                        store.clearPendingUpsert(cacheNamespace, bookDtoId, bookmarkId)
                    }
                    EpubBookmarkRemoteResult.Rejected -> {
                        AppLog.w(TAG, "bookmark $bookmarkId rejected; dropping queued upsert")
                        store.clearPendingUpsert(cacheNamespace, bookDtoId, bookmarkId)
                    }
                    EpubBookmarkRemoteResult.Failure -> return false
                }
            } else {
                when (epubRepository.deleteBookmark(bookDtoId, bookmarkId)) {
                    is EpubBookmarkRemoteResult.Success -> {
                        store.clearPendingDelete(cacheNamespace, bookDtoId, bookmarkId)
                    }
                    EpubBookmarkRemoteResult.Rejected -> {
                        AppLog.w(TAG, "bookmark $bookmarkId delete rejected; dropping queued delete")
                        store.clearPendingDelete(cacheNamespace, bookDtoId, bookmarkId)
                    }
                    EpubBookmarkRemoteResult.Failure -> return false
                }
            }
        }
        return true
    }

    private suspend fun pushUpsert(
        cacheNamespace: String,
        bookDtoId: String,
        bookmarkId: String,
    ) {
        val current = store.snapshot(cacheNamespace, bookDtoId).pending[bookmarkId]?.bookmark
            ?: return
        val location = EpubBookmarkMapping.toLocation(current) ?: return
        when (epubRepository.saveBookmark(bookDtoId, bookmarkId, location)) {
            is EpubBookmarkRemoteResult.Success ->
                store.clearPendingUpsert(cacheNamespace, bookDtoId, bookmarkId)
            EpubBookmarkRemoteResult.Rejected -> {
                AppLog.w(TAG, "bookmark $bookmarkId rejected; dropping queued upsert")
                store.clearPendingUpsert(cacheNamespace, bookDtoId, bookmarkId)
            }
            EpubBookmarkRemoteResult.Failure -> Unit
        }
    }

    private suspend fun pushDelete(
        cacheNamespace: String,
        bookDtoId: String,
        bookmarkId: String,
    ) {
        val pending = store.snapshot(cacheNamespace, bookDtoId).pending[bookmarkId] ?: return
        if (pending.bookmark != null) return
        when (epubRepository.deleteBookmark(bookDtoId, bookmarkId)) {
            is EpubBookmarkRemoteResult.Success ->
                store.clearPendingDelete(cacheNamespace, bookDtoId, bookmarkId)
            EpubBookmarkRemoteResult.Rejected -> {
                AppLog.w(TAG, "bookmark $bookmarkId delete rejected; dropping queued delete")
                store.clearPendingDelete(cacheNamespace, bookDtoId, bookmarkId)
            }
            EpubBookmarkRemoteResult.Failure -> Unit
        }
    }

    private companion object {
        const val TAG = "EpubBookmarkSync"
    }
}
