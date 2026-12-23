package com.kmworks.kmreader.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Business
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Sell
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Stars
import androidx.compose.material.icons.outlined.TheaterComedy
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.data.ImageLoaderEntryPoint
import com.kmworks.kmreader.data.ActiveFilter
import com.kmworks.kmreader.data.appliedTo
import com.kmworks.kmreader.data.BrowseContentType
import com.kmworks.kmreader.data.BrowseDownloadFilter
import com.kmworks.kmreader.data.BrowseOptions
import com.kmworks.kmreader.data.ReadStatus
import com.kmworks.kmreader.data.SavedFilter
import com.kmworks.kmreader.data.SeriesStatus
import com.kmworks.kmreader.data.listOrderTokenFor
import com.kmworks.kmreader.data.SortRelevance
import com.kmworks.kmreader.data.TriState
import com.kmworks.kmreader.data.filterKey
import com.kmworks.kmreader.data.normalizeSortField
import com.kmworks.kmreader.data.notableEntityFromFilterKey
import com.kmworks.kmreader.data.resetOptionsFor
import com.kmworks.kmreader.data.sortFieldsFor
import com.kmworks.kmreader.data.supportsSortDirection
import dagger.hilt.android.EntryPointAccessors
import com.kmworks.kmreader.ui.theme.AppUiStyle
import com.kmworks.kmreader.ui.theme.LocalAppUiStyle
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Layout mode (mirrors BrowseLayoutMode: list/grid/largeGrid), cycled. */
enum class BrowseLayout(@param:StringRes val labelRes: Int) {
    List(R.string.layout_list), Grid(R.string.layout_grid), LargeGrid(R.string.layout_large_grid);

    /**
     * The glyph describes the layout itself. It used to be one shared Sort icon, which reads as the
     * neighbouring filter chip's metaphor instead of as "how are these cards arranged".
     */
    val icon: ImageVector
        get() = when (this) {
            List -> Icons.AutoMirrored.Filled.ViewList
            Grid -> Icons.Filled.GridView
            LargeGrid -> Icons.Filled.Dashboard
        }

    val next: BrowseLayout
        get() = when (this) {
            List -> Grid
            Grid -> LargeGrid
            LargeGrid -> List
        }
}

/**
 * Per-page persisted layout state (mirrors iOS per-page layout memory; stored in
 * AppSettingsStore.browseLayoutOverrides).
 * Returns the current layout and a setter; writes apply locally first and stay
 * consistent once persistence flows back.
 */
@Composable
fun rememberPersistentBrowseLayout(
    page: String,
    default: BrowseLayout,
): Pair<BrowseLayout, (BrowseLayout) -> Unit> {
    val context = LocalContext.current
    val appSettings = remember(context) {
        EntryPointAccessors.fromApplication(
            context.applicationContext,
            ImageLoaderEntryPoint::class.java,
        ).appSettingsStore()
    }
    val scope = rememberCoroutineScope()
    // The flow factory must be remembered, otherwise every recomposition rebuilds the flow and restarts collection.
    val layoutFlow = remember(page) { appSettings.browseLayout(page) }
    // Seed with AppSettingsStore's warm snapshot: a null initial would paint the page default for a
    // frame (or a few, while the DataStore read lands) and only then jump to the stored layout —
    // which re-flows the grid and resizes every card right after the screen appears.
    val initialLayout = remember(page) { appSettings.browseLayoutName(page) }
    val stored by layoutFlow.collectAsState(initial = initialLayout)
    // This round's immediate override (instant feedback before the persisted write flows back)
    var local by remember(page) { mutableStateOf<BrowseLayout?>(null) }
    val value = local
        ?: stored?.let { name -> BrowseLayout.entries.firstOrNull { it.name == name } }
        ?: default
    return value to { next ->
        local = next
        scope.launch { appSettings.setBrowseLayout(page, next.name) }
    }
}

/**
 * Filter entry point for pages whose toolbar holds icon buttons instead of the chip flow. The badge
 * count and the tinted icon are the only signal that filters are narrowing the list there: without
 * them the button looks identical whether the panel holds conditions or nothing at all.
 */
@Composable
fun BrowseFilterButton(
    options: BrowseOptions,
    contentType: BrowseContentType,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val count = options.activeFilterLabels(contentType).size
    IconButton(onClick = onClick, modifier = modifier) {
        BadgedBox(
            badge = {
                if (count > 0) {
                    Badge { Text(count.toString()) }
                }
            },
        ) {
            Icon(
                Icons.Filled.FilterList,
                contentDescription = if (count > 0) {
                    stringResource(R.string.browse_filter_count, count)
                } else {
                    stringResource(R.string.browse_filter)
                },
                tint = if (count > 0) MaterialTheme.colorScheme.primary else LocalContentColor.current,
            )
        }
    }
}

/**
 * Pill geometry and fills shared by the browse-level chip rows (the search tab and the library).
 * M3's stock chip is an 8dp rounded rect drawn with a hairline outline; these rows use a filled
 * pill instead, and the selected state is the theme accent, so an active scope or filter separates
 * from its neighbours by fill rather than by a border.
 */
@Composable
internal fun browseChipShape() = RoundedCornerShape(16.dp)

@Composable
internal fun browseAssistChipColors(
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    keepLookWhenDisabled: Boolean = false,
) = AssistChipDefaults.assistChipColors(
    containerColor = containerColor,
    labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
    leadingIconContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    // A chip that carries information but cannot be opened (the search tab's relevance chip) has to
    // keep its full-strength look: a greyed chip would read as "the results are not ordered at all".
    // The disabled slots stay the live colours, so enabled = false removes the tap and the ripple
    // without changing a single pixel.
    disabledContainerColor = containerColor.copy(
        alpha = if (keepLookWhenDisabled) 1f else 0.12f,
    ),
    disabledLabelColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(
        alpha = if (keepLookWhenDisabled) 1f else 0.38f,
    ),
    disabledLeadingIconContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(
        alpha = if (keepLookWhenDisabled) 1f else 0.38f,
    ),
)

@Composable
internal fun browseFilterChipColors() = FilterChipDefaults.filterChipColors(
    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
    labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
    iconColor = MaterialTheme.colorScheme.onSurfaceVariant,
    selectedContainerColor = MaterialTheme.colorScheme.primary,
    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
    selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary,
)

/**
 * Filter chip flow (mirrors the horizontal chip row of the original BookFilterView /
 * SeriesFilterView): [layout] [presets] [sort] + active-condition chips; tapping any chip opens
 * the full panel. [contentType] decides which presets and which sort vocabulary apply.
 */
@Composable
fun BrowseFilterChipFlow(
    options: BrowseOptions,
    contentType: BrowseContentType,
    layout: BrowseLayout,
    onLayoutChange: (BrowseLayout) -> Unit,
    onOpenOptions: () -> Unit,
    onApplyPreset: (SavedFilter) -> Unit,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    /** An ordered list detail shows its own sequence; the chip says so instead of naming a field. */
    listOrder: Boolean = false,
) {
    var presetsOpen by remember { mutableStateOf(false) }
    val loadingLabel = stringResource(R.string.common_loading)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Layout toggle
        AssistChip(
            onClick = { onLayoutChange(layout.next) },
            label = { Text(stringResource(layout.labelRes)) },
            leadingIcon = { Icon(layout.icon, contentDescription = null, modifier = Modifier.size(18.dp)) },
            shape = browseChipShape(),
            colors = browseAssistChipColors(),
            border = null,
        )
        // Filter presets (the original savedFilter, persisted in FilterPresetStore, reused across pages)
        val browsePresets = rememberBrowseFilterPresets()
        val presetsForType = browsePresets.presets.filter { it.contentType == contentType }
        Column {
            AssistChip(
                onClick = { presetsOpen = true },
                label = { Text(stringResource(R.string.filter_presets)) },
                leadingIcon = { Icon(Icons.Filled.Bookmark, contentDescription = null, modifier = Modifier.size(18.dp)) },
                shape = browseChipShape(),
                colors = browseAssistChipColors(),
                border = null,
            )
            KmDropdownMenu(expanded = presetsOpen, onDismissRequest = { presetsOpen = false }) {
                if (presetsForType.isEmpty()) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.filter_no_presets)) },
                        enabled = false,
                        onClick = {},
                    )
                }
                presetsForType.forEach { preset ->
                    DropdownMenuItem(
                        text = { Text(preset.name) },
                        trailingIcon = {
                            IconButton(onClick = { browsePresets.delete(preset.name, contentType) }) {
                                Icon(
                                    Icons.Filled.Close,
                                    contentDescription = stringResource(R.string.filter_delete_preset),
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        },
                        onClick = {
                            presetsOpen = false
                            // A catalogue row has no relevance entry, so a preset saved by the
                            // search tab applies with its own first field instead
                            onApplyPreset(
                                preset.copy(
                                    options = preset.appliedTo(contentType, sortFieldsFor(contentType)),
                                ),
                            )
                        },
                    )
                }
            }
        }
        // Current sort (tap to open the full panel); 随机 has no direction
        AssistChip(
            onClick = onOpenOptions,
            label = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (listOrder) {
                            stringResource(R.string.lists_sort_list_order)
                        } else {
                            browseSortFieldLabel(options.sortField, contentType)
                        },
                    )
                    if (loading) {
                        Spacer(Modifier.width(4.dp))
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp).semantics { contentDescription = loadingLabel },
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            strokeWidth = 2.dp,
                        )
                    } else if (supportsSortDirection(options.sortField, contentType)) {
                        Icon(
                            if (options.sortAscending) Icons.Filled.KeyboardArrowUp
                            else Icons.Filled.KeyboardArrowDown,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            },
            shape = browseChipShape(),
            colors = browseAssistChipColors(),
            border = null,
        )
        // Active-condition chips (negative = excluded, rendered in the error-tone variant)
        options.activeFilterLabels(contentType).forEach { filter ->
            if (filter.negative) {
                NegativeFilterChip(label = filter.label, onClick = onOpenOptions)
            } else {
                FilterChip(
                    selected = true,
                    onClick = onOpenOptions,
                    label = { Text(filter.label) },
                    shape = browseChipShape(),
                    colors = browseFilterChipColors(),
                    border = null,
                )
            }
        }
    }
}

/**
 * Standalone sort chip for pages whose chip row holds other controls too (the search tab's scope
 * chips). Tapping it opens the full panel, exactly like the sort chip of [BrowseFilterChipFlow].
 * Emits a single chip into the caller's [Row].
 */
@Composable
fun BrowseSortChip(
    options: BrowseOptions,
    contentType: BrowseContentType,
    onOpenOptions: () -> Unit,
    // A scope whose lists are not filterable still shows the order, but is not a way into the panel.
    // The chip keeps its normal colours (a greyed chip would read as "nothing is ordering this")
    // through keepLookWhenDisabled, while enabled = false is what actually removes the tap, the
    // ripple and the accessibility click action.
    clickable: Boolean = true,
    // Number of conditions narrowing the results, shown as the count badge. The filter chip used to
    // carry that count; with it gone, the chip row has no other way to admit a filtered result set.
    activeFilters: Int = 0,
    loading: Boolean = false,
) {
    val filterCountLabel = stringResource(R.string.browse_filter_count, activeFilters)
    val loadingLabel = stringResource(R.string.common_loading)
    // The stock M3 badge -- the same red, content colour and inset as the badge on the library's
    // filter button, so the two read as one affordance rather than two visual languages.
    BadgedBox(
        badge = {
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp).semantics {
                        contentDescription = loadingLabel
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    strokeWidth = 2.dp,
                )
            } else if (activeFilters > 0) {
                Badge(
                    // A bare digit says nothing on its own; name what it counts
                    modifier = Modifier.clearAndSetSemantics { contentDescription = filterCountLabel },
                ) {
                    Text(if (activeFilters > 9) "9+" else activeFilters.toString())
                }
            }
        },
    ) {
        // enabled = false (rather than a gesture-swallowing overlay) keeps the chip row scrollable
        // and leaves no click action behind for TalkBack or a keyboard to fire.
        AssistChip(
            onClick = onOpenOptions,
            enabled = clickable,
            label = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(browseSortFieldLabel(options.sortField, contentType))
                    if (supportsSortDirection(options.sortField, contentType)) {
                        Icon(
                            if (options.sortAscending) Icons.Filled.KeyboardArrowUp
                            else Icons.Filled.KeyboardArrowDown,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            },
            shape = browseChipShape(),
            colors = browseAssistChipColors(keepLookWhenDisabled = !clickable),
            border = null,
        )
    }
}

/**
 * Localized active-filter chip labels (the original BrowseOptions.activeFilters lived
 * in the data layer with hardcoded Chinese; label resolution moved to the composable
 * call site so labels follow string resources). [contentType] keeps the series-only
 * dimensions (publisher/genre/language/age rating/release year/series status) out of
 * the book chip row and vice versa.
 */
@Composable
fun BrowseOptions.activeFilterLabels(contentType: BrowseContentType): List<ActiveFilter> {
    val context = LocalContext.current
    // LocalConfiguration (not context.resources.configuration) is the configuration-aware ambient:
    // it reflects the app's own locale and recomposes when the configuration changes.
    val displayLocale = LocalConfiguration.current.locales[0]
    val isSeries = contentType == BrowseContentType.Series
    return buildList {
    readStatuses.forEach { (status, state) ->
        when (state) {
            TriState.Include -> add(ActiveFilter(stringResource(status.labelRes), negative = false, kind = "readStatus"))
            TriState.Exclude -> add(ActiveFilter(stringResource(status.labelRes), negative = true, kind = "readStatus"))
            TriState.Off -> Unit
        }
    }
    if (oneshot != TriState.Off) {
        add(ActiveFilter(stringResource(R.string.filter_oneshot), oneshot == TriState.Exclude, kind = "oneshot"))
    }
    // deleted is excluded by default (like the original); only an explicit "include deleted" counts as an active filter
    if (deleted == TriState.Include) {
        add(ActiveFilter(stringResource(R.string.filter_deleted), negative = false, kind = "deleted"))
    }
    if (downloadFilter != BrowseDownloadFilter.All) {
        add(ActiveFilter(stringResource(downloadFilter.labelRes), negative = false, kind = "downloadStatus"))
    }
    if (isSeries) {
        if (complete == TriState.Include) add(ActiveFilter(stringResource(R.string.filter_complete), negative = false, kind = "complete"))
        if (complete == TriState.Exclude) add(ActiveFilter(stringResource(R.string.filter_complete), negative = true, kind = "complete"))
    }
    if (authors.isNotEmpty()) {
        add(ActiveFilter(authors.joinToString(if (authorLogicAnd) " ∧ " else " ∨ "), negative = false, kind = "author"))
    }
    if (tags.isNotEmpty()) {
        add(ActiveFilter(tags.joinToString(if (tagLogicAnd) " ∧ " else " ∨ "), negative = false, kind = "tag"))
    }
    if (notableEntities.isNotEmpty()) {
        add(
            ActiveFilter(
                stringResource(
                    R.string.notable_active_filter,
                    notableEntities.joinToString(
                        if (notableEntitiesAllMatch) " ∧ " else " ∨ ",
                    ) { "${it.kindLabel(context)} · ${it.name}" },
                ),
                negative = false,
                kind = "notable",
            ),
        )
    }
    if (isSeries) {
        if (publishers.isNotEmpty()) add(ActiveFilter(publishers.joinToString(" ∨ "), negative = false, kind = "publisher"))
        if (genres.isNotEmpty()) add(ActiveFilter(genres.joinToString(" ∨ "), negative = false, kind = "genre"))
        if (ageRatings.isNotEmpty()) add(ActiveFilter(ageRatings.joinToString(" ∨ ") { "$it+" }, negative = false, kind = "ageRating"))
        if (languages.isNotEmpty()) {
            add(ActiveFilter(languages.joinToString(" ∨ ") { languageDisplayName(it, displayLocale) }, negative = false, kind = "language"))
        }
        if (releaseYears.isNotEmpty()) add(ActiveFilter(releaseYears.joinToString(" ∨ "), negative = false, kind = "releaseYear"))
        if (seriesStatuses.isNotEmpty()) {
            val symbol = if (seriesStatusAllMatch) " ∧ " else " ∨ "
            // stringResource is a composable call, so the labels are collected in a loop instead of
            // inside joinToString's (non-composable) lambda.
            val statusLabels = mutableListOf<String>()
            seriesStatuses.forEach { statusLabels += stringResource(it.labelRes) }
            add(
                ActiveFilter(
                    statusLabels.joinToString(symbol),
                    negative = false,
                    kind = "seriesStatus",
                ),
            )
        }
        excludedSeriesStatuses.forEach { status ->
            add(ActiveFilter(stringResource(status.labelRes), negative = true, kind = "seriesStatus"))
        }
    }
    }
}

/** Excluded-state chip: error tone (mirrors the original .negative variant). */
@Composable
private fun NegativeFilterChip(label: String, onClick: () -> Unit) {
    FilterChip(
        selected = true,
        onClick = onClick,
        label = { Text(stringResource(R.string.filter_excluded, label)) },
        shape = browseChipShape(),
        border = null,
        colors = androidx.compose.material3.FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.error,
            selectedLabelColor = MaterialTheme.colorScheme.onError,
        ),
    )
}

/**
 * A second, always-visible row of the conditions narrowing the current list. It mirrors the metadata-chip
 * jump's field icon + value treatment; tapping a chip reopens the panel rather than pretending it is a close button.
 */
@Composable
fun ActiveFilterChipsRow(
    options: BrowseOptions,
    contentType: BrowseContentType,
    onOpenOptions: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val filters = options.activeFilterLabels(contentType)
    if (filters.isEmpty()) return
    Row(
        modifier = modifier
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        filters.forEach { filter ->
            if (filter.negative) {
                NegativeFilterChip(label = filter.label, onClick = onOpenOptions)
            } else {
                MetaChip(
                    text = filter.label,
                    icon = activeFilterKindIcon(filter.kind),
                    onClickLabel = stringResource(R.string.browse_filter),
                    onClick = onOpenOptions,
                )
            }
        }
    }
}

private fun activeFilterKindIcon(kind: String): ImageVector = when (kind) {
    "readStatus" -> Icons.Outlined.CheckCircle
    "oneshot" -> Icons.AutoMirrored.Outlined.MenuBook
    "deleted" -> Icons.Outlined.Delete
    "downloadStatus" -> Icons.Outlined.Download
    "complete" -> Icons.Outlined.CheckCircle
    "author" -> Icons.Outlined.Person
    "tag" -> Icons.Outlined.Sell
    "notable" -> Icons.Outlined.Stars
    "publisher" -> Icons.Outlined.Business
    "genre" -> Icons.Outlined.TheaterComedy
    "ageRating" -> Icons.Outlined.StarBorder
    "language" -> Icons.Outlined.Translate
    "releaseYear" -> Icons.Outlined.CalendarMonth
    "seriesStatus" -> Icons.Outlined.Bolt
    else -> Icons.Outlined.Sell
}

/**
 * Filter & sort panel, laid out like the iOS BrowseOptionsSheet/SeriesBrowseOptionsSheet Form:
 * a full-height sheet with rounded section cards (Sort, Read Status, Series Status, Flags,
 * Metadata), trailing state glyphs instead of chip walls, and a fixed Save/Done bar.
 * [contentType] selects which of the two iOS panels this is: the series panel adds 系列状态,
 * 完结 and the publisher/genre/language/age-rating/release-year dimensions and swaps in the
 * series sort vocabulary; the book panel keeps 阅读日期/文件名/页数 and the book dimensions.
 * The suggestion* parameters scope the Referential candidate values (empty lists hide
 * the suggestions).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowseOptionsSheet(
    initialOptions: BrowseOptions,
    onConfirm: (BrowseOptions) -> Unit,
    onDismiss: () -> Unit,
    // Which catalogue the panel edits (mirrors the original's two separate sheets)
    contentType: BrowseContentType = BrowseContentType.Books,
    // Smart lists store conditions only, so the embedded panel hides the Sort card (mirrors showsSort: false)
    showsSort: Boolean = true,
    // Sort vocabulary of this panel: the search tab passes relevance in front of the catalogue's
    // own fields, everything else keeps its type's list. A collection/read list detail panel passes
    // the list's own vocabulary, which carries its sequence only when the list declares one.
    sortFields: List<String> = sortFieldsFor(contentType),
    // Sort Reset lands on: a list detail page resets to the sort it is defined by (title / release
    // date when unordered, its sequence when ordered), not to the first entry of [sortFields].
    defaultSortField: String? = null,
    // Scope of metadata suggestion values (mirrors the original MetadataFilterItemSource; fetched per scope when the sheet opens)
    suggestionLibraryIds: List<String>? = null,
    suggestionSeriesStableId: Int? = null,
    suggestionCollectionStableId: Int? = null,
    suggestionReadListStableId: Int? = null,
    /** Only the seven list types with download-filtered paging offer this section. */
    downloadFilterEnabled: Boolean = false,
) {
    val isSeries = contentType == BrowseContentType.Series
    // The sheet edits a draft: a condition is queried only once the user confirms with Done, so
    // ticking several dimensions does not fire one request per tap, and closing without confirming
    // leaves the list exactly as it was (mirrors the original BrowseFilterSheet).
    // A sort token from the other catalogue (switching Library tabs, an old preset) falls back to
    // the closest equivalent of this type, otherwise the picker would show no selection.
    val initialOptionsForType = remember(initialOptions, contentType, sortFields) {
        initialOptions.copy(
            sortField = normalizeSortField(
                initialOptions.sortField,
                contentType,
                allowRelevance = SortRelevance in sortFields,
                allowListOrder = sortFields.contains(listOrderTokenFor(contentType)),
            ),
        )
    }
    var options by remember(initialOptionsForType) { mutableStateOf(initialOptionsForType) }
    val onOptionsChange: (BrowseOptions) -> Unit = { updated -> options = updated }
    val browseSuggestions = rememberBrowseFilterSuggestions(
        libraryIds = suggestionLibraryIds,
        seriesStableId = suggestionSeriesStableId,
        collectionStableId = suggestionCollectionStableId,
        readListStableId = suggestionReadListStableId,
    )
    val authorSuggestions = browseSuggestions.authors
    val tagSuggestions = browseSuggestions.tags
    val publisherSuggestions = browseSuggestions.publishers
    val genreSuggestions = browseSuggestions.genres
    val ageRatingSuggestions = browseSuggestions.ageRatings
    val languageSuggestions = browseSuggestions.languages
    val releaseYearSuggestions = browseSuggestions.releaseYears
    val notableEntitySuggestions = browseSuggestions.notableEntities
    var showSaveDialog by remember { mutableStateOf(false) }
    // Currently open full multi-select metadata dimension (mirrors the original MetadataMultiSelectLoader navigation page)
    var pickerDimId by remember { mutableStateOf<String?>(null) }
    val browsePresets = rememberBrowseFilterPresets()
    // Presets of this catalogue, offered right here: the panel is the one place every list opens,
    // so the saved set is usable without hopping to a detail page that happens to carry a preset
    // chip for this content type.
    val presetsForType = browsePresets.presets.filter { it.contentType == contentType }
    val context = LocalContext.current
    val downloadStatusCases = if (isSeries) {
        BrowseDownloadFilter.entries
    } else {
        listOf(BrowseDownloadFilter.All, BrowseDownloadFilter.Downloaded, BrowseDownloadFilter.NotDownloaded)
    }
    val downloadStatusOptions = mutableListOf<Pair<BrowseDownloadFilter, String>>()
    downloadStatusCases.forEach { filter ->
        downloadStatusOptions += filter to stringResource(filter.labelRes)
    }
    // Follow the app's own locale (per-app language), not just the system default; LocalConfiguration
    // is the configuration-aware ambient (LocalContext's resources copy is not).
    val displayLocale = LocalConfiguration.current.locales[0]
    // Row order mirrors the iOS MetadataFilterSection: publisher, authors, genres, tags,
    // notable entities, languages, age ratings and release years.
    val metadataDimensions = mutableListOf<MetaDimension>()
    if (isSeries) {
        metadataDimensions += MetaDimension(
            stringResource(R.string.filter_publisher),
            options.publishers,
            null,
            "publishers",
        )
    }
    metadataDimensions += MetaDimension(
        stringResource(R.string.common_author),
        options.authors,
        if (options.authorLogicAnd) "∧" else "∨",
        "authors",
    )
    if (isSeries) {
        metadataDimensions += MetaDimension(
            stringResource(R.string.filter_genre),
            options.genres,
            null,
            "genres",
        )
    }
    metadataDimensions += MetaDimension(
        stringResource(R.string.common_tag),
        options.tags,
        if (options.tagLogicAnd) "∧" else "∨",
        "tags",
    )
    metadataDimensions += MetaDimension(
        stringResource(R.string.filter_notable_entities),
        options.notableEntities.map { "${it.kindLabel(context)} · ${it.name}" },
        if (options.notableEntitiesAllMatch) "∧" else "∨",
        "notableEntities",
    )
    if (isSeries) {
        metadataDimensions += MetaDimension(
            stringResource(R.string.filter_language),
            options.languages.map { languageDisplayName(it, displayLocale) },
            null,
            "languages",
        )
        metadataDimensions += MetaDimension(
            stringResource(R.string.filter_age_rating),
            options.ageRatings.map { "$it+" },
            null,
            "ageRatings",
        )
        metadataDimensions += MetaDimension(
            stringResource(R.string.filter_release_year),
            options.releaseYears,
            null,
            "releaseYears",
        )
    }

    AppModalDialog(onDismissRequest = onDismiss, fullHeight = true) {
        Column(modifier = Modifier.padding(bottom = 20.dp)) {
            // Fixed header: title + reset + close (mirrors the iOS sheet navigation bar)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.filter_title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
                // Reset clears every dimension of the panel, the order included: conditions go back to
                // their defaults and the sort returns to the first entry of this panel's own vocabulary
                // (relevance on the search tab, the type's default field in the catalogues). Keeping the
                // old sort left a panel that said "nothing is filtering" while still ordering by a field
                // the user had picked earlier.
                AppTextAction(
                    text = stringResource(R.string.common_reset),
                    onClick = {
                        onOptionsChange(resetOptionsFor(contentType, sortFields, defaultSortField))
                    },
                    destructive = true,
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.common_close))
                }
            }

            // iOS Form body: one rounded card per dimension group, with the group label above it.
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 8.dp),
            ) {
                if (presetsForType.isNotEmpty()) {
                    item {
                        FilterSection(stringResource(R.string.filter_presets)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(horizontal = 12.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                presetsForType.forEach { preset ->
                                    AssistChip(
                                        onClick = {
                                            onOptionsChange(preset.appliedTo(contentType, sortFields))
                                        },
                                        label = { Text(preset.name) },
                                        trailingIcon = {
                                            Icon(
                                                Icons.Filled.Close,
                                                contentDescription = stringResource(R.string.filter_delete_preset),
                                                // The chip applies; only this glyph deletes
                                                modifier = Modifier
                                                    .size(18.dp)
                                                    .clickable { browsePresets.delete(preset.name, contentType) },
                                            )
                                        },
                                        shape = browseChipShape(),
                                        // The card under them is surfaceContainerHighest; the chip
                                        // takes the dialog surface so the two do not merge
                                        colors = browseAssistChipColors(
                                            containerColor = MaterialTheme.colorScheme.surface,
                                        ),
                                        border = null,
                                    )
                                }
                            }
                        }
                    }
                }
                if (showsSort) {
                    item {
                        FilterSection(stringResource(R.string.filter_sort)) {
                            SortFieldRow(
                                fields = sortFields,
                                selectedField = options.sortField,
                                labelOf = { field -> browseSortFieldLabel(field, contentType) },
                                onSelect = { field -> onOptionsChange(options.copy(sortField = field)) },
                            )
                            // 随机 is an unordered shuffle: no direction row (mirrors supportsDirection)
                            if (supportsSortDirection(options.sortField, contentType)) {
                                FilterRowDivider()
                                SortDirectionRow(
                                    ascending = options.sortAscending,
                                    onChange = { ascending -> onOptionsChange(options.copy(sortAscending = ascending)) },
                                )
                            }
                        }
                    }
                }

                item {
                    FilterSection(stringResource(R.string.filter_read_status)) {
                        ReadStatus.entries.forEachIndexed { index, status ->
                            if (index > 0) FilterRowDivider()
                            FilterTriStateRow(
                                label = stringResource(status.labelRes),
                                state = options.readStatuses[status] ?: TriState.Off,
                                onCycle = {
                                    // Mirrors the original applyReadStatusToggle: includes are mutually exclusive, excludes may coexist with includes
                                    onOptionsChange(
                                        options.copy(
                                            readStatuses = options.readStatuses.applyReadStatusToggle(
                                                status,
                                                (options.readStatuses[status] ?: TriState.Off).next,
                                            ),
                                        ),
                                    )
                                },
                            )
                        }
                    }
                }

                if (downloadFilterEnabled) {
                    item {
                        FilterSection(stringResource(R.string.filter_download_status)) {
                            AppDropdownField(
                                selectedLabel = stringResource(options.downloadFilter.labelRes),
                                options = downloadStatusOptions,
                                onSelect = { filter -> onOptionsChange(options.copy(downloadFilter = filter)) },
                            )
                        }
                    }
                }

                if (isSeries) {
                    item {
                        FilterSection(stringResource(R.string.filter_series_status)) {
                            // ∧/∨ across the included statuses (mirrors the iOS seriesStatusLogic
                            // All/Any segmented picker above the status rows)
                            SingleChoiceSegmentedButtonRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                            ) {
                                SegmentedButton(
                                    selected = options.seriesStatusAllMatch,
                                    onClick = { onOptionsChange(options.copy(seriesStatusAllMatch = true)) },
                                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                                ) { Text(stringResource(R.string.filter_match_all)) }
                                SegmentedButton(
                                    selected = !options.seriesStatusAllMatch,
                                    onClick = { onOptionsChange(options.copy(seriesStatusAllMatch = false)) },
                                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                                ) { Text(stringResource(R.string.filter_match_any)) }
                            }
                            // Each status cycles off → 包含 → 排除 → off (mirrors cycleSeriesStatus)
                            SeriesStatus.entries.forEach { status ->
                                FilterRowDivider()
                                FilterTriStateRow(
                                    label = stringResource(status.labelRes),
                                    state = when {
                                        status in options.seriesStatuses -> TriState.Include
                                        status in options.excludedSeriesStatuses -> TriState.Exclude
                                        else -> TriState.Off
                                    },
                                    onCycle = { onOptionsChange(options.cycleSeriesStatus(status)) },
                                )
                            }
                        }
                    }
                }

                item {
                    FilterSection(stringResource(R.string.filter_flags)) {
                        // 完结 only exists on the series panel (mirrors SeriesBrowseOptions.completeFilter)
                        if (isSeries) {
                            FilterTriStateRow(
                                label = stringResource(R.string.filter_complete),
                                state = options.complete,
                                onCycle = { onOptionsChange(options.copy(complete = options.complete.next)) },
                            )
                            FilterRowDivider()
                        }
                        FilterTriStateRow(
                            label = stringResource(R.string.filter_oneshot),
                            state = options.oneshot,
                            onCycle = { onOptionsChange(options.copy(oneshot = options.oneshot.next)) },
                        )
                        FilterRowDivider()
                        FilterTriStateRow(
                            label = stringResource(R.string.filter_deleted),
                            state = options.deleted,
                            onCycle = { onOptionsChange(options.copy(deleted = options.deleted.next)) },
                        )
                    }
                }

                item {
                    FilterSection(stringResource(R.string.filter_metadata)) {
                        metadataDimensions.forEachIndexed { index, dimension ->
                            if (index > 0) FilterRowDivider()
                            MetaFilterRow(
                                title = dimension.title,
                                values = dimension.values,
                                logicSymbol = dimension.logicSymbol,
                                onClick = { pickerDimId = dimension.id },
                            )
                        }
                    }
                }

                item { Spacer(Modifier.height(8.dp)) }
            }

            HorizontalDivider()
            // Fixed bottom button bar (mirrors the original controls: Save Filter + Done)
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            ) {
                AppSecondaryButton(
                    text = stringResource(R.string.filter_save_preset),
                    onClick = { showSaveDialog = true },
                    modifier = Modifier.weight(1f),
                )
                AppPrimaryButton(
                    text = stringResource(R.string.common_done),
                    onClick = { onConfirm(options); onDismiss() },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }

    if (showSaveDialog) {
        SaveFilterDialog(
            onDismiss = { showSaveDialog = false },
            onSave = { name ->
                showSaveDialog = false
                browsePresets.save(name, contentType, options)
            },
        )
    }

    // Full multi-select metadata page (overlays the filter panel; selections write back to options live)
    pickerDimId?.let { id ->
        // The notable-entities dimension uses filterKey (kind␟name) as the value key internally; the display layer renders "kindLabel · name"
        val isNotableEntities = id == "notableEntities"
        MetadataPickerSheet(
            title = when (id) {
                "authors" -> stringResource(R.string.common_author)
                "tags" -> stringResource(R.string.common_tag)
                "publishers" -> stringResource(R.string.filter_publisher)
                "genres" -> stringResource(R.string.filter_genre)
                "ageRatings" -> stringResource(R.string.filter_age_rating)
                "languages" -> stringResource(R.string.filter_language)
                "notableEntities" -> stringResource(R.string.filter_notable_entities)
                else -> stringResource(R.string.filter_release_year)
            },
            allItems = when (id) {
                "authors" -> authorSuggestions
                "tags" -> tagSuggestions
                "publishers" -> publisherSuggestions
                "genres" -> genreSuggestions
                "ageRatings" -> ageRatingSuggestions
                "languages" -> languageSuggestions
                "notableEntities" -> notableEntitySuggestions.map { it.filterKey }
                else -> releaseYearSuggestions
            },
            selected = when (id) {
                "authors" -> options.authors
                "tags" -> options.tags
                "publishers" -> options.publishers
                "genres" -> options.genres
                "ageRatings" -> options.ageRatings
                "languages" -> options.languages
                "notableEntities" -> options.notableEntities.map { it.filterKey }
                else -> options.releaseYears
            },
            onSelectedChange = { next ->
                onOptionsChange(
                    when (id) {
                        "authors" -> options.copy(authors = next)
                        "tags" -> options.copy(tags = next)
                        "publishers" -> options.copy(publishers = next)
                        "genres" -> options.copy(genres = next)
                        "ageRatings" -> options.copy(ageRatings = next)
                        "languages" -> options.copy(languages = next)
                        "notableEntities" -> options.copy(
                            notableEntities = next.mapNotNull { notableEntityFromFilterKey(it) },
                        )
                        else -> options.copy(releaseYears = next)
                    },
                )
            },
            logicAnd = when (id) {
                "authors" -> options.authorLogicAnd
                "tags" -> options.tagLogicAnd
                "notableEntities" -> options.notableEntitiesAllMatch
                else -> null
            },
            onToggleLogic = when (id) {
                "authors" -> {
                    { onOptionsChange(options.copy(authorLogicAnd = !options.authorLogicAnd)) }
                }
                "tags" -> {
                    { onOptionsChange(options.copy(tagLogicAnd = !options.tagLogicAnd)) }
                }
                "notableEntities" -> {
                    {
                        onOptionsChange(
                            options.copy(notableEntitiesAllMatch = !options.notableEntitiesAllMatch),
                        )
                    }
                }
                else -> null
            },
            displayLabel = when {
                isNotableEntities -> { key ->
                    notableEntityFromFilterKey(key)
                        ?.let { "${it.kindLabel(context)} · ${it.name}" }
                        ?: key
                }
                id == "ageRatings" -> { value -> "$value+" }
                id == "languages" -> { value -> languageDisplayName(value, displayLocale) }
                else -> null
            },
            onDismiss = { pickerDimId = null },
        )
    }
}

/** One labeled group of rows: the iOS inset-grouped Form section on the modal's surface. */
@Composable
private fun FilterSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        Column(modifier = Modifier.fillMaxWidth()) {
            MiuixText(
                text = title,
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(start = 4.dp, top = 16.dp, bottom = 8.dp),
            )
            Card(modifier = Modifier.fillMaxWidth(), content = content)
        }
        return
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, top = 16.dp, bottom = 8.dp),
        )
        Surface(
            shape = RoundedCornerShape(16.dp),
            // One step above the dialog surface (surfaceContainerHigh), otherwise the card
            // would vanish into it.
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(content = content)
        }
    }
}

/** Inset separator between the rows of a [FilterSection] (iOS keeps the left text gutter). */
@Composable
private fun FilterRowDivider() {
    if (LocalAppUiStyle.current == AppUiStyle.Miuix) return
    HorizontalDivider(
        modifier = Modifier.padding(start = 16.dp),
        thickness = 1.dp,
        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f),
    )
}

/** Sort-field menu row (iOS Form menu Picker): label left, current value + chevron right. */
@Composable
private fun SortFieldRow(
    fields: List<String>,
    selectedField: String,
    labelOf: @Composable (String) -> String,
    onSelect: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { expanded = true }
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .heightIn(min = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.filter_sort_by),
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        // Anchored to the trailing value so the menu drops from the control, like the iOS picker.
        Box {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = labelOf(selectedField),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(
                    Icons.Filled.KeyboardArrowDown,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            KmDropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                modifier = Modifier.widthIn(min = 200.dp),
            ) {
                fields.forEach { field ->
                    DropdownMenuItem(
                        text = { Text(labelOf(field)) },
                        onClick = {
                            expanded = false
                            onSelect(field)
                        },
                        trailingIcon = {
                            if (field == selectedField) {
                                Icon(
                                    Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        },
                    )
                }
            }
        }
    }
}

/** Direction picker (iOS segmented Picker): arrows + Ascending/Descending across the row. */
@Composable
private fun SortDirectionRow(ascending: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            SegmentedButton(
                selected = ascending,
                onClick = { onChange(true) },
                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                icon = {
                    Icon(
                        Icons.Filled.ArrowUpward,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
            ) { Text(stringResource(R.string.filter_ascending)) }
            SegmentedButton(
                selected = !ascending,
                onClick = { onChange(false) },
                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                icon = {
                    Icon(
                        Icons.Filled.ArrowDownward,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
            ) { Text(stringResource(R.string.filter_descending)) }
        }
    }
}

/** Tri-state row: tapping cycles off → include → exclude; the trailing glyph carries the state (iOS). */
@Composable
private fun FilterTriStateRow(label: String, state: TriState, onCycle: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onCycle)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .heightIn(min = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        FilterStateIcon(state)
    }
}

/** Multi-select row (series status): a check confirms the value, an empty circle leaves it off. */
@Composable
private fun FilterSelectionRow(label: String, selected: Boolean, onToggle: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .heightIn(min = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        FilterStateIcon(if (selected) TriState.Include else TriState.Off)
    }
}

/** Include/exclude/off glyph (mirrors iOS TriStateSelectionIcon). */
@Composable
private fun FilterStateIcon(state: TriState) {
    Icon(
        imageVector = when (state) {
            TriState.Off -> Icons.Outlined.RadioButtonUnchecked
            TriState.Include -> Icons.Filled.CheckCircle
            TriState.Exclude -> Icons.Filled.Cancel
        },
        contentDescription = when (state) {
            TriState.Off -> stringResource(R.string.common_off)
            TriState.Include -> stringResource(R.string.filter_include)
            TriState.Exclude -> stringResource(R.string.filter_exclude)
        },
        tint = when (state) {
            TriState.Off -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
            TriState.Include -> if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
                MiuixTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurface
            }
            TriState.Exclude -> MaterialTheme.colorScheme.error
        },
        modifier = Modifier.size(22.dp),
    )
}

/** Metadata dimension row: title + selected summary (∧/∨ joined, single line) + chevron; opens the multi-select page. */
@Composable
private fun MetaFilterRow(
    title: String,
    values: List<String>,
    logicSymbol: String?,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .heightIn(min = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.width(12.dp))
        if (values.isNotEmpty()) {
            Text(
                text = values.joinToString(" ${logicSymbol ?: "∨"} "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(4.dp))
        } else {
            Spacer(Modifier.weight(1f))
        }
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** One metadata row of the filter panel and the picker page it opens. */
private data class MetaDimension(
    val title: String,
    val values: List<String>,
    val logicSymbol: String?,
    val id: String,
)

/**
 * Full multi-select metadata page (mirrors the original MetadataMultiSelectLoader/MultiSelectList):
 * fixed header (reset + title + close) + logic toggle (∧ all / ∨ any, optional) + search field + full candidate list (check marks).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MetadataPickerSheet(
    title: String,
    allItems: List<String>,
    selected: List<String>,
    onSelectedChange: (List<String>) -> Unit,
    logicAnd: Boolean?,
    onToggleLogic: (() -> Unit)?,
    // Value key → display text (age ratings "+", language names, and kind␟name as "kindLabel · name")
    displayLabel: ((String) -> String)? = null,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val miuix = LocalAppUiStyle.current == AppUiStyle.Miuix
    // A metadata dimension can run long; fill the dialog like the iOS pushed page instead of capping it at a square.
    AppModalDialog(onDismissRequest = onDismiss, fullHeight = true) {
        Column(modifier = Modifier.padding(bottom = 20.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppTextAction(
                    text = stringResource(R.string.common_reset),
                    onClick = { onSelectedChange(emptyList()) },
                    enabled = selected.isNotEmpty(),
                )
                Text(
                    title,
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.common_close))
                }
            }
            if (logicAnd != null && onToggleLogic != null) {
                if (miuix) {
                    AppTabBar(
                        labels = listOf(
                            stringResource(R.string.filter_match_all),
                            stringResource(R.string.filter_match_any),
                        ),
                        selectedIndex = if (logicAnd) 0 else 1,
                        onSelect = { index -> if ((index == 0) != logicAnd) onToggleLogic() },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                    )
                } else {
                    // iOS segmented logic picker (All / Any) instead of two loose chips.
                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 4.dp),
                    ) {
                        SegmentedButton(
                            selected = logicAnd,
                            onClick = { if (!logicAnd) onToggleLogic() },
                            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                        ) { Text(stringResource(R.string.filter_match_all)) }
                        SegmentedButton(
                            selected = !logicAnd,
                            onClick = { if (logicAnd) onToggleLogic() },
                            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                        ) { Text(stringResource(R.string.filter_match_any)) }
                    }
                }
            }
            AppFormTextField(
                value = query,
                onValueChange = { query = it },
                label = "",
                placeholder = stringResource(R.string.filter_search_hint),
                leadingIcon = {
                    Icon(
                        Icons.Filled.Search,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
            )
            val shown = if (query.isBlank()) {
                allItems
            } else {
                allItems.filter {
                    (displayLabel?.invoke(it) ?: it).contains(query.trim(), ignoreCase = true)
                }
            }
            if (shown.isEmpty()) {
                Text(
                    if (allItems.isEmpty()) stringResource(R.string.filter_no_values) else stringResource(R.string.filter_no_matches),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(20.dp),
                )
            } else {
                // Grouped list card, matching the form cards of the filter panel and the iOS grouped List.
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = if (miuix) {
                        MiuixTheme.colorScheme.background
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                ) {
                    LazyColumn(modifier = Modifier.fillMaxWidth()) {
                        itemsIndexed(shown, key = { _, item -> item }) { index, item ->
                            if (index > 0) FilterRowDivider()
                            val isSelected = item in selected
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(
                                        if (miuix && isSelected) {
                                            MiuixTheme.colorScheme.secondaryContainer
                                        } else {
                                            Color.Transparent
                                        },
                                    )
                                    .clickable {
                                        onSelectedChange(
                                            if (isSelected) selected - item else selected + item,
                                        )
                                    }
                                    .padding(horizontal = 16.dp, vertical = 12.dp)
                                    .heightIn(min = 24.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (miuix) {
                                    MiuixText(
                                        displayLabel?.invoke(item) ?: item,
                                        style = MiuixTheme.textStyles.body1,
                                        color = if (isSelected) {
                                            MiuixTheme.colorScheme.primary
                                        } else {
                                            MiuixTheme.colorScheme.onSurface
                                        },
                                        modifier = Modifier.weight(1f),
                                    )
                                } else {
                                    Text(
                                        displayLabel?.invoke(item) ?: item,
                                        style = MaterialTheme.typography.bodyLarge,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                if (isSelected) {
                                    Icon(
                                        Icons.Filled.CheckCircle,
                                        contentDescription = stringResource(R.string.filter_selected),
                                        tint = if (miuix) {
                                            MiuixTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Save as preset (mirrors SaveFilterSheet). */
@Composable
private fun SaveFilterDialog(onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        AppModalDialog(onDismissRequest = onDismiss) {
            Column(modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 20.dp)) {
                Text(
                    stringResource(R.string.filter_save_dialog_title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(bottom = 12.dp),
                )
                AppFormTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = stringResource(R.string.filter_preset_name),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AppSecondaryButton(
                        text = stringResource(R.string.common_cancel),
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                    )
                    AppPrimaryButton(
                        text = stringResource(R.string.common_save),
                        onClick = { onSave(name) },
                        enabled = name.isNotBlank(),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.filter_save_dialog_title)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.filter_preset_name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(name) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.common_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}

/** Mutual-exclusion rule (mirrors KMReader.applyReadStatusToggle): Include is exclusive, Exclude can coexist. */
private fun Map<ReadStatus, TriState>.applyReadStatusToggle(
    status: ReadStatus,
    next: TriState,
): Map<ReadStatus, TriState> {
    val result = this.toMutableMap()
    result[status] = next
    if (next == TriState.Include) {
        ReadStatus.entries.forEach { other ->
            if (other != status && result[other] == TriState.Include) {
                result[other] = TriState.Off
            }
        }
    }
    return result
}

/**
 * Cycle one series status through off → 包含 → 排除 → off (mirrors cycleSeriesStatus of the
 * original): an included status moves to the excluded list and vice versa, so a status can
 * never sit in both lists.
 */
private fun BrowseOptions.cycleSeriesStatus(status: SeriesStatus): BrowseOptions {
    val included = status in seriesStatuses
    val excluded = status in excludedSeriesStatuses
    return when {
        !included && !excluded -> copy(seriesStatuses = seriesStatuses + status)
        included -> copy(
            seriesStatuses = seriesStatuses - status,
            excludedSeriesStatuses = excludedSeriesStatuses + status,
        )
        else -> copy(excludedSeriesStatuses = excludedSeriesStatuses - status)
    }
}
