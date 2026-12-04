package com.kmworks.kmreader.ui.reader

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.epub.EpubBookPageProgress
import com.kmworks.kmreader.core.reader.EpubOverlayContent
import com.kmworks.kmreader.core.reader.EpubOverlayEntry
import com.kmworks.kmreader.core.reader.EpubOverlayEntryKind
import com.kmworks.kmreader.core.reader.EpubOverlayItem
import com.kmworks.kmreader.core.reader.EpubOverlayPreferences
import com.kmworks.kmreader.core.reader.EpubOverlayStrings
import com.kmworks.kmreader.core.reader.resolveEpubOverlay
import java.util.Date

/** Localized templates for the overlay resolver (built from string resources). */
@Composable
private fun epubOverlayStrings() = EpubOverlayStrings(
    bookProgress = stringResource(R.string.epub_overlay_book_progress),
    remaining = stringResource(R.string.epub_overlay_remaining),
    chapterProgress = stringResource(R.string.epub_overlay_chapter_progress),
    chapterPosition = stringResource(R.string.epub_overlay_chapter_position),
    bookPosition = stringResource(R.string.epub_overlay_book_position),
    pagesLeft = stringResource(R.string.epub_overlay_pages_left),
    lastPage = stringResource(R.string.epub_overlay_last_page),
    batteryLevel = stringResource(R.string.epub_overlay_battery_level),
)

private fun EpubOverlayPreferences.uses(item: EpubOverlayItem): Boolean =
    readerHeaderLeading == item || readerHeaderCenter == item || readerHeaderTrailing == item ||
        readerFooterLeading == item || readerFooterCenter == item || readerFooterTrailing == item ||
        controlsHeaderCenter == item || controlsFooterCenter == item

/**
 * Device receivers exist only while a slot actually uses them. TIME_TICK keeps the clock on the
 * system's minute boundary without a timer running for readers that never show the time.
 */
@Composable
private fun rememberSystemTime(enabled: Boolean): String? {
    val context = LocalContext.current.applicationContext
    val time by produceState<String?>(initialValue = null, enabled, context) {
        if (!enabled) {
            value = null
            return@produceState
        }
        fun updateTime() {
            // Build the formatter on every tick so 12/24-hour, locale and timezone changes apply.
            value = DateFormat.getTimeFormat(context).format(Date())
        }
        updateTime()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = updateTime()
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_LOCALE_CHANGED)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        awaitDispose { context.unregisterReceiver(receiver) }
    }
    return time
}

@Composable
private fun rememberBatteryLevel(enabled: Boolean): Int? {
    val context = LocalContext.current.applicationContext
    val level by produceState<Int?>(initialValue = null, enabled, context) {
        if (!enabled) {
            value = null
            return@produceState
        }
        fun updateBattery(intent: Intent?) {
            val percent = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            value = if (percent >= 0 && scale > 0) {
                (percent * 100 / scale).coerceIn(0, 100)
            } else {
                null
            }
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = updateBattery(intent)
        }
        // The sticky result fills the initial value immediately; later broadcasts keep it current.
        val sticky = ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        updateBattery(sticky)
        awaitDispose { context.unregisterReceiver(receiver) }
    }
    return level
}

/**
 * Margin notes around the page (mirrors the iOS WebPubInfoOverlay): six configurable text slots
 * (header/footer × leading/center/trailing) plus an optional thin progress bar along the bottom
 * edge. While the reader chrome is visible, only the two "controls" slots show (top/bottom
 * center). Pure text — never intercepts touches, so taps pass through to the WebView below.
 *
 * With "draw under cutout" off the notes keep the cutout band the page CSS already reserves
 * (see [com.kmworks.kmreader.core.epub.computeEpubPageInsets]): the system bars are hidden while
 * reading, so their padding is 0 there and the notes would sit at the physical edge — the header
 * line printed inside the notch. [readerOverlayInsets] resolves that band for the text.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EpubReadingOverlay(
    prefs: EpubOverlayPreferences,
    showingControls: Boolean,
    paged: Boolean,
    bookTitle: String?,
    chapterTitle: String?,
    totalProgression: Float?,
    currentPage: Int,
    totalPages: Int,
    chapterProgressFraction: Float?,
    /** Whole-book page position (measured + estimated counts); null while the reader has none. */
    bookPage: EpubBookPageProgress?,
    isRtl: Boolean,
    textColor: Color,
    drawUnderCutout: Boolean,
    modifier: Modifier = Modifier,
) {
    val currentTime = rememberSystemTime(prefs.uses(EpubOverlayItem.CURRENT_TIME))
    val batteryLevel = rememberBatteryLevel(prefs.uses(EpubOverlayItem.BATTERY_LEVEL))
    val content = resolveEpubOverlay(
        prefs = prefs,
        showingControls = showingControls,
        paged = paged,
        bookTitle = bookTitle,
        chapterTitle = chapterTitle,
        totalProgression = totalProgression,
        currentPage = currentPage,
        totalPages = totalPages,
        chapterProgressFraction = chapterProgressFraction,
        bookPage = bookPage,
        isRtl = isRtl,
        strings = epubOverlayStrings(),
        currentTime = currentTime,
        batteryLevel = batteryLevel,
    )
    // The reader is immersive while the chrome is down, so the bars contribute 0 and the notes
    // would sit on the physical edge. readerOverlayInsets applies the cutout policy shared with
    // the page CSS: off keeps the header line below the notch, on leaves the full screen.
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    fun inset(px: Int): Dp = with(density) { px.toDp() }
    val cutout = WindowInsets.displayCutout
    val notes = readerOverlayInsets(
        drawUnderCutout = drawUnderCutout,
        statusBarTop = inset(WindowInsets.statusBars.getTop(density)),
        navigationBarBottom = inset(WindowInsets.navigationBars.getBottom(density)),
        cutoutTop = inset(cutout.getTop(density)),
        cutoutBottom = inset(cutout.getBottom(density)),
        cutoutLeft = inset(cutout.getLeft(density, layoutDirection)),
        cutoutRight = inset(cutout.getRight(density, layoutDirection)),
        rtl = layoutDirection == LayoutDirection.Rtl,
    )
    Box(modifier = modifier.fillMaxSize()) {
        OverlayRow(
            leading = content.topLeading,
            center = content.topCenter,
            trailing = content.topTrailing,
            textColor = textColor,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = notes.top, start = notes.start, end = notes.end)
                .padding(horizontal = 14.dp, vertical = 6.dp),
        )
        OverlayRow(
            leading = content.bottomLeading,
            center = content.bottomCenter,
            trailing = content.bottomTrailing,
            textColor = textColor,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = notes.bottom, start = notes.start, end = notes.end)
                .padding(horizontal = 14.dp, vertical = 6.dp),
        )
        content.bottomProgress?.let { progress ->
            // Thin bar flush against the bottom screen edge (mirrors the iOS 3pt progress bar).
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(textColor.copy(alpha = 0.15f)),
            ) {
                Box(
                    modifier = Modifier
                        .align(if (content.isRtl) Alignment.CenterEnd else Alignment.CenterStart)
                        .fillMaxWidth(progress)
                        .height(3.dp)
                        .background(textColor.copy(alpha = 0.6f)),
                )
            }
        }
    }
}

@Composable
private fun OverlayRow(
    leading: EpubOverlayEntry,
    center: EpubOverlayEntry,
    trailing: EpubOverlayEntry,
    textColor: Color,
    modifier: Modifier = Modifier,
) {
    if (!leading.isVisible && !center.isVisible && !trailing.isVisible) return
    Row(modifier = modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OverlaySlot(leading, textColor, TextAlign.Start, Modifier.weight(1f))
        OverlaySlot(center, textColor, TextAlign.Center, Modifier.weight(1f))
        OverlaySlot(trailing, textColor, TextAlign.End, Modifier.weight(1f))
    }
}

@Composable
private fun OverlaySlot(
    entry: EpubOverlayEntry,
    textColor: Color,
    textAlign: TextAlign,
    modifier: Modifier = Modifier,
) {
    val text = entry.text
    if (entry.isVisible && text != null) {
        when (entry.kind) {
            EpubOverlayEntryKind.TEXT -> Text(
                text,
                style = MaterialTheme.typography.labelSmall,
                color = textColor.copy(alpha = 0.6f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = textAlign,
                modifier = modifier,
            )
            EpubOverlayEntryKind.BATTERY -> BatteryLevelIndicator(
                percentage = text,
                textAlign = textAlign,
                color = textColor.copy(alpha = 0.6f),
                modifier = modifier,
            )
        }
    } else {
        Spacer(modifier = modifier)
    }
}

@Composable
private fun BatteryLevelIndicator(
    percentage: String,
    textAlign: TextAlign,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val description = stringResource(R.string.epub_overlay_item_battery_level) + " " + percentage
    val alignment = when (textAlign) {
        TextAlign.Start -> Alignment.CenterStart
        TextAlign.End -> Alignment.CenterEnd
        else -> Alignment.Center
    }
    Box(modifier = modifier.fillMaxWidth(), contentAlignment = alignment) {
        Box(
            modifier = Modifier
                .size(width = 34.dp, height = 16.dp)
                .clearAndSetSemantics { contentDescription = description },
        ) {
            // Stock battery icons expose only coarse fill levels. A custom shell keeps the exact
            // percentage readable inside the icon without leaving the overlay's monochrome style.
            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokeWidth = 1.dp.toPx()
                val terminalWidth = 2.dp.toPx()
                drawRoundRect(
                    color = color,
                    topLeft = Offset(strokeWidth / 2f, strokeWidth / 2f),
                    size = Size(
                        width = size.width - terminalWidth - strokeWidth,
                        height = size.height - strokeWidth,
                    ),
                    cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                    style = Stroke(width = strokeWidth),
                )
                drawRoundRect(
                    color = color,
                    topLeft = Offset(size.width - terminalWidth, size.height * 0.3f),
                    size = Size(width = terminalWidth, height = size.height * 0.4f),
                    cornerRadius = CornerRadius(terminalWidth / 2f, terminalWidth / 2f),
                )
            }
            Text(
                text = percentage,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 8.sp,
                    lineHeight = 9.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = color,
                maxLines = 1,
                softWrap = false,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth()
                    .padding(end = 2.dp),
            )
        }
    }
}
