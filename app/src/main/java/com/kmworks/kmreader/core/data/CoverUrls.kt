package com.kmworks.kmreader.core.data

import com.kmworks.kmreader.core.logging.AppLog
import com.kmworks.kmreader.core.network.ApiClients
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Single source of truth for cover images, keyed by the UI stable id.
 *
 * The registry stores only the Komga source (kind + DTO id) and builds the absolute URL lazily
 * from the current [ApiClients]. Every DTO -> UI mapper registers here, so screens never need to
 * assemble their own `stableId -> url` maps and a base-url/login change can never leave a stale
 * absolute URL behind.
 *
 * Change notification is **per id** ([versionFor]), not one global counter. A card composes before
 * its row is registered sometimes (the Home tab paints a cached first page, the live projection
 * registers covers one load later, On My Device settles its cover files asynchronously), so a card
 * needs to be woken when *its own* id finally resolves. With a single global version, registering
 * any one row invalidated every visible card's URL lookup and re-issued every cover request — a
 * recomposition/request storm that shows up as scroll jank whenever a page load overlaps scrolling.
 * A per-id counter keeps that wake-up scoped to the one card that actually changed.
 */
object CoverUrlRegistry {

    enum class Kind { Series, Book, Collection, ReadList, SmartList }

    private data class CoverRef(val kind: Kind, val dtoId: String)

    private val refs = ConcurrentHashMap<Int, CoverRef>()

    /**
     * One counter per stable id. Only cards observing [stableId] are invalidated when that id's
     * ref changes. Entries live as long as the process (like [refs]) so a card that re-enters
     * composition keeps its counter; new ids get a fresh zero counter.
     */
    private val versions = ConcurrentHashMap<Int, MutableStateFlow<Int>>()

    /** Cards rendered from a plain `imageUrl` (no stable id) never consult the registry. */
    private val noVersion = MutableStateFlow(0)

    /**
     * Version of one id's ref; bumps only when THIS id is (re)registered or the registry is
     * cleared. Null [stableId] yields a counter that never changes, so callers can subscribe
     * unconditionally without special-casing id-less covers.
     */
    fun versionFor(stableId: Int?): StateFlow<Int> =
        if (stableId == null) noVersion else versions.getOrPut(stableId) { MutableStateFlow(0) }

    private fun bump(stableId: Int) {
        versions.getOrPut(stableId) { MutableStateFlow(0) }.update { it + 1 }
    }

    fun registerSeries(stableId: Int, dtoId: String) = put(stableId, CoverRef(Kind.Series, dtoId))

    fun registerBook(stableId: Int, dtoId: String) = put(stableId, CoverRef(Kind.Book, dtoId))

    fun registerCollection(stableId: Int, dtoId: String) =
        put(stableId, CoverRef(Kind.Collection, dtoId))

    fun registerReadList(stableId: Int, dtoId: String) =
        put(stableId, CoverRef(Kind.ReadList, dtoId))

    fun registerSmartList(stableId: Int, dtoId: String) =
        put(stableId, CoverRef(Kind.SmartList, dtoId))

    /** Whether this stable id was registered by a DTO -> UI mapper. */
    fun contains(stableId: Int): Boolean = refs.containsKey(stableId)

    /** Human-readable mapping for diagnosing a missing/colliding cover. */
    fun debugRef(stableId: Int): String? = refs[stableId]?.let { "${it.kind}:${it.dtoId}" }

    /** Absolute cover URL for a UI stable id, or null when unknown / not logged in. */
    fun url(stableId: Int, clients: ApiClients?): String? {
        val ref = refs[stableId] ?: return null
        // On My Device covers are files, not server URLs: answer them before the session check so a
        // local shelf shows its covers without a Komga client.
        LocalCoverRegistry.uri(ref.dtoId)?.let { return it }
        if (clients == null) return null
        return when (ref.kind) {
            Kind.Series -> clients.seriesThumbnailUrl(ref.dtoId)
            Kind.Book -> clients.bookThumbnailUrl(ref.dtoId)
            Kind.Collection -> clients.collectionThumbnailUrl(ref.dtoId)
            Kind.ReadList -> clients.readListThumbnailUrl(ref.dtoId)
            Kind.SmartList -> clients.smartListThumbnailUrl(ref.dtoId)
        }
    }

    /** Drop everything; used when the active server changes so old ids cannot leak across servers. */
    fun clear() {
        if (refs.isEmpty()) return
        refs.clear()
        // Every id now resolves to null; wake every card that had a version subscription.
        versions.values.forEach { it.update { version -> version + 1 } }
    }

    /**
     * A local cover file for [dtoId] appeared or was evicted. Wake only the cards whose ref points
     * at this dto id (a single series/book plus any list deriving its cover from it), instead of
     * every card on screen as the old global bump did.
     */
    fun bumpVersionForDto(dtoId: String) {
        refs.forEach { (stableId, ref) ->
            if (ref.dtoId == dtoId) bump(stableId)
        }
    }

    private fun put(stableId: Int, ref: CoverRef) {
        val previous = refs.put(stableId, ref)
        if (previous != ref) bump(stableId)
        if (previous != null && previous != ref) {
            // The UI uses Int stableIds; if one id maps to another DTO covers get mixed up, so this must be traceable in the logs.
            AppLog.w(
                "CoverUrlRegistry",
                "stableId collision: id=$stableId ${previous.kind}:${previous.dtoId} -> ${ref.kind}:${ref.dtoId}",
            )
        }
    }
}
