package com.kmworks.kmreader.ui.reader

import top.yukonga.miuix.kmp.blur.LayerBackdrop
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import com.kmworks.kmreader.ui.components.AppModalDialog
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.annotation.StringRes
import coil3.ImageLoader
import coil3.compose.SubcomposeAsyncImage
import coil3.request.ImageRequest
import coil3.size.Scale
import com.kmworks.kmreader.R
import com.kmworks.kmreader.ui.components.KmDropdownMenu
import com.kmworks.kmreader.ui.components.AppMenuItem
import com.kmworks.kmreader.ui.components.AppPrimaryButton
import com.kmworks.kmreader.ui.components.AppSecondaryButton
import com.kmworks.kmreader.ui.components.AppSlider
import com.kmworks.kmreader.ui.components.AppSwitch
import com.kmworks.kmreader.ui.theme.AppUiStyle
import com.kmworks.kmreader.ui.theme.LocalAppUiStyle
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon as MiuixIcon
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowDialog
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** Reading direction (mirrors the original ReadingDirection: ltr/rtl/vertical/webtoon). */
enum class ReadingDirection(@StringRes val labelRes: Int) {
    Ltr(R.string.reader_direction_ltr), Rtl(R.string.reader_direction_rtl), Vertical(R.string.reader_direction_vertical), Webtoon(R.string.reader_direction_webtoon);

    val next: ReadingDirection get() = entries[(ordinal + 1) % entries.size]
}

/**
 * Wide-page (spread) handling, mirroring the original SplitWidePageMode (Models/SplitWidePageMode.swift),
 * minus its `scroll` mode: none = no split / auto = automatic / ltr·rtl = split into two halves by
 * direction. Whole-spread panning was removed because it never rendered reliably on Android.
 */
enum class SplitWidePageMode(@StringRes val labelRes: Int, @StringRes val hintRes: Int) {
    None(R.string.reader_split_none, R.string.reader_split_hint_none),
    Auto(R.string.reader_split_auto, R.string.reader_split_hint_auto),
    Ltr(R.string.reader_split_ltr, R.string.reader_split_hint_ltr),
    Rtl(R.string.reader_split_rtl, R.string.reader_split_hint_rtl);

    val isEnabled: Boolean get() = this != None
    val next: SplitWidePageMode get() = entries[(ordinal + 1) % entries.size]

    /**
     * Reading direction the halves follow (mirrors the original `effectiveReadingDirection`): ltr/rtl
     * override the reader direction, every other mode follows it.
     */
    fun effectiveReadingDirection(readingDirection: ReadingDirection): ReadingDirection = when (this) {
        None, Auto -> readingDirection
        Ltr -> ReadingDirection.Ltr
        Rtl -> ReadingDirection.Rtl
    }
}

/** Page layout (mirrors the original PageLayout: single/auto/dual-forced; dual pages only take effect in landscape, gated by the reader based on screen orientation). */
enum class PageLayout(@StringRes val labelRes: Int) {
    Single(R.string.reader_page_layout_single),
    Auto(R.string.reader_page_layout_auto),
    Dual(R.string.reader_page_layout_dual);

    val next: PageLayout get() = entries[(ordinal + 1) % entries.size]
}

/** Solo action in the menu's "Current Page" section (mirrors the original ReaderPageSoloActions; null = current page cannot be solo). */
data class SoloMenuAction(
    val isSolo: Boolean,
    val displayPage: Int,
    val onToggle: () -> Unit,
)

/** Menu value picker dialog (mirrors the submenu semantics of the iOS menu picker). */
private enum class ReaderMenuPicker { Direction, Layout, Split, Rotation }

/**
 * Reader top-bar "More" menu (mirrors DivinaControlsOverlayView+Menu):
 * Current Reading Options (direction/layout/split wide pages/rotation, opening option dialogs like iOS picker submenus) →
 * Reader Settings → Current Page (share/solo) → Navigation (TOC / Go to Page / Book Navigation).
 * TOC is gated by `hasTOC` (non-empty tableOfContents, mirrors DivinaControlsOverlayView+Menu) and
 * Book Navigation by the presence of previous/next books (mirrors `previousBook != nil || nextBook != nil`).
 */
@Composable
fun ReaderOptionsMenu(
    expanded: Boolean,
    direction: ReadingDirection,
    pageLayout: PageLayout,
    splitWideMode: SplitWidePageMode,
    rotationDegrees: Int,
    soloAction: SoloMenuAction?,
    soloCoverPage: Boolean,
    /** The direction remembered for this book or its series (null = the settings/metadata chain decides). */
    directionOverride: ReadingDirection?,
    /** True when [directionOverride] came from this book's own exception (the "only for this book" switch). */
    directionIsBookOnly: Boolean,
    /** Choosing a direction writes the whole series unless this is true (then just this book). */
    onDirectionBookOnlyChange: (Boolean) -> Unit,
    /** null = "Follow default": forgets the remembered choice for this book and its series. */
    onDirectionChange: (ReadingDirection?) -> Unit,
    /** The wide-page split remembered for this book or its series (null = the reader defaults decide). */
    splitWideOverride: SplitWidePageMode?,
    /** True when [splitWideOverride] came from this book's own exception. */
    splitWideIsBookOnly: Boolean,
    /** Choosing a split mode writes the whole series unless this is true (then just this book). */
    onSplitWideBookOnlyChange: (Boolean) -> Unit,
    /** null = "Follow default": forgets the remembered split mode for this book and its series. */
    onSplitWideModeChange: (SplitWidePageMode?) -> Unit,
    onPageLayoutChange: (PageLayout) -> Unit,
    onToggleSoloCover: () -> Unit,
    onRotationChange: (Int) -> Unit,
    onOpenSettings: () -> Unit,
    onSharePage: () -> Unit,
    onOpenPageJump: () -> Unit,
    /** Opens the in-book table of contents; null hides the entry (mirrors the iOS `hasTOC` gate). */
    onOpenToc: (() -> Unit)? = null,
    /** Opens series/read-list Book Navigation; null when there is no sibling book (mirrors iOS gate). */
    onOpenBookNavigation: (() -> Unit)? = null,
    /** Opens the previous book; null when there is none (the entry is hidden, mirroring canOpenPreviousBook). */
    onOpenPreviousBook: (() -> Unit)? = null,
    /** Opens the next book; null when there is none (the entry is hidden, mirroring canOpenNextBook). */
    onOpenNextBook: (() -> Unit)? = null,
    /** Effective automatic state for THIS book (global policy or per-book override), for the toggle. */
    translationEnabled: Boolean = false,
    /** Force-enable/disable translation for this book only (iOS menu "Translate"). */
    onTranslationToggle: (Boolean) -> Unit = {},
    onDismiss: () -> Unit,
) {
    var picker by remember { mutableStateOf<ReaderMenuPicker?>(null) }
    KmDropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        // Fixed width: value rows (label + current value + chevron) need breathing room; content-sized width would feel cramped
        modifier = Modifier.width(280.dp),
    ) {
        // The book detail entry lives in the top-bar title (mirrors the iOS reader title button); not repeated in the menu
        // Current Reading Options (webtoon mode keeps only the reading direction, mirroring the original gating)
        MenuSectionHeader(stringResource(R.string.reader_menu_current_options))
        MenuValueItem(
            label = stringResource(R.string.reader_menu_direction),
            value = stringResource(direction.labelRes),
        ) {
            onDismiss()
            picker = ReaderMenuPicker.Direction
        }
        if (direction != ReadingDirection.Webtoon) {
            MenuValueItem(
                label = stringResource(R.string.reader_menu_page_layout),
                value = stringResource(pageLayout.labelRes),
            ) {
                onDismiss()
                picker = ReaderMenuPicker.Layout
            }
            // Solo cover page (mirrors the original Solo Cover Page: only available for auto/dual layouts and non-vertical scrolling)
            if (direction != ReadingDirection.Vertical && pageLayout != PageLayout.Single) {
                AppMenuItem(
                    text = stringResource(R.string.reader_menu_solo_cover),
                    onClick = {
                        onDismiss()
                        onToggleSoloCover()
                    },
                    trailingIcon = if (soloCoverPage) {
                        { Icon(Icons.Filled.Check, contentDescription = null) }
                    } else {
                        null
                    },
                )
            }
            MenuValueItem(
                label = stringResource(R.string.reader_menu_split_wide),
                value = stringResource(splitWideMode.labelRes),
            ) {
                onDismiss()
                picker = ReaderMenuPicker.Split
            }
            MenuValueItem(
                label = stringResource(R.string.reader_menu_rotation),
                value = if (rotationDegrees == 0) stringResource(R.string.common_none) else "$rotationDegrees°",
            ) {
                onDismiss()
                picker = ReaderMenuPicker.Rotation
            }
        }
        // Translate this book (iOS menu "Translate"): force on/off for the current book only.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.manga_translation_reader_toggle),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    text = stringResource(R.string.manga_translation_reader_toggle_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            AppSwitch(checked = translationEnabled, onCheckedChange = onTranslationToggle)
        }
        HorizontalDivider()
        AppMenuItem(
            text = stringResource(R.string.reader_settings_title),
            onClick = {
                onDismiss()
                onOpenSettings()
            },
        )
        HorizontalDivider()
        // Current Page (mirrors the original: share + solo toggle for single pages in dual-page display)
        MenuSectionHeader(stringResource(R.string.reader_menu_current_page))
        AppMenuItem(
            text = stringResource(R.string.reader_share_page),
            leadingIcon = { Icon(Icons.Filled.Share, contentDescription = null) },
            onClick = {
                onDismiss()
                onSharePage()
            },
        )
        if (soloAction != null) {
            AppMenuItem(
                text = if (soloAction.isSolo) {
                    stringResource(R.string.reader_cancel_solo)
                } else {
                    stringResource(R.string.reader_show_page_solo, soloAction.displayPage)
                },
                onClick = {
                    onDismiss()
                    soloAction.onToggle()
                },
            )
        }
        // Adjacent book navigation (mirrors canOpenPreviousBook/canOpenNextBook: an entry only exists
        // when the sibling lookup found that book, and the shared divider appears for either one)
        val openPreviousBook = onOpenPreviousBook
        val openNextBook = onOpenNextBook
        if (openPreviousBook != null || openNextBook != null) {
            HorizontalDivider()
        }
        if (openPreviousBook != null) {
            AppMenuItem(
                text = stringResource(R.string.reader_menu_previous_book),
                onClick = {
                    onDismiss()
                    openPreviousBook()
                },
            )
        }
        if (openNextBook != null) {
            AppMenuItem(
                text = stringResource(R.string.reader_menu_next_book),
                onClick = {
                    onDismiss()
                    openNextBook()
                },
            )
        }
        HorizontalDivider()
        MenuSectionHeader(stringResource(R.string.reader_menu_page_nav))
        onOpenToc?.let { openToc ->
            AppMenuItem(
                text = stringResource(R.string.reader_table_of_contents),
                leadingIcon = { Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null) },
                onClick = {
                    onDismiss()
                    openToc()
                },
            )
        }
        AppMenuItem(
            text = stringResource(R.string.reader_jump_to_page),
            leadingIcon = { Icon(Icons.Filled.Bookmark, contentDescription = null) },
            onClick = {
                onDismiss()
                onOpenPageJump()
            },
        )
        onOpenBookNavigation?.let { openBookNavigation ->
            AppMenuItem(
                text = stringResource(R.string.reader_book_navigation),
                leadingIcon = { Icon(Icons.Filled.FormatListNumbered, contentDescription = null) },
                onClick = {
                    onDismiss()
                    openBookNavigation()
                },
            )
        }
    }

    // Option dialogs (mirror iOS picker submenus: all options + checkmark on the current value)
    when (picker) {
        ReaderMenuPicker.Direction -> {
            val labels = ReadingDirection.entries.associateWith { stringResource(it.labelRes) }
            // The direction is the one remembered option: a pick writes the whole series by default (so
            // continuing to the next volume keeps it), or only this book when the switch is on.
            // "Follow default" forgets both levels and falls back to the settings/metadata chain.
            val followDefault = stringResource(R.string.reader_menu_direction_follow_default)
            OptionPickerDialog(
                title = stringResource(R.string.reader_menu_direction),
                options = listOf(followDefault) + labels.values,
                selected = directionOverride?.let { labels[it] } ?: followDefault,
                hints = mapOf(followDefault to stringResource(R.string.reader_menu_direction_follow_default_hint)),
                onSelect = { label ->
                    if (label == followDefault) {
                        onDirectionChange(null)
                    } else {
                        labels.entries.firstOrNull { it.value == label }?.key?.let(onDirectionChange)
                    }
                    picker = null
                },
                onDismiss = { picker = null },
                footer = {
                    ScopeRow(
                        label = stringResource(R.string.reader_menu_direction_book_only),
                        hint = stringResource(R.string.reader_menu_direction_book_only_hint),
                        bookOnly = directionIsBookOnly,
                        onBookOnlyChange = onDirectionBookOnlyChange,
                    )
                },
            )
        }
        ReaderMenuPicker.Layout -> {
            val labels = PageLayout.entries.associateWith { stringResource(it.labelRes) }
            OptionPickerDialog(
                title = stringResource(R.string.reader_menu_page_layout),
                options = labels.values.toList(),
                selected = labels[pageLayout].orEmpty(),
                onSelect = { label ->
                    labels.entries.firstOrNull { it.value == label }?.key?.let(onPageLayoutChange)
                    picker = null
                },
                onDismiss = { picker = null },
            )
        }
        ReaderMenuPicker.Split -> {
            val labels = SplitWidePageMode.entries.associateWith { stringResource(it.labelRes) }
            val followDefault = stringResource(R.string.reader_menu_split_wide_follow_default)
            OptionPickerDialog(
                title = stringResource(R.string.reader_menu_split_wide),
                options = listOf(followDefault) + labels.values,
                selected = splitWideOverride?.let { labels[it] } ?: followDefault,
                hints = SplitWidePageMode.entries.associate {
                    stringResource(it.labelRes) to stringResource(it.hintRes)
                } + (followDefault to stringResource(R.string.reader_menu_split_wide_follow_default_hint)),
                onSelect = { label ->
                    if (label == followDefault) {
                        onSplitWideModeChange(null)
                    } else {
                        labels.entries.firstOrNull { it.value == label }?.key?.let(onSplitWideModeChange)
                    }
                    picker = null
                },
                onDismiss = { picker = null },
                footer = {
                    ScopeRow(
                        label = stringResource(R.string.reader_menu_split_wide_book_only),
                        hint = stringResource(R.string.reader_menu_split_wide_book_only_hint),
                        bookOnly = splitWideIsBookOnly,
                        onBookOnlyChange = onSplitWideBookOnlyChange,
                    )
                },
            )
        }
        ReaderMenuPicker.Rotation -> {
            val noneLabel = stringResource(R.string.common_none)
            val options = listOf(noneLabel, "90°", "180°", "270°")
            OptionPickerDialog(
                title = stringResource(R.string.reader_menu_rotation),
                options = options,
                selected = if (rotationDegrees == 0) noneLabel else "$rotationDegrees°",
                onSelect = { label ->
                    onRotationChange(
                        when (label) {
                            "90°" -> 90
                            "180°" -> 180
                            "270°" -> 270
                            else -> 0
                        },
                    )
                    picker = null
                },
                onDismiss = { picker = null },
            )
        }
        null -> Unit
    }
}

/** Menu section header (mirrors the iOS Menu Section header). */
@Composable
private fun MenuSectionHeader(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

/** Menu value item: label + current value + chevron (opens an option dialog, mirroring the iOS picker row). */
@Composable
internal fun MenuValueItem(label: String, value: String, onClick: () -> Unit) {
    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        AppMenuItem(
            text = label,
            onClick = onClick,
            trailingIcon = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MiuixText(
                        value,
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    MiuixIcon(
                        Icons.Filled.ChevronRight,
                        contentDescription = null,
                        tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(start = 8.dp).size(18.dp),
                    )
                }
            },
        )
        return
    }
    androidx.compose.material3.DropdownMenuItem(
        text = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(label, modifier = Modifier.weight(1f))
                Text(
                    value,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp),
                )
                Icon(
                    Icons.Filled.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        },
        onClick = onClick,
    )
}

/** Option dialog: single-choice list of all options, checkmark on the current value (mirrors the iOS menu picker submenu). */
@Composable
internal fun OptionPickerDialog(
    title: String,
    options: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
    hints: Map<String, String> = emptyMap(),
    /** Optional extra control below the list (the direction dialog puts its "only for this book" switch here). */
    footer: (@Composable () -> Unit)? = null,
) {
    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        if (footer == null && hints.isEmpty()) {
            // A simple value picker is a submenu, not a modal form. Keep it anchored to the same
            // top-bar action and use Miuix rows with a checkmark on the current value.
            KmDropdownMenu(
                expanded = true,
                onDismissRequest = onDismiss,
                modifier = Modifier.width(280.dp),
            ) {
                options.forEach { option ->
                    AppMenuItem(
                        text = option,
                        onClick = { onSelect(option) },
                        trailingIcon = if (option == selected) {
                            {
                                MiuixIcon(
                                    Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = MiuixTheme.colorScheme.primary,
                                )
                            }
                        } else {
                            null
                        },
                    )
                }
            }
            return
        }
        WindowDialog(show = true, title = title, onDismissRequest = onDismiss) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column {
                    options.forEach { option ->
                        BasicComponent(
                            title = option,
                            summary = hints[option],
                            onClick = { onSelect(option) },
                            endActions = {
                                if (option == selected) {
                                    MiuixIcon(
                                        Icons.Filled.Check,
                                        contentDescription = null,
                                        tint = MiuixTheme.colorScheme.primary,
                                    )
                                }
                            },
                        )
                    }
                }
            }
            if (footer != null) footer()
            AppSecondaryButton(
                text = stringResource(R.string.common_cancel),
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            )
        }
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
        },
        title = { Text(title) },
        text = {
            Column {
                options.forEach { option ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(option) }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(option)
                            hints[option]?.let {
                                Text(
                                    it,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        if (option == selected) {
                            Icon(
                                Icons.Filled.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                if (footer != null) {
                    HorizontalDivider(modifier = Modifier.padding(top = 4.dp))
                    footer()
                }
            }
        },
    )
}

/**
 * Where a "current reading option" pick is remembered: the whole series (default, so the next volume
 * continues with it) or just this book (an exception that wins over the series value).
 */
@Composable
private fun ScopeRow(
    label: String,
    hint: String,
    bookOnly: Boolean,
    onBookOnlyChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onBookOnlyChange(!bookOnly) }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label)
            Text(
                hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        AppSwitch(checked = bookOnly, onCheckedChange = onBookOnlyChange)
    }
}

/**
 * Page-jump panel vertical sizing.
 *
 * The preview card takes the height left over after the fixed chrome around it (title, spacer,
 * page label, slider, counter row, spacer, actions row and bottom padding). Deriving the preview
 * height from the available height keeps the whole panel inside the modal card on short screens,
 * instead of a fixed 300dp preview pushing the slider and jump button out of the visible card.
 */
private val PageJumpFixedChromeHeight = 214.dp
private val PageJumpMinPreviewHeight = 120.dp
private val PageJumpMaxPreviewHeight = 340.dp

/**
 * Decode bound for a page-jump preview. On My Device has no 300px thumbnail endpoint, so the model
 * may be a full page file (a derived PDF page is 1600px): without an explicit request size the
 * strip would decode several of those bitmaps at source size while snapping between cards.
 */
private const val PageJumpThumbnailSize = 480
private const val PageJumpThumbnailHoverDelayMillis = 500L

/**
 * Go to Page (mirrors the original PageJumpSheetView: horizontally snapping large thumbnail cards + slider + jump button):
 * - cards scroll horizontally and snap to center (iOS scrollTargetBehavior(.viewAligned)); the centered item is the target page;
 * - the selected card has scale 1.0 + border + deep shadow, unselected 0.9 (iOS PageJumpPreviewCard);
 * - the slider syncs with rounding (iOS sliderBinding); jump is disabled when the target equals the current page;
 * - the horizontal layout mirrors for RTL direction (iOS layoutDirection right-to-left);
 * - the preview height follows the available height so the panel is never clipped (the body also
 *   scrolls as a last resort on very short screens).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ReaderPageJumpSheet(
    currentPage: Int,
    pageCount: Int,
    onJump: (Int) -> Unit,
    onDismiss: () -> Unit,
    imageLoader: ImageLoader? = null,
    isRtl: Boolean = false,
    /** Preview model per 1-based page: a remote URL or a local rasterized-page file. */
    pageThumbnailModel: (Int) -> Any? = { null },
    /** Already-materialized local preview; called during dragging because it has no loading side effects. */
    cachedPageThumbnailModel: (Int) -> Any? = { null },
    onShare: ((Int) -> Unit)? = null,
) {
    var target by remember { mutableIntStateOf(currentPage) }
    var sliderPosition by remember { mutableFloatStateOf(currentPage.toFloat()) }
    var sliderDragging by remember { mutableStateOf(false) }
    var thumbnailLoadingEnabled by remember { mutableStateOf(true) }
    // A short dwell starts loading without waiting for touch-up. Moving to another rounded page
    // restarts the delay; releasing the slider always enables loading immediately.
    LaunchedEffect(sliderDragging, target) {
        if (sliderDragging) {
            thumbnailLoadingEnabled = false
            delay(PageJumpThumbnailHoverDelayMillis)
            thumbnailLoadingEnabled = true
        } else {
            thumbnailLoadingEnabled = true
        }
    }
    // The slider owns the selection from touch-down until its one preview scroll has settled. The
    // centered-card callback must not feed an intermediate card back into the slider during that time.
    var sliderSyncing by remember { mutableStateOf(false) }
    var previewScrollGeneration by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    AppModalDialog(onDismissRequest = onDismiss) {
        BoxWithConstraints {
            // Card width = panel width * 0.72 (mirrors iOS PageJumpPreviewCard.widthRatio)
            val cardWidth = this.maxWidth * 0.72f
            val sidePadding = (this.maxWidth - cardWidth) / 2
            // Preview height = what the panel can afford after its fixed chrome (see the constants
            // above); clamped so it stays a usable preview on short screens and does not grow
            // absurdly tall on tablets.
            val previewHeight = (this.maxHeight - PageJumpFixedChromeHeight)
                .coerceIn(PageJumpMinPreviewHeight, PageJumpMaxPreviewHeight)
            val listState = rememberLazyListState(
                initialFirstVisibleItemIndex = (currentPage - 1).coerceAtLeast(0),
            )
            // Centered item → target page sync (mirrors the iOS scrollPosition binding)
            val centeredPage by remember {
                derivedStateOf {
                    val info = listState.layoutInfo
                    val visible = info.visibleItemsInfo
                    if (visible.isEmpty()) {
                        target
                    } else {
                        val center = (info.viewportStartOffset + info.viewportEndOffset) / 2
                        (visible.minByOrNull { abs(it.offset + it.size / 2 - center) }?.index ?: 0) + 1
                    }
                }
            }
            LaunchedEffect(centeredPage, sliderSyncing) {
                if (!sliderSyncing) {
                    target = centeredPage
                    sliderPosition = centeredPage.toFloat()
                }
            }

            fun scrollPreviewTo(page: Int, animate: Boolean) {
                target = page
                sliderPosition = page.toFloat()
                sliderSyncing = true
                val generation = ++previewScrollGeneration
                scope.launch {
                    try {
                        if (animate) {
                            listState.animateScrollToItem(page - 1)
                        } else {
                            // A slider can cross the whole book in one gesture. Animating through
                            // every intermediate card would decode their thumbnails and take time
                            // proportional to the jump; landing directly composes only the target.
                            listState.scrollToItem(page - 1)
                        }
                    } finally {
                        // A newer drag/card click owns the list now; the cancelled scroll must not
                        // release that newer owner's lock on the centered-page callback.
                        if (generation == previewScrollGeneration) sliderSyncing = false
                    }
                }
            }

            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 28.dp),
            ) {
                Text(
                    stringResource(R.string.reader_go_to_page),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
                Spacer(Modifier.height(16.dp))
                CompositionLocalProvider(
                    LocalLayoutDirection provides if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
                ) {
                    Column {
                        LazyRow(
                            state = listState,
                            flingBehavior = rememberSnapFlingBehavior(lazyListState = listState),
                            contentPadding = PaddingValues(horizontal = sidePadding),
                        ) {
                            items(pageCount) { index ->
                                val pageNumber = index + 1
                                val selected = pageNumber == target
                                // Direct selection only: tweening scale while the slider jumps between
                                // pages stacked a second animation on top of the scroll and looked like
                                // the card was oscillating instead of following the finger.
                                val scale = if (selected) 1f else 0.9f
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier
                                        .width(cardWidth)
                                        .graphicsLayer {
                                            scaleX = scale
                                            scaleY = scale
                                        }
                                        .clickable { scrollPreviewTo(pageNumber, animate = true) },
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .padding(horizontal = 8.dp)
                                            .fillMaxWidth()
                                            .height(previewHeight)
                                            .shadow(
                                                elevation = if (selected) 8.dp else 4.dp,
                                                shape = RoundedCornerShape(8.dp),
                                                ambientColor = Color.Black.copy(alpha = if (selected) 0.3f else 0.15f),
                                                spotColor = Color.Black.copy(alpha = if (selected) 0.3f else 0.15f),
                                            )
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant)
                                            .then(
                                                if (selected) {
                                                    Modifier.border(
                                                        3.dp,
                                                        MaterialTheme.colorScheme.primary,
                                                        RoundedCornerShape(8.dp),
                                                    )
                                                } else {
                                                    Modifier
                                                },
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        // Keep the last presented model while moving: crossing a page
                                        // must not immediately fetch a server thumbnail or derive a
                                        // local one. The dwell gate above enables the visible cards.
                                        // Already-materialized local files are safe to show immediately.
                                        var thumb by remember(pageNumber) { mutableStateOf<Any?>(null) }
                                        LaunchedEffect(pageNumber, thumbnailLoadingEnabled) {
                                            if (thumbnailLoadingEnabled) {
                                                thumb = pageThumbnailModel(pageNumber)
                                            }
                                        }
                                        val displayedThumb = cachedPageThumbnailModel(pageNumber) ?: thumb
                                        if (displayedThumb != null && imageLoader != null) {
                                            SubcomposeAsyncImage(
                                                model = remember(displayedThumb) {
                                                    ImageRequest.Builder(context)
                                                        .data(displayedThumb)
                                                        .size(PageJumpThumbnailSize, PageJumpThumbnailSize)
                                                        .scale(Scale.FIT)
                                                        .build()
                                                },
                                                contentDescription = stringResource(R.string.common_page_number, pageNumber),
                                                imageLoader = imageLoader,
                                                contentScale = ContentScale.Fit,
                                                modifier = Modifier.fillMaxSize(),
                                                loading = {
                                                    // Coil gives the loading slot the image's fixed constraints;
                                                    // center a loosely-constrained child so its 28.dp size is honored.
                                                    Box(
                                                        modifier = Modifier.fillMaxSize(),
                                                        contentAlignment = Alignment.Center,
                                                    ) {
                                                        CircularProgressIndicator(
                                                            modifier = Modifier.size(28.dp),
                                                            strokeWidth = 2.dp,
                                                        )
                                                    }
                                                },
                                                error = {
                                                    Text(
                                                        "$pageNumber",
                                                        style = MaterialTheme.typography.titleMedium,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                },
                                            )
                                        } else {
                                            Text(
                                                "$pageNumber",
                                                style = MaterialTheme.typography.titleMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                    Text(
                                        "$pageNumber",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.onSurface
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.padding(top = 6.dp),
                                    )
                                }
                            }
                        }
                        // Keep the raw float while dragging so the thumb stays under the finger. The
                        // preview follows each rounded page with a direct (non-animated) scroll, while
                        // centeredPage is locked out so it cannot write intermediate cards back into
                        // the slider. Thumbnail loading waits for a short dwell or release, not the preview.
                        AppSlider(
                            value = sliderPosition,
                            onValueChange = {
                                if (!sliderDragging) thumbnailLoadingEnabled = false
                                sliderDragging = true
                                sliderSyncing = true
                                val generation = ++previewScrollGeneration
                                sliderPosition = it
                                val next = it.roundToInt().coerceIn(1, pageCount)
                                if (next != target) {
                                    // Close the dwell gate synchronously before the new cards compose.
                                    thumbnailLoadingEnabled = false
                                    target = next
                                    scope.launch {
                                        // Follow every rounded page immediately, but without an
                                        // animated scroll (and without fetching its thumbnail).
                                        if (generation == previewScrollGeneration) {
                                            listState.scrollToItem(next - 1)
                                        }
                                    }
                                }
                            },
                            onValueChangeFinished = {
                                sliderDragging = false
                                thumbnailLoadingEnabled = true
                                scrollPreviewTo(
                                    sliderPosition.roundToInt().coerceIn(1, pageCount),
                                    animate = false,
                                )
                            },
                            valueRange = 1f..pageCount.coerceAtLeast(2).toFloat(),
                            enabled = pageCount > 1,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp),
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        "1",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "$target / $pageCount",
                        style = MaterialTheme.typography.titleMedium,
                        fontFamily = FontFamily.Monospace,
                    )
                    Text(
                        "$pageCount",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Share (mirrors the share button in the controls area of the iOS page-jump panel; hidden when no share channel exists)
                    if (onShare != null) {
                        AppSecondaryButton(
                            text = stringResource(R.string.reader_share_this_page),
                            onClick = { onShare(target) },
                        )
                    }
                    AppPrimaryButton(
                        text = stringResource(R.string.reader_jump),
                        onClick = { onJump(target) },
                        enabled = target != currentPage,
                    )
                }
            }
        }
    }
}

/** Bottom-bar page capsule (mirrors the bottom-center capsule of DivinaControlsOverlayView: bookmark icon + current/total pages, opens PageJumpSheetView). */
@Composable
fun PageJumpCapsule(
    page: Int,
    pageCount: Int,
    onClick: () -> Unit,
    // Foreground color of the capsule; callers pass the chrome's adaptive content color so
    // the capsule stays readable on any reader background
    contentColor: Color = Color.White,
    // Container color: a translucent content tint when the capsule sits on the gradient band,
    // or the scrim itself when it floats free (solid mode)
    containerColor: Color = contentColor.copy(alpha = 0.14f),
    blurBackdrop: LayerBackdrop? = null,
    elevated: Boolean = false,
) {
    val capsuleShape = RoundedCornerShape(50)
    Box {
        Box(
            modifier = Modifier
                .matchParentSize()
                .readerGlassDepth(elevated, capsuleShape)
                .readerGlassBlur(blurBackdrop, capsuleShape)
                .background(readerGlassTint(containerColor, blurBackdrop), capsuleShape)
                .border(1.dp, readerGlassBorderColor(containerColor, contentColor, elevated), capsuleShape),
        )
        Surface(
            onClick = onClick,
            shape = capsuleShape,
            color = Color.Transparent,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Filled.Bookmark,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    "$page / $pageCount",
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = FontFamily.Monospace,
                    color = contentColor,
                )
            }
        }
    }
}
