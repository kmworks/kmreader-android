package com.kmworks.kmreader.core.reading

import com.kmworks.kmreader.core.api.model.ReadProgressDto
import java.time.Instant

/** Progress the reader should resume from, after folding server, mirror and local intent. */
data class ResolvedReadingProgress(
    /** Server page number, or null when there is nothing to resume (start from page 0). */
    val page: Int?,
    val completed: Boolean,
    /** Raw Readium progression for EPUB; null for DIVINA. */
    val progressionJson: String?,
    val source: Source,
) {
    enum class Source { PENDING, SERVER, MIRROR, NONE }
}

/**
 * Pure resume/conflict rules shared by the reader, the EPUB repository and the sync service.
 *
 * Precedence: a locally queued write wins (it is the user's latest action), then the server, then
 * the last acknowledged mirror. Keeping the mirror is what makes a downloaded book resumable with
 * no network at all — before this existed a failed GET degraded to "no progress" and reopened at
 * page 1.
 */
object OfflineProgressResolver {

    /** NTP-synced devices agree within a second; 60 s avoids false stale positives. */
    const val STALE_TOLERANCE_MS = 60_000L

    fun resolve(
        server: ReadProgressDto?,
        mirror: ProgressMirror?,
        pending: PendingProgress?,
    ): ResolvedReadingProgress = when {
        pending != null && pending.intent != ProgressIntent.MARK_UNREAD ->
            ResolvedReadingProgress(
                page = if (pending.completed) null else pending.page.takeIf { it > 0 },
                completed = pending.completed,
                progressionJson = pending.progressionJson,
                source = ResolvedReadingProgress.Source.PENDING,
            )

        pending?.intent == ProgressIntent.MARK_UNREAD ->
            ResolvedReadingProgress(null, false, null, ResolvedReadingProgress.Source.PENDING)

        server != null && (server.completed || server.page > 0) ->
            ResolvedReadingProgress(
                page = if (server.completed) null else server.page.takeIf { it > 0 },
                completed = server.completed,
                // Komga's BookDto carries no WebPub locator, so an EPUB mirror keeps that part.
                progressionJson = mirror?.progressionJson,
                source = ResolvedReadingProgress.Source.SERVER,
            )

        mirror != null ->
            ResolvedReadingProgress(
                page = if (mirror.completed) null else mirror.page.takeIf { it > 0 },
                completed = mirror.completed,
                progressionJson = mirror.progressionJson,
                source = ResolvedReadingProgress.Source.MIRROR,
            )

        else -> ResolvedReadingProgress(null, false, null, ResolvedReadingProgress.Source.NONE)
    }

    fun mirrorFromServer(server: ReadProgressDto, progressionJson: String? = null) = ProgressMirror(
        page = server.page,
        completed = server.completed,
        lastModifiedIso = server.lastModified,
        progressionJson = progressionJson,
    )

    /**
     * True when the server's progress was written after this local intent was queued: replaying the
     * intent would silently move the book backwards. A missing/unparseable timestamp is not stale —
     * treating it as such would drop legitimate writes on servers that omit the field.
     */
    fun isStale(
        serverLastModifiedIso: String?,
        pendingCreatedAtMs: Long,
        toleranceMs: Long = STALE_TOLERANCE_MS,
    ): Boolean {
        val raw = serverLastModifiedIso?.takeIf { it.isNotBlank() } ?: return false
        val serverMs = try {
            Instant.parse(raw).toEpochMilli()
        } catch (_: Exception) {
            return false
        }
        return serverMs > pendingCreatedAtMs + toleranceMs
    }

    /** 409 and most other 4xx cannot be fixed by retrying; 408/429 and 5xx can. */
    fun isPermanentRejection(code: Int): Boolean =
        code in 400..499 && code != 408 && code != 429
}
