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
 */
object CoverUrlRegistry {

    enum class Kind { Series, Book, Collection, ReadList, SmartList }

    private data class CoverRef(val kind: Kind, val dtoId: String)

    private val refs = ConcurrentHashMap<Int, CoverRef>()

    private val _version = MutableStateFlow(0)

    /**
     * Bumped whenever an id that could not be resolved before becomes resolvable: a mapper
     * registered a new ref, a local cover file appeared, or the table was cleared.
     *
     * The registry is a plain map, so a card composed while its row was not registered yet kept the
     * placeholder for as long as it stayed composed — the URL was resolved inside a `remember` that
     * nothing invalidated. Re-entering the tab recreated the composable and "fixed" it. `CoverArt`
     * keys its URL lookup on this version instead, so the cover lands as soon as the row it belongs
     * to is projected, whatever order the list, the projection and the composition happened in.
     */
    val version: StateFlow<Int> = _version.asStateFlow()

    /** See [version]; called by the mappers and by [LocalCoverRegistry]. */
    fun bumpVersion() {
        _version.update { it + 1 }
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
        bumpVersion()
    }

    private fun put(stableId: Int, ref: CoverRef) {
        val previous = refs.put(stableId, ref)
        if (previous != ref) bumpVersion()
        if (previous != null && previous != ref) {
            // The UI uses Int stableIds; if one id maps to another DTO covers get mixed up, so this must be traceable in the logs.
            AppLog.w(
                "CoverUrlRegistry",
                "stableId collision: id=$stableId ${previous.kind}:${previous.dtoId} -> ${ref.kind}:${ref.dtoId}",
            )
        }
    }
}
