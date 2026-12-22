package com.kmworks.kmreader.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.shadow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.kmworks.kmreader.core.mangatranslation.model.MangaTranslationLanguage
import com.kmworks.kmreader.core.mangatranslation.model.PageTranslation
import com.kmworks.kmreader.core.mangatranslation.model.TextOrientation
import com.kmworks.kmreader.core.mangatranslation.TranslationState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Reader-scoped translation access handed down through a CompositionLocal, so [PageImage] can render
 * its overlay without threading three extra parameters through every viewer call site. A page collects
 * only the flows it needs; when translation is disabled the local is null and no overlay composes.
 */
class ReaderTranslationAccess(
    val translations: StateFlow<Map<Int, TranslationState>>,
    val visible: StateFlow<Set<Int>>,
    /** Per-page translate/toggle action (iOS handleMangaTranslationButtonTap). */
    val onToggle: (Int) -> Unit,
    /** Long-press on the page button opens the translation panel for that page. */
    val onLongPress: (Int) -> Unit,
    /** Per-page dominant edge color of each bubble (ARGB), for the overlay's sampled background. */
    val regionColors: StateFlow<Map<Int, List<Int>>>,
)

val LocalReaderTranslation = staticCompositionLocalOf<ReaderTranslationAccess?> { null }

/**
 * Per-page overlay host for [PageImage]. Collects only this page's translation state and draws the
 * overlay when the page is translated AND toggled visible; otherwise it composes nothing.
 */
@Composable
fun PageTranslationOverlay(
    pageNumber: Int,
    imageWidth: Float,
    imageHeight: Float,
    crop: Boolean,
    horizontalBias: Float,
    modifier: Modifier = Modifier,
    verticalBias: Float = 0.5f,
) {
    val access = LocalReaderTranslation.current ?: return
    if (imageWidth <= 0f || imageHeight <= 0f || !imageWidth.isFinite() || !imageHeight.isFinite()) return
    val translations by access.translations.collectAsStateWithLifecycle()
    val visible by access.visible.collectAsStateWithLifecycle()
    val colors by access.regionColors.collectAsStateWithLifecycle()
    if (pageNumber !in visible) return
    val state = translations[pageNumber] as? TranslationState.Ready ?: return
    MangaTranslationOverlay(
        translation = state.translation,
        showTranslation = true,
        regionColors = colors[pageNumber] ?: emptyList(),
        imageWidth = imageWidth,
        imageHeight = imageHeight,
        crop = crop,
        horizontalBias = horizontalBias,
        verticalBias = verticalBias,
        modifier = modifier,
    )
}

/**
 * Translation overlay drawn on top of a reader page, mirroring the iOS `MangaOverlayView`: the page
 * bitmap is left untouched and each bubble is covered by a rounded, opaque plate carrying the
 * translated text. Original-page coordinates are mapped through the painter's actual Fit/Crop bounds,
 * including letterboxing, split-page offsets and the caller's shared rotation transform.
 *
 * Horizontal blocks use a Compose [Text]; vertical blocks are drawn glyph-by-glyph on a Canvas via
 * [VerticalText] (Android has no CoreText-style vertical typesetting).
 */
@Composable
fun MangaTranslationOverlay(
    translation: PageTranslation,
    /** Show translated text; false leaves the original page unobstructed (compare mode). */
    showTranslation: Boolean,
    imageWidth: Float,
    imageHeight: Float,
    crop: Boolean,
    horizontalBias: Float,
    verticalBias: Float,
    modifier: Modifier = Modifier,
    /** Per-block dominant edge color (ARGB) sampled from the page; empty falls back to near-white. */
    regionColors: List<Int> = emptyList(),
) {
    if (!showTranslation) return
    val translatedById = translation.translations.associateBy { it.id }
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val containerWidth = constraints.maxWidth.toFloat()
        val containerHeight = constraints.maxHeight.toFloat()
        if (containerWidth <= 0f || containerHeight <= 0f) return@BoxWithConstraints
        val rect = displayedImageRect(
            containerWidth = containerWidth,
            containerHeight = containerHeight,
            imageWidth = imageWidth,
            imageHeight = imageHeight,
            crop = crop,
            horizontalBias = horizontalBias,
            verticalBias = verticalBias,
        )
        if (rect.width <= 0f || rect.height <= 0f) return@BoxWithConstraints
        val density = LocalDensity.current

        translation.blocks.forEachIndexed { index, block ->
            val text = translatedById[block.id]?.text?.takeIf { it.isNotBlank() } ?: block.text
            if (text.isBlank()) return@forEachIndexed
            val region = block.region
            val left = rect.left + region.left * rect.width
            val top = rect.top + region.top * rect.height
            val boxWidth = region.width * rect.width
            val boxHeight = region.height * rect.height
            if (boxWidth < 4f || boxHeight < 4f) return@forEachIndexed

            // Sampled bubble color with a contrasting text color (iOS MangaBubbleBackground).
            val backgroundArgb = regionColors.getOrNull(index) ?: 0xFFFDFDFD.toInt()
            val backgroundColor = Color(backgroundArgb)
            val textColor = Color(com.kmworks.kmreader.core.mangatranslation.model.BubbleColors.textColorOn(backgroundArgb))

            with(density) {
                // Apple computes .text geometry in points; dp is the Android equivalent. The cover
                // grows outward by one feather, and the SAME feather/corner values reach the bitmap so
                // its opaque core stays anchored to the detected box instead of shrinking on small crops.
                val geometry = textTightBubbleGeometry(boxWidth.toDp().value, boxHeight.toDp().value)
                val featherPx = geometry.featherDp.dp.toPx()
                Box(
                    Modifier
                        .offset((left - featherPx).toDp(), (top - featherPx).toDp())
                        .size((boxWidth + featherPx * 2).toDp(), (boxHeight + featherPx * 2).toDp()),
                ) {
                    FeatheredBubble(
                        color = backgroundColor,
                        featherPx = featherPx,
                        coverBleedPx = geometry.coverBleedDp.dp.toPx(),
                        cornerPx = geometry.cornerRadiusDp.dp.toPx(),
                        modifier = Modifier.fillMaxSize(),
                    )
                    // Remove the outer feather, then apply Apple's small inset inside the text box.
                    val textModifier = Modifier.fillMaxSize().padding(
                        horizontal = (geometry.featherDp + geometry.textInsetXDp).dp,
                        vertical = (geometry.featherDp + geometry.textInsetYDp).dp,
                    )
                    if (block.orientation == TextOrientation.Vertical &&
                        MangaTranslationLanguage.supportsVerticalLayout(translation.targetLanguage)
                    ) {
                        VerticalBubbleText(text = text, textColor = textColor, modifier = textModifier)
                    } else {
                        HorizontalBubbleText(text = text, textColor = textColor, modifier = textModifier)
                    }
                }
            }
        }
    }
}

/**
 * Soft, feathered bubble cover (iOS MangaBubbleBackground.blobImage): a rounded rect drawn with a
 * BlurMaskFilter into an offscreen bitmap, so the cover's edges fade out instead of a hard plate that
 * visibly overshoots the bubble. Pre-rendered offscreen because BlurMaskFilter needs software drawing.
 */
@Composable
private fun FeatheredBubble(
    color: Color,
    featherPx: Float,
    coverBleedPx: Float,
    cornerPx: Float,
    modifier: Modifier,
) {
    androidx.compose.foundation.Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w < 8f || h < 8f) return@Canvas
        // As in Apple's blobImage, preserve an opaque core even for a tiny box.
        val feather = minOf(featherPx, (minOf(w, h) - 1f) / 2f)
        if (feather <= 0f) return@Canvas
        val bleed = coverBleedPx.coerceIn(0f, maxOf(0f, feather - 1f))
        val bmp = featheredBubbleBitmap(
            w.toInt().coerceAtLeast(1), h.toInt().coerceAtLeast(1),
            cornerPx, feather, bleed, color.toArgb(),
        )
        drawImage(bmp.asImageBitmap())
    }
}

private fun featheredBubbleBitmap(
    width: Int,
    height: Int,
    corner: Float,
    feather: Float,
    coverBleed: Float,
    color: Int,
): android.graphics.Bitmap {
    val bmp = android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bmp)
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        maskFilter = android.graphics.BlurMaskFilter(feather, android.graphics.BlurMaskFilter.Blur.NORMAL)
    }
    canvas.drawRoundRect(
        android.graphics.RectF(
            feather - coverBleed,
            feather - coverBleed,
            width - feather + coverBleed,
            height - feather + coverBleed,
        ),
        corner, corner, paint,
    )
    return bmp
}

@Composable
private fun HorizontalBubbleText(text: String, textColor: Color, modifier: Modifier) {
    BoxWithConstraints(modifier = modifier) {
        val density = LocalDensity.current
        val widthPx = with(density) { maxWidth.toPx() }.toInt().coerceAtLeast(1)
        val heightPx = with(density) { maxHeight.toPx() }.toInt().coerceAtLeast(1)
        val minSize = with(density) { 8.dp.toPx() }
        val preferredMinSize = with(density) { 12.dp.toPx() }
        val maxSize = with(density) { 17.dp.toPx() }
        val readableSize = with(density) { 16.dp.toPx() }
        val fit = remember(text, widthPx, heightPx, density.density) {
            BubbleTextFit.horizontalTextFit(
                text, widthPx, heightPx, minSize, preferredMinSize, maxSize, readableSize,
            )
        }
        androidx.compose.foundation.Canvas(modifier = Modifier.fillMaxSize()) {
            fit.layout.paint.color = textColor.toArgb()
            drawIntoCanvas { canvas ->
                val native = canvas.nativeCanvas
                native.save()
                native.translate(size.width / 2f, size.height / 2f)
                native.scale(fit.scale, fit.scale)
                native.translate(-size.width / 2f, -size.height / 2f)
                native.translate(
                    (size.width - fit.layout.width) / 2f,
                    (size.height - fit.layout.height) / 2f,
                )
                // Draw the exact StaticLayout used for fitting: same medium typeface and line spacing.
                fit.layout.draw(native)
                native.restore()
            }
        }
    }
}

/** Vertical bubble: top-aligned columns, upright glyphs, advancing right-to-left like CoreText. */
@Composable
private fun VerticalBubbleText(text: String, textColor: Color, modifier: Modifier) {
    BoxWithConstraints(modifier = modifier) {
        val density = LocalDensity.current
        val widthPx = with(density) { maxWidth.toPx() }.toInt().coerceAtLeast(1)
        val heightPx = with(density) { maxHeight.toPx() }.toInt().coerceAtLeast(1)
        val minSize = with(density) { 8.dp.toPx() }
        val preferredMinSize = with(density) { 12.dp.toPx() }
        val maxSize = with(density) { 17.dp.toPx() }
        val readableSize = with(density) { 16.dp.toPx() }
        val paint = remember {
            android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, 500, false)
            }
        }
        val fit = remember(text, widthPx, heightPx, density.density) {
            BubbleTextFit.verticalTextFit(
                paint, text, widthPx, heightPx, minSize, preferredMinSize, maxSize, readableSize,
            )
        }
        androidx.compose.foundation.Canvas(modifier = Modifier.fillMaxSize()) {
            paint.color = textColor.toArgb()
            paint.textSize = fit.textSize
            paint.textAlign = android.graphics.Paint.Align.LEFT
            drawIntoCanvas { canvas ->
                val native = canvas.nativeCanvas
                native.save()
                native.translate(size.width / 2f, size.height / 2f)
                native.scale(fit.scale, fit.scale)
                native.translate(-size.width / 2f, -size.height / 2f)
                val right = (size.width + fit.totalWidth) / 2f
                val top = (size.height - fit.totalHeight) / 2f
                for (glyph in fit.glyphs) {
                    val glyphWidth = paint.measureText(glyph.text)
                    val columnRight = right - glyph.column * fit.columnWidth
                    val x = columnRight - (fit.columnWidth + glyphWidth) / 2f
                    val baseline = top - fit.fontMetrics.ascent + glyph.row * fit.lineHeight
                    native.drawText(glyph.text, x, baseline, paint)
                }
                native.restore()
            }
        }
    }
}

/**
 * Per-page translate action pinned to the page image's corner (mirrors iOS MangaTranslationButton):
 * a material circle with a translate glyph. White/translucent normally, black once the overlay shows,
 * red glyph on failure, spinner while busy. Tapping toggles the overlay or starts a translation.
 */
@Composable
fun MangaTranslationButton(pageNumber: Int, modifier: Modifier = Modifier) {
    val access = LocalReaderTranslation.current ?: return
    val translations by access.translations.collectAsStateWithLifecycle()
    val visible by access.visible.collectAsStateWithLifecycle()
    val state = translations[pageNumber]
    val showingTranslation = pageNumber in visible
    val isBusy = state is TranslationState.Loading

    val backgroundColor = if (showingTranslation) Color.Black.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.88f)
    val borderColor = if (showingTranslation) {
        Color.White.copy(alpha = 0.65f)
    } else {
        Color.Black.copy(alpha = 0.18f)
    }
    val iconColor = when {
        state is TranslationState.Error -> Color(0xFFD32F2F)
        showingTranslation -> Color.White
        else -> Color(0xFF1A1A1A)
    }

    Box(
        modifier = modifier
            .shadow(4.dp, CircleShape)
            .size(36.dp)
            .clip(CircleShape)
            .background(backgroundColor)
            .border(1.dp, borderColor, CircleShape)
            // Consume the down in the INITIAL pass. The reader's tap-to-turn/long-press detector runs
            // awaitFirstDown(requireUnconsumed=false) in the MAIN pass; consuming in Initial (which runs
            // first) makes down.isConsumed true for it, so the pager neither turns the page on tap nor
            // fires its own long-press menu alongside ours. Main-pass detectTapGestures was too late.
            .pointerInput(pageNumber) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    down.consume()
                    val up = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: continue
                            if (!change.pressed) return@withTimeoutOrNull true
                        }
                        @Suppress("UNREACHABLE_CODE") false
                    }
                    if (up == null) {
                        access.onLongPress(pageNumber)
                        while (true) {
                            val event = awaitPointerEvent()
                            event.changes.forEach { it.consume() }
                            if (event.changes.none { it.pressed }) break
                        }
                    } else {
                        access.onToggle(pageNumber)
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        if (isBusy) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = iconColor)
        } else {
            Icon(
                imageVector = Icons.Outlined.Translate,
                contentDescription = null,
                tint = iconColor,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

