package com.kmworks.kmreader.ui.library

import androidx.annotation.StringRes
import com.kmworks.kmreader.R
import com.kmworks.kmreader.data.BrowseContentType
import com.kmworks.kmreader.data.BrowseOptions
import com.kmworks.kmreader.data.NotableEntity
import com.kmworks.kmreader.data.filterKey

/** Which library list the screen is showing: series or books (mirrors the iOS fixedContent of the
 *  browse page pushed by a metadata chip). */
enum class LibraryContentType(@param:StringRes val labelRes: Int) {
    Series(R.string.common_series),
    Books(R.string.browse_scope_books),
}

/** The filter panel type matching this tab: each tab edits its own options. */
fun LibraryContentType.toBrowseContentType(): BrowseContentType = when (this) {
    LibraryContentType.Series -> BrowseContentType.Series
    LibraryContentType.Books -> BrowseContentType.Books
}

/**
 * A metadata-chip jump from a detail page onto the library list.
 *
 * The detail pages only emit the internal route ("author · X", "notable · kind · X", …); the list the
 * route applies to is decided by the page it was tapped on (mirrors the iOS NavDestination cases
 * `.browseSeriesWith…` / `.browseBooksWith…`, each pushing a BrowseView with a fixed content type).
 *
 * [requestId] is bumped on every jump, even for the same chip, so that a repeated jump re-applies the
 * filter instead of being treated as an unchanged state.
 */
data class LibraryFilterRequest(
    val route: String,
    val contentType: LibraryContentType = LibraryContentType.Series,
    val requestId: Long = 0L,
)

/** Wire tokens of the metadata-filter route shared with the detail screens (they emit, the library
 *  screen consumes). Internal routing values only; display labels are localized at render time. */
internal const val FILTER_KIND_AUTHOR = "author"
internal const val FILTER_KIND_TAG = "tag"
internal const val FILTER_KIND_PUBLISHER = "publisher"
internal const val FILTER_KIND_GENRE = "genre"
internal const val FILTER_KIND_AGE_RATING = "ageRating"
internal const val FILTER_KIND_LANGUAGE = "language"
internal const val FILTER_KIND_RELEASE_YEAR = "releaseYear"
internal const val FILTER_KIND_NOTABLE = "notable"

/** The condition a chip route injected into the browse options, kept around so it can be revoked again
 *  ([added] is false when the list already carried that value, in which case revoking must leave it alone). */
internal data class AppliedMetadataRoute(
    val kind: String,
    val value: String,
    val added: Boolean,
)

/** Parsed chip route, before we know whether the value was already part of the list. */
internal data class ParsedFilterRoute(
    val kind: String,
    val value: String,
    val notableEntity: NotableEntity? = null,
)

/** Parses a detail-page chip route. Null for an unknown token, so the caller can ignore it. */
internal fun parseFilterRoute(route: String): ParsedFilterRoute? {
    val parts = route.split("·").map { it.trim() }
    val kind = parts.getOrNull(0).orEmpty()
    return when {
        parts.size == 3 && kind == FILTER_KIND_NOTABLE && parts[2].isNotBlank() -> {
            val entity = NotableEntity(name = parts[2], kind = parts[1])
            ParsedFilterRoute(kind = kind, value = entity.filterKey, notableEntity = entity)
        }
        parts.size == 2 && parts[1].isNotBlank() && kind in setOf(
            FILTER_KIND_AUTHOR, FILTER_KIND_TAG, FILTER_KIND_PUBLISHER, FILTER_KIND_GENRE,
            FILTER_KIND_AGE_RATING, FILTER_KIND_LANGUAGE, FILTER_KIND_RELEASE_YEAR,
        ) -> ParsedFilterRoute(kind = kind, value = parts[1])
        else -> null
    }
}

/**
 * Applies a chip route ("author · X", "publisher · X", "notable · kind · X") on top of [base].
 *
 * Switching chips replaces the previous condition wholesale (mirrors iOS metadataFilter), which the caller
 * does by revoking its previous result with [revokeFilterRoute] first. Returns null for a route the list does
 * not understand, so an unknown token is ignored instead of wiping the current filter.
 */
internal fun applyFilterRoute(
    base: BrowseOptions,
    route: String,
): Pair<BrowseOptions, AppliedMetadataRoute>? {
    val parsed = parseFilterRoute(route) ?: return null
    val kind = parsed.kind
    val value = parsed.value
    val present = when (kind) {
        FILTER_KIND_AUTHOR -> value in base.authors
        FILTER_KIND_TAG -> value in base.tags
        FILTER_KIND_PUBLISHER -> value in base.publishers
        FILTER_KIND_GENRE -> value in base.genres
        FILTER_KIND_AGE_RATING -> value in base.ageRatings
        FILTER_KIND_LANGUAGE -> value in base.languages
        FILTER_KIND_RELEASE_YEAR -> value in base.releaseYears
        FILTER_KIND_NOTABLE -> base.notableEntities.any { it.filterKey == value }
        else -> return null
    }
    if (present) return base to AppliedMetadataRoute(kind = kind, value = value, added = false)
    val next = when (kind) {
        FILTER_KIND_AUTHOR -> base.copy(authors = base.authors + value)
        FILTER_KIND_TAG -> base.copy(tags = base.tags + value)
        FILTER_KIND_PUBLISHER -> base.copy(publishers = base.publishers + value)
        FILTER_KIND_GENRE -> base.copy(genres = base.genres + value)
        FILTER_KIND_AGE_RATING -> base.copy(ageRatings = base.ageRatings + value)
        FILTER_KIND_LANGUAGE -> base.copy(languages = base.languages + value)
        FILTER_KIND_RELEASE_YEAR -> base.copy(releaseYears = base.releaseYears + value)
        FILTER_KIND_NOTABLE -> base.copy(
            notableEntities = base.notableEntities + parsed.notableEntity!!,
        )
        else -> return null
    }
    return next to AppliedMetadataRoute(kind = kind, value = value, added = !present)
}

/** Removes the condition [applyFilterRoute] injected, leaving every other browse option untouched. */
internal fun revokeFilterRoute(
    options: BrowseOptions,
    applied: AppliedMetadataRoute,
): BrowseOptions {
    // The value was already part of the list before the jump: revoking must not drop the user's own filter
    if (!applied.added) return options
    return when (applied.kind) {
        FILTER_KIND_AUTHOR -> options.copy(authors = options.authors - applied.value)
        FILTER_KIND_TAG -> options.copy(tags = options.tags - applied.value)
        FILTER_KIND_PUBLISHER -> options.copy(publishers = options.publishers - applied.value)
        FILTER_KIND_GENRE -> options.copy(genres = options.genres - applied.value)
        FILTER_KIND_AGE_RATING -> options.copy(ageRatings = options.ageRatings - applied.value)
        FILTER_KIND_LANGUAGE -> options.copy(languages = options.languages - applied.value)
        FILTER_KIND_RELEASE_YEAR -> options.copy(releaseYears = options.releaseYears - applied.value)
        FILTER_KIND_NOTABLE -> options.copy(
            notableEntities = options.notableEntities.filterNot { it.filterKey == applied.value },
        )
        else -> options
    }
}
