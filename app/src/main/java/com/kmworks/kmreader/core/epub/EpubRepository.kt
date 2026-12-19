package com.kmworks.kmreader.core.epub

import com.kmworks.kmreader.core.data.LocalApiFactory
import com.kmworks.kmreader.core.data.RemoteWriteResult
import com.kmworks.kmreader.core.data.awaitRemoteWrite
import com.kmworks.kmreader.core.local.LocalIds
import com.kmworks.kmreader.core.network.ApiClients
import com.kmworks.kmreader.core.network.ServerReachability
import com.kmworks.kmreader.core.network.SessionManager
import com.kmworks.kmreader.core.reading.OfflineProgressStore
import com.kmworks.kmreader.core.reading.PendingProgress
import com.kmworks.kmreader.core.reading.ProgressDeliveryLocks
import com.kmworks.kmreader.core.reading.ProgressIntent
import com.kmworks.kmreader.core.reading.ProgressMirror
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.ResponseBody
import retrofit2.Call
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Headers
import retrofit2.http.PUT
import retrofit2.http.Path

/** WebPub manifest link (Komga TOC container entries may omit href, hence nullable). */
@Serializable
data class EpubLinkDto(
    val href: String? = null,
    val title: String? = null,
    val type: String? = null,
    val children: List<EpubLinkDto>? = null,
)

/**
 * Readium WebPub manifest metadata (only the fields the reader consumes).
 *
 * [readingProgression] is the story's own reading direction (ltr / rtl / ttb / btt / auto). Komga
 * derives it from the series reading direction (WebPubGenerator.withSeriesMetadata), so the value
 * arrives with the manifest and needs no second request.
 */
@Serializable
data class EpubManifestMetadataDto(
    val readingProgression: String? = null,
)

/** WebPub manifest（Accept: application/webpub+json）。 */
@Serializable
data class EpubManifestDto(
    val readingOrder: List<EpubLinkDto> = emptyList(),
    val resources: List<EpubLinkDto> = emptyList(),
    val toc: List<EpubLinkDto> = emptyList(),
    val metadata: EpubManifestMetadataDto? = null,
)

/** Readium locator locations (progression = ratio within the chapter, totalProgression = ratio of the whole book). */
@Serializable
data class EpubLocatorLocationsDto(
    val progression: Float? = null,
    val position: Int? = null,
    val totalProgression: Float? = null,
)

/** Readium locator。 */
@Serializable
data class EpubLocatorDto(
    val href: String = "",
    // Default "" (not "text/html"): kotlinx.serialization omits values equal to their default, which
    // silently dropped `type` from PUT bodies ("text/html" == default) and the server rejected them 422.
    // With "" the explicit "text/html" always serializes; decoding still tolerates a missing field.
    val type: String = "",
    val title: String? = null,
    val locations: EpubLocatorLocationsDto? = null,
)

/** GET positions response. */
@Serializable
data class EpubPositionsDto(
    val positions: List<EpubLocatorDto> = emptyList(),
    val total: Int = 0,
)

/** Device section of the progression request body. */
@Serializable
data class EpubDeviceDto(
    val id: String = "",
    val name: String = "",
)

/** Readium progression (PUT progression request body / GET response). */
@Serializable
data class EpubProgressionDto(
    val modified: String = "",
    val device: EpubDeviceDto = EpubDeviceDto(),
    val locator: EpubLocatorDto = EpubLocatorDto(),
)

/**
 * kmrs EPUB bookmark (API v1, capability `epubBookmarks`). The location fields are flattened
 * on the wire; `modifiedAt` is server-owned and never sent in a PUT body.
 */
@Serializable
data class EpubBookmarkDto(
    val id: String,
    val bookId: String = "",
    val chapterIndex: Int = 0,
    val chapterHref: String = "",
    val chapterFraction: Double = 0.0,
    val totalProgression: Double = 0.0,
    val chapterTitle: String? = null,
    val createdAt: String = "",
    val modifiedAt: String = "",
)

/** PUT body for a bookmark: the server assigns `modifiedAt` from its own clock. */
@Serializable
data class EpubBookmarkLocationDto(
    val chapterIndex: Int,
    val chapterHref: String,
    val chapterFraction: Double,
    val totalProgression: Double,
    val chapterTitle: String?,
    val createdAt: String,
)

/**
 * Low-level REST outcome. `Failure` is transient (network, auth, 5xx, throttling) and keeps a
 * pending local operation; `Rejected` is a permanent 4xx and the queue drops that operation so
 * it cannot retry forever.
 */
sealed interface EpubBookmarkRemoteResult<out T> {
    data class Success<T>(val value: T) : EpubBookmarkRemoteResult<T>
    data object Failure : EpubBookmarkRemoteResult<Nothing>
    data object Rejected : EpubBookmarkRemoteResult<Nothing>
}

/** Resource stream result (mime from the server Content-Type, encoding only for text types). */
class EpubResource(
    val data: ByteArray,
    val mimeType: String,
    val encoding: String?,
)

/** WebPub manifest / positions / progression endpoints (mirrors the original BookService). */
interface EpubApi {

    @Headers("Accept: application/webpub+json")
    @GET("api/v1/books/{bookId}/manifest")
    fun manifest(@Path("bookId") bookId: String): Call<EpubManifestDto>

    @Headers("Accept: application/vnd.readium.progression+json")
    @GET("api/v1/books/{bookId}/progression")
    fun progression(@Path("bookId") bookId: String): Call<ResponseBody>

    @GET("api/v1/books/{bookId}/positions")
    fun positions(@Path("bookId") bookId: String): Call<EpubPositionsDto>

    // The original updateWebPubProgression uses PUT (not POST), body=R2Progression
    @Headers("Accept: application/vnd.readium.progression+json")
    @PUT("api/v1/books/{bookId}/progression")
    fun updateProgression(
        @Path("bookId") bookId: String,
        @Body progression: EpubProgressionDto,
    ): Call<ResponseBody>

    @GET("api/v1/books/{bookId}/bookmarks")
    fun bookmarks(@Path("bookId") bookId: String): Call<List<EpubBookmarkDto>>

    @PUT("api/v1/books/{bookId}/bookmarks/{bookmarkId}")
    fun saveBookmark(
        @Path("bookId") bookId: String,
        @Path("bookmarkId") bookmarkId: String,
        @Body location: EpubBookmarkLocationDto,
    ): Call<EpubBookmarkDto>

    @DELETE("api/v1/books/{bookId}/bookmarks/{bookmarkId}")
    fun deleteBookmark(
        @Path("bookId") bookId: String,
        @Path("bookmarkId") bookmarkId: String,
    ): Call<ResponseBody>
}

/**
 * Komga requires a progression's modified value to be strictly newer than the stored one. The
 * device clock can repeat within its precision (or move backwards), so monotonicity cannot be
 * delegated to Instant.now(). A millisecond step also survives servers that persist millisecond
 * timestamps rather than the full Instant precision.
 */
internal class EpubModifiedClock(private val now: () -> Instant = Instant::now) {
    private var previous: Instant? = null

    @Synchronized
    fun next(): String {
        val current = now()
        val next = previous?.let { last ->
            if (current.isAfter(last)) current else last.plusMillis(1)
        } ?: current
        previous = next
        return next.toString()
    }
}

/**
 * EPUB WebPub data channel (mirrors BookService WebPub endpoints + EpubResourceSchemeHandler resource streams).
 * Resource URL template: {baseUrl}/api/v1/books/{bookId}/resource?{href} (href joined verbatim; Komga parses the whole string).
 */
@Singleton
class EpubRepository @Inject constructor(
    private val sessionManager: SessionManager,
    private val reachability: ServerReachability,
    private val localContent: LocalEpubContent,
    private val progressStore: OfflineProgressStore,
    private val deliveryLocks: ProgressDeliveryLocks,
) {

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        isLenient = true
    }

    private val api: EpubApi?
        get() = sessionManager.clients.value
            ?.let { LocalApiFactory.create(it, EpubApi::class.java) }

    private val modifiedClock = EpubModifiedClock()
    private val uploadMutex = Mutex()

    val baseUrl: String?
        get() = sessionManager.clients.value?.baseUrl

    /** WebPub manifest; null without a session or on failure. A local book rebuilds it from its file. */
    suspend fun manifest(bookDtoId: String): EpubManifestDto? =
        if (LocalIds.isBook(bookDtoId)) localContent.manifest(bookDtoId) else fetchOrNull { api?.manifest(bookDtoId) }

    /** Positions array (chapter weights / seek mapping); null on failure or for a local book. */
    suspend fun positions(bookDtoId: String): EpubPositionsDto? =
        if (LocalIds.isBook(bookDtoId)) localContent.positions(bookDtoId) else fetchOrNull { api?.positions(bookDtoId) }

    /**
     * WebPub progression for resume. A pending write always wins immediately: waiting for the server
     * before reading it made the local queue pointless during an outage. [preferLocal] is set by the
     * reader when a downloaded manifest already proved the book is on disk; its acknowledged mirror
     * then also answers without a network round trip. Otherwise the order is pending > server > mirror.
     */
    suspend fun savedProgression(
        bookDtoId: String,
        preferLocal: Boolean = false,
        cacheNamespace: String? = null,
    ): EpubProgressionDto? = withContext(Dispatchers.IO) {
        if (LocalIds.isBook(bookDtoId)) return@withContext localContent.savedProgression(bookDtoId)
        val namespace = cacheNamespace ?: sessionManager.clients.value?.cacheNamespace
        val local = namespace?.let { progressStore.state(it, bookDtoId) }
        val pending = local?.pending?.progressionJson?.let { raw ->
            runCatching { json.decodeFromString<EpubProgressionDto>(raw) }.getOrNull()
        }
        if (pending != null) return@withContext pending
        if (preferLocal) {
            // Null is a valid local answer too: a downloaded book with no saved position starts at
            // its beginning. Falling through to the server in that case reintroduced the very
            // offline loading stall this flag is meant to avoid.
            return@withContext local?.mirror?.progressionJson?.let { raw ->
                runCatching { json.decodeFromString<EpubProgressionDto>(raw) }.getOrNull()
            }
        }
        val remote = if (reachability.offline.value || sessionManager.clients.value?.cacheNamespace != namespace) {
            // An owned download opened under another instance is local-only: its id is not a valid
            // lookup key on this server, even when both instances happen to contain that id.
            null
        } else {
            runCatching {
                val response = api?.progression(bookDtoId)?.execute() ?: return@runCatching null
                if (!response.isSuccessful) return@runCatching null
                val body = response.body()?.string().orEmpty()
                if (body.isBlank()) return@runCatching null
                val progression = json.decodeFromString<EpubProgressionDto>(body)
                progression.takeIf {
                    it.locator.href.isNotBlank() || it.locator.locations != null
                }
            }.getOrNull()
        }

        val remoteJson = remote?.let { json.encodeToString(it) }
        if (namespace != null && remoteJson != null && local?.pending?.progressionJson == null) {
            progressStore.updateMirror(
                namespace,
                bookDtoId,
                ProgressMirror(
                    page = local?.mirror?.page ?: 0,
                    completed = local?.mirror?.completed ?: false,
                    progressionJson = remoteJson,
                    lastModifiedIso = remote.modified,
                ),
            )
        }
        val chosen = local?.pending?.progressionJson
            ?: remoteJson
            ?: local?.mirror?.progressionJson
            ?: return@withContext null
        runCatching { json.decodeFromString<EpubProgressionDto>(chosen) }.getOrNull()
    }

    /** Throttled read-progress reporting (PUT progression, body mirrors the original R2Progression). */
    suspend fun reportProgression(
        bookDtoId: String,
        href: String,
        chapterFraction: Float,
        totalProgression: Float,
        deviceId: String,
        deviceName: String,
        completed: Boolean = false,
        positionIndex: EpubPositionIndex? = null,
        cacheNamespace: String? = null,
    ): Boolean {
        val progression = EpubProgressionDto(
            // Stamped inside the serialized intent write below, so the modification order matches
            // the durable queue order even when two reports race on different dispatchers.
            modified = "",
            device = EpubDeviceDto(id = deviceId, name = deviceName),
            locator = EpubLocatorDto(
                href = href,
                type = "text/html",
                locations = EpubLocatorLocationsDto(
                    progression = chapterFraction.coerceIn(0f, 1f),
                    totalProgression = if (completed) 1f else totalProgression.coerceIn(0f, 1f),
                ),
            ),
        )
        val submission = submitProgression(
            bookDtoId = bookDtoId,
            progression = progression,
            completed = completed,
            positionIndex = positionIndex,
            stampModified = true,
            cacheNamespace = cacheNamespace,
        )
        if (submission.result is RemoteWriteResult.Accepted) {
            // Accepted but superseded (the acknowledgement did not match our pending intent) no
            // longer owns the queue, so its stale locator must not trigger a flush announcement.
            return submission.acknowledged
        }
        // Offline (or retryable) writes are queued before the request. Telling the reader "failed"
        // for those would suppress its session gate and its final progress announcement, even
        // though the position is safely on disk and will be replayed. A report superseded by a
        // newer local position no longer owns the queue, so it must not announce its stale values.
        val namespace = submission.namespace ?: return false
        val pending = submission.pending ?: return false
        return progressStore.state(namespace, bookDtoId).pending == pending
    }

    /**
     * Optimistic progression write: the reader's locator is durable before the request, including
     * its completed flag. Only the outgoing copy is snapped; local resume keeps what was displayed.
     */
    suspend fun reportProgressionResult(
        bookDtoId: String,
        progression: EpubProgressionDto,
        completed: Boolean = false,
        positionIndex: EpubPositionIndex? = null,
    ): RemoteWriteResult =
        submitProgression(bookDtoId, progression, completed, positionIndex).result

    private data class ProgressionSubmission(
        val result: RemoteWriteResult,
        val namespace: String? = null,
        val pending: PendingProgress? = null,
        /** True only when this submission owns the accepted position (or is the local write). */
        val acknowledged: Boolean = false,
    )

    private suspend fun submitProgression(
        bookDtoId: String,
        progression: EpubProgressionDto,
        completed: Boolean,
        positionIndex: EpubPositionIndex?,
        stampModified: Boolean = false,
        cacheNamespace: String? = null,
    ): ProgressionSubmission = withContext(Dispatchers.IO) {
        if (LocalIds.isBook(bookDtoId)) {
            val ok = localContent.saveProgression(
                bookId = bookDtoId,
                href = progression.locator.href,
                chapterFraction = progression.locator.locations?.progression ?: 0f,
                totalProgression = progression.locator.locations?.totalProgression ?: 0f,
                completed = completed ||
                    (progression.locator.locations?.totalProgression ?: 0f) >= 0.999f,
            )
            return@withContext ProgressionSubmission(
                result = if (ok) RemoteWriteResult.Accepted else RemoteWriteResult.Unavailable,
                acknowledged = ok,
            )
        }
        val namespace = cacheNamespace ?: sessionManager.clients.value?.cacheNamespace
            ?: return@withContext ProgressionSubmission(RemoteWriteResult.Unavailable)
        // Record the intent through the shared coordinator before waiting for the delivery lock:
        // it bumps the book's intent generation (invalidating a stale replay announcement) and
        // serializes the durable write with live page/read-state intents. The `modified` timestamp
        // is allocated under that same per-book serialization as well: allocating it before the
        // queue write let two concurrent reports (a periodic tick and the exit flush) enqueue in
        // the opposite order of their timestamps, so the newer locator carried the older
        // `modified` and the server rejected it as not strictly newer.
        var queued: Pair<PendingProgress, EpubProgressionDto>? = null
        deliveryLocks.recordIntent(
            cacheNamespace = namespace,
            bookDtoId = bookDtoId,
            enqueue = {
                val stamped = if (stampModified) {
                    progression.copy(modified = modifiedClock.next())
                } else {
                    progression
                }
                val pending = PendingProgress(
                    intent = ProgressIntent.EPUB,
                    completed = completed,
                    createdAtMs = System.currentTimeMillis(),
                    progressionJson = json.encodeToString(stamped),
                )
                progressStore.queue(namespace, bookDtoId, pending)
                queued = pending to stamped
            },
        )
        val (pending, stampedProgression) = queued
            ?: return@withContext ProgressionSubmission(RemoteWriteResult.Unavailable, namespace)
        // Share the delivery lock with queue replay: an older replay must not upload after this
        // newer report and regress the server progression. Recheck under the lock because a newer
        // local report may have replaced [pending] and the owning session may have changed while
        // this call waited; the upload itself must target the client of [namespace], never the
        // currently active server.
        deliveryLocks.forBook(namespace, bookDtoId).withLock {
            val unavailable = ProgressionSubmission(RemoteWriteResult.Unavailable, namespace, pending)
            if (progressStore.state(namespace, bookDtoId).pending != pending) {
                return@withLock unavailable
            }
            val clients = sessionManager.clients.value?.takeIf { it.cacheNamespace == namespace }
                ?: return@withLock unavailable
            // Queueing already happened above; a known outage must not turn every throttled report
            // into another timeout. Recovery replays this exact pending locator.
            if (reachability.offline.value) return@withLock unavailable
            val uploaded = uploadProgression(clients, bookDtoId, stampedProgression, positionIndex)
            val acknowledged = uploaded is RemoteWriteResult.Accepted &&
                progressStore.acknowledge(namespace, bookDtoId, pending)
            ProgressionSubmission(uploaded, namespace, pending, acknowledged)
        }
    }

    /**
     * The single server-write boundary for live reports and durable-queue replay. In particular,
     * replay must not call reportProgressionResult: replacing the queued value would prevent the
     * sync service's acknowledgement or rejection from matching the pending intent it drained.
     *
     * [clients] is the session that owns the pending intent, passed in by the caller so a server
     * switch while waiting for the delivery lock cannot redirect the upload (or its position
     * lookup) to another instance's book with the same DTO id.
     */
    internal suspend fun uploadProgression(
        clients: ApiClients,
        bookDtoId: String,
        progression: EpubProgressionDto,
        positionIndex: EpubPositionIndex? = null,
    ): RemoteWriteResult = withContext(Dispatchers.IO) {
        uploadMutex.withLock {
            val epubApi = LocalApiFactory.create(clients, EpubApi::class.java)
            // A reader normally supplies its compact index. A replay (or an early flush before the
            // reader's async load finishes) fetches it now instead of sending a known-risky raw
            // chapter fraction. Failure retains the clamped fallback, matching the iOS behavior.
            val index = positionIndex ?: progression.locator.locations?.progression?.let {
                fetchOrNull { epubApi.positions(bookDtoId) }?.let(::buildEpubPositionIndex)
            }
            val upload = snapEpubProgressionForUpload(progression, index)
            epubApi.updateProgression(bookDtoId, upload).awaitRemoteWrite()
        }
    }

    /** Full server bookmark list; any failure leaves the caller's local cache untouched. */
    suspend fun bookmarks(bookDtoId: String): EpubBookmarkRemoteResult<List<EpubBookmarkDto>> =
        withContext(Dispatchers.IO) {
            val call = api?.bookmarks(bookDtoId) ?: return@withContext EpubBookmarkRemoteResult.Failure
            val response = runCatching { call.execute() }.getOrNull()
                ?: return@withContext EpubBookmarkRemoteResult.Failure
            when {
                response.isSuccessful -> EpubBookmarkRemoteResult.Success(response.body().orEmpty())
                isPermanentRejection(response.code()) -> EpubBookmarkRemoteResult.Rejected
                else -> EpubBookmarkRemoteResult.Failure
            }
        }

    /** Upsert one bookmark; the response carries the server-owned modifiedAt. */
    suspend fun saveBookmark(
        bookDtoId: String,
        bookmarkId: String,
        location: EpubBookmarkLocationDto,
    ): EpubBookmarkRemoteResult<EpubBookmarkDto> = withContext(Dispatchers.IO) {
        val call = api?.saveBookmark(bookDtoId, bookmarkId, location)
            ?: return@withContext EpubBookmarkRemoteResult.Failure
        val response = runCatching { call.execute() }.getOrNull()
            ?: return@withContext EpubBookmarkRemoteResult.Failure
        when {
            response.isSuccessful -> response.body()
                ?.let { EpubBookmarkRemoteResult.Success(it) }
                ?: EpubBookmarkRemoteResult.Failure

            isPermanentRejection(response.code()) -> EpubBookmarkRemoteResult.Rejected
            else -> EpubBookmarkRemoteResult.Failure
        }
    }

    /**
     * Deletes one bookmark. A 404 counts as success: the server already has nothing to remove,
     * which is exactly the state the pending delete wanted.
     */
    suspend fun deleteBookmark(
        bookDtoId: String,
        bookmarkId: String,
    ): EpubBookmarkRemoteResult<Unit> = withContext(Dispatchers.IO) {
        val call = api?.deleteBookmark(bookDtoId, bookmarkId)
            ?: return@withContext EpubBookmarkRemoteResult.Failure
        val response = runCatching { call.execute() }.getOrNull()
            ?: return@withContext EpubBookmarkRemoteResult.Failure
        when {
            response.isSuccessful || response.code() == 404 -> EpubBookmarkRemoteResult.Success(Unit)
            isPermanentRejection(response.code()) -> EpubBookmarkRemoteResult.Rejected
            else -> EpubBookmarkRemoteResult.Failure
        }
    }

    /**
     * A bookmark write's permanent failures are the request-shape/permission codes. 401 is left
     * to the session authenticator, and 408/429 remain retryable.
     */
    private fun isPermanentRejection(code: Int): Boolean =
        code in 400..499 && code != 401 && code != 408 && code != 429

    /**
     * Synchronously forward a resource request (called directly on the WebViewClient.shouldInterceptRequest
     * thread, reusing the authenticated client).
     * Returns null on failure / no session.
     */
    fun fetchResourceBlocking(url: String): EpubResource? {
        val client = sessionManager.clients.value?.okHttpClient ?: return null
        return runCatching {
            client.newCall(okhttp3.Request.Builder().url(url).build()).execute().use { response ->
                if (!response.isSuccessful) return@runCatching null
                val body = response.body
                val contentType = body.contentType()
                val mime = contentType?.let { "${it.type}/${it.subtype}" } ?: "application/octet-stream"
                val encoding = contentType?.charset()?.name()
                    ?: if (isTextMime(mime)) "utf-8" else null
                EpubResource(body.bytes(), mime, encoding)
            }
        }.getOrNull()
    }

    private fun isTextMime(mime: String): Boolean =
        mime.startsWith("text/") || mime == "application/xhtml+xml" ||
            mime == "application/xml" || mime == "application/javascript" ||
            mime == "image/svg+xml"

    private suspend fun <T> fetchOrNull(block: () -> Call<T>?): T? = withContext(Dispatchers.IO) {
        runCatching {
            val response = block()?.execute() ?: return@runCatching null
            if (response.isSuccessful) response.body() else null
        }.getOrNull()
    }
}

/** Chapter entry (navigable items flattened from readingOrder). */
data class EpubChapter(
    val index: Int,
    val href: String,
    val title: String,
)
