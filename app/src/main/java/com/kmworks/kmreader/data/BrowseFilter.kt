package com.kmworks.kmreader.data

import androidx.annotation.StringRes
import com.kmworks.kmreader.R
import kotlinx.serialization.Serializable

/** Tri-state filter value: Off → Include → Exclude, cycling (mirrors the original FilterChipState). */
enum class TriState {
    Off, Include, Exclude;

    val next: TriState
        get() = when (this) {
            Off -> Include
            Include -> Exclude
            Exclude -> Off
        }
}

enum class ReadStatus(@param:StringRes val labelRes: Int) {
    Unread(R.string.read_status_unread),
    InProgress(R.string.read_status_in_progress),
    Read(R.string.read_status_read),
}

/** Series publication status (mirrors the original SeriesStatus search condition). */
enum class SeriesStatus(@param:StringRes val labelRes: Int, val apiName: String) {
    Ongoing(R.string.series_status_ongoing, "ONGOING"),
    Ended(R.string.series_status_ended, "ENDED"),
    Abandoned(R.string.series_status_abandoned, "ABANDONED"),
    Hiatus(R.string.series_status_hiatus, "HIATUS");

    companion object {
        /** Resolve a server status token (ENDED/ONGOING/…) to its enum; custom server statuses return null. */
        fun fromApiName(token: String): SeriesStatus? = entries.firstOrNull { it.apiName == token }
    }
}

/**
 * Which list a [BrowseOptions] set belongs to.
 *
 * The filter sheet renders different sections per content type and the sort vocabulary differs
 * completely (a series has a release date, a book count and a random order; a book has a page count
 * and a file name), mirroring the separate `SeriesBrowseOptions` / `BrowseOptions` of the
 * original app.
 */
enum class BrowseContentType(@param:StringRes val labelRes: Int) {
    Series(R.string.common_series),
    Books(R.string.browse_scope_books),
}

/** An activated filter condition (negative = excluded; chips render with the inverted variant). */
data class ActiveFilter(val label: String, val negative: Boolean, val kind: String = "")

/** Local download-state filter applied after the server page arrives. */
@Serializable
enum class BrowseDownloadFilter(@param:StringRes val labelRes: Int) {
    All(R.string.common_all),
    Downloaded(R.string.download_filter_downloaded),
    PartiallyDownloaded(R.string.download_filter_partially_downloaded),
    NotDownloaded(R.string.download_filter_not_downloaded),
}

/**
 * Browse filters + sort for one content type (series or books).
 *
 * One class carries both vocabularies because the sheet, the saved-preset store and the paging
 * screens are shared; [BrowseContentType] decides which fields are rendered and turned into server
 * conditions. A series field left over from a book list (or the reverse) is simply ignored.
 */
@Serializable
data class BrowseOptions(
    val sortField: String = BookSortFields.first(),
    val sortAscending: Boolean = true,
    val readStatuses: Map<ReadStatus, TriState> = emptyMap(),
    val oneshot: TriState = TriState.Off,
    // No deleted filter unless picked (mirrors SeriesBrowseOptions.deletedFilter, whose default TriStateFilter
    // yields no condition; the previous Exclude default narrowed search hits by every series Komga flagged deleted)
    val deleted: TriState = TriState.Off,
    val downloadFilter: BrowseDownloadFilter = BrowseDownloadFilter.All,
    // Series only: the "completed" publication flag (mirrors completeFilter of SeriesBrowseOptions)
    val complete: TriState = TriState.Off,
    val authors: List<String> = emptyList(),
    val authorLogicAnd: Boolean = true,
    val tags: List<String> = emptyList(),
    val tagLogicAnd: Boolean = true,
    // Notable-entity dimension (shared by book/series search; mirrors the original
    // MetadataFilterConfig.notableEntitiesLogic, default ∧)
    val notableEntities: List<NotableEntity> = emptyList(),
    val notableEntitiesAllMatch: Boolean = true,
    // Series metadata dimensions (series only; mirrors the publisher/genre/… conditions of the original SeriesSearch)
    val publishers: List<String> = emptyList(),
    val genres: List<String> = emptyList(),
    val ageRatings: List<String> = emptyList(),
    val languages: List<String> = emptyList(),
    val releaseYears: List<String> = emptyList(),
    // Series status tri-state: included statuses are one ∧/∨ group, excluded ones are separate ≠ leaves
    // (mirrors includeSeriesStatuses / excludeSeriesStatuses + seriesStatusLogic of SeriesBrowseOptions).
    val seriesStatuses: List<SeriesStatus> = emptyList(),
    val excludedSeriesStatuses: List<SeriesStatus> = emptyList(),
    val seriesStatusAllMatch: Boolean = true,
)

/** Whether conditions other than sort narrow the rows a list may contain. */
fun BrowseOptions.hasActiveConditions(contentType: BrowseContentType): Boolean {
    if (readStatuses.values.any { it != TriState.Off }) return true
    if (oneshot != TriState.Off || deleted != TriState.Off || downloadFilter != BrowseDownloadFilter.All) return true
    if (authors.isNotEmpty() || tags.isNotEmpty() || notableEntities.isNotEmpty()) return true
    return contentType == BrowseContentType.Series && (
        complete != TriState.Off || publishers.isNotEmpty() || genres.isNotEmpty() ||
            ageRatings.isNotEmpty() || languages.isNotEmpty() || releaseYears.isNotEmpty() ||
            seriesStatuses.isNotEmpty() || excludedSeriesStatuses.isNotEmpty()
        )
}

/**
 * Book sort tokens, in the order the filter sheet lists them (mirrors BookSortField of the original
 * app: 卷号 is the default so that books of one series stay in reading order). Books keep their
 * plain 标题 field (metadata.title); only the series vocabulary drops it in favour of the sort key.
 */
val BookSortFields = listOf(
    "series",
    "metadata.title",
    "createdDate",
    "lastModifiedDate",
    "metadata.releaseDate",
    "readProgress.readDate",
    "fileSize",
    "name",
    "media.pagesCount",
)

/**
 * Series sort tokens, in the order the filter sheet lists them. The keys are the ones Komga's own
 * web UI sends (next-ui/src/types/sort.ts, sortSeries), so the server sorts by exactly what the
 * picker says. Only this series vocabulary drops the plain 标题 field: metadata.titleSort is its
 * sole title-ish entry (shown as 标题 in the sheet), and name is the directory name on disk
 * ("Directory name" in the web UI).
 */
val SeriesSortFields = listOf(
    "metadata.titleSort",
    "name",
    "createdDate",
    "lastModifiedDate",
    "readDate",
    "booksMetadata.releaseDate",
    "booksCount",
    "random",
)

/**
 * Sort token of the search tab only: with no sort parameter Komga ranks hits by relevance
 * (SeriesService.getSeries does the same). It is the search tab's default, and the entry that
 * takes the user back to relevance after a field was picked; the catalogue vocabularies never
 * offer it, so a library list always sorts by a real field.
 */
const val SortRelevance = "relevance"

/** Komga's real list-order sort properties (kmrs webui: collection.number / readList.number). */
const val SortCollectionOrder = "collection.number"
const val SortReadListOrder = "readList.number"

/** The list-order sort property of [contentType]'s list detail page. */
fun listOrderTokenFor(contentType: BrowseContentType): String = when (contentType) {
    BrowseContentType.Series -> SortCollectionOrder
    BrowseContentType.Books -> SortReadListOrder
}

/**
 * Whether a pure reading-progress change can alter membership or ordering, mirroring
 * `isSensitiveToReadingProgress` of the iOS browse options: a read-date sort reorders on progress, and
 * read-status filters change membership. False means a screen patches its rows and issues no request.
 */
fun BrowseOptions.isSensitiveToReadingProgress(contentType: BrowseContentType): Boolean {
    val readDateSort = when (contentType) {
        BrowseContentType.Series -> "readDate"
        BrowseContentType.Books -> "readProgress.readDate"
    }
    return sortField == readDateSort || readStatuses.isNotEmpty()
}

/** Sort vocabulary of an ordered collection/read list: its own sequence first, then the fields. */
fun listOrderSortFields(contentType: BrowseContentType): List<String> =
    listOf(listOrderTokenFor(contentType)) + sortFieldsFor(contentType)

/** Default options of an ordered list detail: list order, the way search defaults to relevance. */
fun defaultListOrderOptions(contentType: BrowseContentType): BrowseOptions =
    defaultBrowseOptions(contentType).copy(sortField = listOrderTokenFor(contentType))

/**
 * The field an *unordered* collection/read list sorts by, mirroring Komga: title for series, release
 * date for books. Komga's detail endpoints return members in their raw `seriesIds` / `bookIds` array
 * order and its docs state an unordered collection is alphabetical while an unordered read list is by
 * release date; the iOS app defaults the same way (`CollectionSeriesBrowseOptions` → title,
 * `ReadListBookBrowseOptions` → release date). Neither list keeps a sequence worth showing, so this is
 * the field the page falls back to instead of its list order.
 */
fun defaultUnorderedListSortField(contentType: BrowseContentType): String = when (contentType) {
    BrowseContentType.Series -> "metadata.titleSort"
    BrowseContentType.Books -> "metadata.releaseDate"
}

/**
 * Sort vocabulary of a list detail page: its own sequence only when the list declares one, then the
 * catalogue fields. An unordered list has no sequence to offer -- sorting it by 列表顺序 would order
 * the members by the position they happen to occupy in the array, which is not a decision anyone made.
 */
fun listSortFields(contentType: BrowseContentType, ordered: Boolean): List<String> =
    if (ordered) listOrderSortFields(contentType) else sortFieldsFor(contentType)

/**
 * [options] as a list of [ordered] members can express them: a list-order choice on an unordered list
 * (this page's default, or one an older build stored) becomes that page's own field default, ascending,
 * since the sequence it names does not exist there. Ordered lists keep every field they can sort by,
 * sequence included. Mirrors the iOS app, whose unordered lists default to title/release date and never
 * offer their sequence.
 */
fun listOptionsFor(
    contentType: BrowseContentType,
    options: BrowseOptions,
    ordered: Boolean,
): BrowseOptions {
    if (ordered || options.sortField != listOrderTokenFor(contentType)) return options
    return options.copy(sortField = defaultUnorderedListSortField(contentType), sortAscending = true)
}

/**
 * [options] after the list's own ordered flag was toggled to [ordered]. Turning it on shows the
 * sequence the list now declares -- a field sort picked while the list had none is not a choice about
 * an order that did not exist yet, and the drag handle belongs to that sequence. Turning it off falls
 * back to the page's field default (see [listOptionsFor]). Mirrors the iOS app, which reloads the
 * members from the first page on the same toggle.
 */
fun listOptionsAfterOrderedChange(
    contentType: BrowseContentType,
    options: BrowseOptions,
    ordered: Boolean,
): BrowseOptions = if (ordered) {
    options.copy(sortField = listOrderTokenFor(contentType), sortAscending = true)
} else {
    listOptionsFor(contentType, options, ordered = false)
}

/**
 * A filter panel whose sort and conditions survive leaving and re-entering its page (mirrors the
 * per-context `@AppStorage` browse options of the iOS app: seriesBrowseOptions, bookBrowseOptions,
 * collectionSeriesBrowseOptions, …).
 *
 * Deliberately absent: the search tab, a dashboard section detail and the library page a metadata
 * chip pushed. Those are transient surfaces: their conditions belong to the query or the jump, not
 * to the user's standing catalogue preferences.
 */
enum class BrowseOptionsScope(
    val contentType: BrowseContentType,
    /** Collection/read list detail panels offer (and default to) their own list order. */
    val allowsListOrder: Boolean = false,
) {
    LibrarySeries(BrowseContentType.Series),
    LibraryBooks(BrowseContentType.Books),
    CollectionDetail(BrowseContentType.Series, allowsListOrder = true),
    ReadListDetail(BrowseContentType.Books, allowsListOrder = true),
    SeriesDetail(BrowseContentType.Books),
    SmartListSeries(BrowseContentType.Series),
    SmartListBooks(BrowseContentType.Books),
    ;

    /** Options a scope starts with when this instance never recorded a choice. */
    val defaultOptions: BrowseOptions
        get() = if (allowsListOrder) {
            defaultListOrderOptions(contentType)
        } else {
            defaultBrowseOptions(contentType)
        }

    /** Sort vocabulary the panel of this scope offers, in sheet order. */
    val sortFields: List<String>
        get() = if (allowsListOrder) listOrderSortFields(contentType) else sortFieldsFor(contentType)
}

/**
 * A stored option set as it applies to [scope]: an obsolete sort token (a legacy preset, a token from
 * the other catalogue, relevance or a list-order field the scope does not offer) becomes that scope's
 * default instead of reaching a server query -- or a chip -- as an unknown string.
 */
fun BrowseOptions.normalizedFor(scope: BrowseOptionsScope): BrowseOptions = copy(
    sortField = normalizeSortField(
        sortField,
        scope.contentType,
        allowRelevance = false,
        allowListOrder = scope.allowsListOrder,
    ),
)

fun sortFieldsFor(contentType: BrowseContentType): List<String> = when (contentType) {
    BrowseContentType.Series -> SeriesSortFields
    BrowseContentType.Books -> BookSortFields
}

/** [sortFieldsFor] with relevance in front: the list the search tab's sort card shows. */
fun searchSortFieldsFor(contentType: BrowseContentType): List<String> =
    listOf(SortRelevance) + sortFieldsFor(contentType)

/**
 * Sort tokens persisted by older builds (before the iOS token vocabulary) mapped onto the book
 * equivalents; presets saved then still resolve to a real server sort field.
 */
private val LegacyBookSortFields = mapOf(
    "number" to "series",
    "title" to "metadata.title",
    "releaseDate" to "metadata.releaseDate",
    "lastModified" to "lastModifiedDate",
    "pageCount" to "media.pagesCount",
)

/** Same for series presets: the old build reused the book token list for the series tab. */
private val LegacySeriesSortFields = mapOf(
    "number" to "metadata.titleSort",
    "title" to "metadata.titleSort",
    "titleSort" to "metadata.titleSort",
    // The removed 标题 entry (metadata.title) now sorts by the sort key it was folded into.
    "metadata.title" to "metadata.titleSort",
    "releaseDate" to "booksMetadata.releaseDate",
    "metadata.releaseDate" to "booksMetadata.releaseDate",
    "release_date" to "booksMetadata.releaseDate",
    "added_date" to "createdDate",
    "created" to "createdDate",
    "updated_date" to "lastModifiedDate",
    "lastModified" to "lastModifiedDate",
    "fileLastModified" to "readDate",
    "readProgress.readDate" to "readDate",
    "fileSize" to "booksCount",
    "pageCount" to "booksCount",
)

/**
 * Canonical sort token for [contentType]: an already-valid token is kept, a legacy token is mapped,
 * and anything else falls back to the type default (never a token the server cannot sort by).
 */
fun normalizeSortField(
    field: String,
    contentType: BrowseContentType,
    allowRelevance: Boolean = false,
    allowListOrder: Boolean = false,
): String {
    val fields = sortFieldsFor(contentType)
    // List order, like relevance, belongs only to the panels that offer it (collection/read list
    // detail pages); anywhere else it falls back to the catalogue default, exactly like relevance.
    if (field == listOrderTokenFor(contentType)) return if (allowListOrder) field else fields.first()
    // Relevance is not part of the catalogue vocabulary: only the search tab's panel, which lists it,
    // keeps it; a catalogue panel falls back to its own default field
    if (field == SortRelevance) return if (allowRelevance) field else fields.first()
    if (field in fields) return field
    val legacy = when (contentType) {
        BrowseContentType.Series -> LegacySeriesSortFields
        BrowseContentType.Books -> LegacyBookSortFields
    }
    val mapped = legacy[field]
    if (mapped != null && mapped in fields) return mapped
    return fields.first()
}

/** Fresh options for [contentType] with that type's default sort (series default is 标题, books 卷号). */
fun defaultBrowseOptions(contentType: BrowseContentType = BrowseContentType.Books): BrowseOptions =
    BrowseOptions(sortField = sortFieldsFor(contentType).first())

/**
 * Fresh options for the search tab of [contentType]: relevance until the user picks a field in the
 * sort card, which then takes over (the request sends that field even while a term is present).
 */
fun defaultSearchOptions(contentType: BrowseContentType): BrowseOptions =
    defaultBrowseOptions(contentType).copy(sortField = SortRelevance)

/**
 * A preset as it applies inside a panel of [contentType]: its stored sort token falls back to that
 * panel's vocabulary when the panel does not offer it (a preset saved from the search tab carries
 * relevance, which a catalogue list cannot sort by).
 */
fun SavedFilter.appliedTo(contentType: BrowseContentType, sortFields: List<String>): BrowseOptions =
    options.copy(
        sortField = normalizeSortField(
            options.sortField,
            contentType,
            allowRelevance = SortRelevance in sortFields,
        ),
    )

/**
 * Options a filter panel starts from when its reset is pressed: every condition back to default and
 * the sort back to the first entry of the panel's own vocabulary -- relevance on the search tab, the
 * type's default field in the catalogues.
 *
 * [defaultSortField] overrides that: a list detail page resets to the sort it is defined by (title /
 * release date when unordered), not to the first entry of a vocabulary whose order is about
 * presentation.
 */
fun resetOptionsFor(
    contentType: BrowseContentType,
    sortFields: List<String>,
    defaultSortField: String? = null,
): BrowseOptions {
    val fallback = defaultBrowseOptions(contentType).sortField
    val field = defaultSortField?.takeIf { it in sortFields } ?: sortFields.firstOrNull() ?: fallback
    return defaultBrowseOptions(contentType).copy(sortField = field)
}

/**
 * Whether a sort field has a direction. 随机 of the series list is an unordered shuffle, so the
 * direction picker is hidden for it (mirrors supportsDirection of SeriesSortField).
 */
fun supportsSortDirection(field: String, contentType: BrowseContentType): Boolean =
    field != SortRelevance &&
        !(contentType == BrowseContentType.Series && field == "random")

/**
 * Filter preset shared across pages (the original stores a savedFilter table; persisted locally in
 * FilterPresetStore). [contentType] keeps a book preset from being applied to the series list, whose
 * sort tokens and dimensions do not exist there.
 */
@Serializable
data class SavedFilter(
    val name: String,
    val contentType: BrowseContentType = BrowseContentType.Books,
    val options: BrowseOptions,
)
