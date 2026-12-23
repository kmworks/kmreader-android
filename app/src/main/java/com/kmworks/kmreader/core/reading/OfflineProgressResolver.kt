package com.kmworks.kmreader.core.reading

import com.kmworks.kmreader.core.api.model.ReadProgressDto
import java.time.Instant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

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

    /** The ACK carries no server timestamp, so retain the durable intent time for cached-sample ordering. */
    fun mirrorFromAcknowledgement(sent: PendingProgress, previousProgressionJson: String? = null) = ProgressMirror(
        page = sent.page,
        completed = sent.completed,
        lastModifiedIso = if (sent.createdAtMs > 0) Instant.ofEpochMilli(sent.createdAtMs).toString() else "",
        // A page ack carries no EPUB locator; keep the locator already mirrored.
        progressionJson = sent.progressionJson ?: previousProgressionJson,
    )

    /**
     * The `readProgress` inside a cached book snapshot is just *some* server observation, frozen when
     * the metadata was saved. The acknowledged mirror can be newer (a page read after that), and
     * feeding the older one to [resolve] would show a page the reader has already passed. Keep the
     * cached sample only when it is at least as recent; otherwise answer null so the mirror wins.
     */
    fun newerServerSample(cached: ReadProgressDto?, mirror: ProgressMirror?): ReadProgressDto? {
        if (cached == null) return null
        if (mirror == null) return cached
        val cachedMs = parseIsoMillis(cached.lastModified) ?: return cached
        val mirrorMs = parseIsoMillis(mirror.lastModifiedIso) ?: return cached
        return if (cachedMs >= mirrorMs) cached else null
    }

    /**
     * Fraction the detail page's read button shows (resume point, or complete). Null means nothing has
     * been recorded, which is what makes the button read "Start reading".
     *
     * An EPUB report carries no page number — a queued/mirrored progression has `page = 0` and only
     * Readium's `totalProgression` — so the fraction falls back to that. Without it an EPUB read
     * offline kept the detail page at "Start reading" even though the position was stored.
     */
    fun displayFraction(resolved: ResolvedReadingProgress, pageCount: Int): Float? = when {
        resolved.completed -> 1f
        resolved.page != null && pageCount > 0 ->
            (resolved.page.toFloat() / pageCount).coerceIn(0f, 1f)
        else -> progressionFraction(resolved.progressionJson)?.takeIf { it > 0f }?.coerceAtMost(1f)
    }

    /** Readium `locator.locations.totalProgression` of a stored progression document; null when absent. */
    fun progressionFraction(progressionJson: String?): Float? {
        val raw = progressionJson?.takeIf { it.isNotBlank() } ?: return null
        return try {
            Json.parseToJsonElement(raw).jsonObject["locator"]
                ?.jsonObject?.get("locations")
                ?.jsonObject?.get("totalProgression")
                ?.jsonPrimitive?.floatOrNull
        } catch (_: Exception) {
            null
        }
    }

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
        val serverMs = parseIsoMillis(serverLastModifiedIso) ?: return false
        return serverMs > pendingCreatedAtMs + toleranceMs
    }

    /**
     * Most other 4xx cannot be fixed by retrying. Authentication expiry (401), request timeout
     * (408) and throttling (429) must keep the user's position queued (iOS #1438/#1442).
     */
    fun isPermanentRejection(code: Int): Boolean =
        code in 400..499 && code != 401 && code != 408 && code != 429

    /** Epoch millis of a Komga ISO-8601 stamp; null when absent or unparseable (never guess). */
    private fun parseIsoMillis(raw: String?): Long? {
        val value = raw?.takeIf { it.isNotBlank() } ?: return null
        return try {
            Instant.parse(value).toEpochMilli()
        } catch (_: Exception) {
            null
        }
    }
}
