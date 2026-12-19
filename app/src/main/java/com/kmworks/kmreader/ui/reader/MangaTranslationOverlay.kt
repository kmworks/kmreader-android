package com.kmworks.kmreader.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kmworks.kmreader.core.mangatranslation.model.PageTranslation
import com.kmworks.kmreader.core.mangatranslation.model.TextOrientation
import com.kmworks.kmreader.core.mangatranslation.model.VerticalText
import com.kmworks.kmreader.core.mangatranslation.TranslationState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.StateFlow

/**
 * Reader-scoped translation access handed down through a CompositionLocal, so [PageImage] can render
 * its overlay without threading three extra parameters through every viewer call site. A page collects
 * only the flows it needs; when translation is disabled the local is null and no overlay composes.
 */
class ReaderTranslationAccess(
    val translations: StateFlow<Map<Int, TranslationState>>,
    val visible: StateFlow<Set<Int>>,
)

val LocalReaderTranslation = staticCompositionLocalOf<ReaderTranslationAccess?> { null }

/**
 * Per-page overlay host for [PageImage]. Collects only this page's translation state and draws the
 * overlay when the page is translated AND toggled visible; otherwise it composes nothing.
 */
@Composable
fun PageTranslationOverlay(pageNumber: Int, modifier: Modifier = Modifier) {
    val access = LocalReaderTranslation.current ?: return
    val translations by access.translations.collectAsStateWithLifecycle()
    val visible by access.visible.collectAsStateWithLifecycle()
    if (pageNumber !in visible) return
    val state = translations[pageNumber] as? TranslationState.Ready ?: return
    MangaTranslationOverlay(
        translation = state.translation,
        showTranslation = true,
        modifier = modifier,
    )
}

/**
 * Translation overlay drawn on top of a reader page, mirroring the iOS `MangaOverlayView`: the page
 * bitmap is left untouched and each bubble is covered by a rounded, opaque plate carrying the
 * translated text. Region coordinates are normalized to the displayed page, so the overlay survives
 * FitRatioBox sizing without needing pixel dimensions.
 *
 * Horizontal blocks use a Compose [Text]; vertical blocks are drawn glyph-by-glyph on a Canvas via
 * [VerticalText] (Android has no CoreText-style vertical typesetting).
 */
@Composable
fun MangaTranslationOverlay(
    translation: PageTranslation,
    /** Show translated text; false leaves the original page unobstructed (compare mode). */
    showTranslation: Boolean,
    modifier: Modifier = Modifier,
) {
    if (!showTranslation) return
    val translatedById = translation.translations.associateBy { it.id }
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val widthPx = constraints.maxWidth.toFloat()
        val heightPx = constraints.maxHeight.toFloat()
        if (widthPx <= 0f || heightPx <= 0f) return@BoxWithConstraints
        val density = LocalDensity.current

        translation.blocks.forEach { block ->
            val text = translatedById[block.id]?.text?.takeIf { it.isNotBlank() } ?: block.text
            if (text.isBlank()) return@forEach
            val region = block.region
            val left = region.left * widthPx
            val top = region.top * heightPx
            val boxWidth = region.width * widthPx
            val boxHeight = region.height * heightPx
            if (boxWidth < 4f || boxHeight < 4f) return@forEach

            with(density) {
                val plate = Modifier
                    .offset(left.toDp(), top.toDp())
                    .size(boxWidth.toDp(), boxHeight.toDp())
                    .clip(RoundedCornerShape(6.dp))
                    // Opaque light plate covers the source glyphs; manga bubbles are near-white.
                    .background(Color(0xFFFDFDFD))
                if (block.orientation == TextOrientation.Vertical) {
                    VerticalBubbleText(text = text, modifier = plate)
                } else {
                    HorizontalBubbleText(text = text, modifier = plate)
                }
            }
        }
    }
}

@Composable
private fun HorizontalBubbleText(text: String, modifier: Modifier) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Text(
            text = text,
            color = Color(0xFF1A1A1A),
            style = TextStyle(fontSize = 12.sp, lineHeight = 15.sp, textAlign = TextAlign.Center),
            maxLines = Int.MAX_VALUE,
        )
    }
}

/** Vertical bubble: columns of upright glyphs, advancing right-to-left like CoreText's vertical frame. */
@Composable
private fun VerticalBubbleText(text: String, modifier: Modifier) {
    val normalized = VerticalText.normalize(text)
    androidx.compose.foundation.Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas
        val fontSize = VerticalText.fittedFontSize(normalized, w, h)
        val maxPerColumn = maxOf(1, (h / fontSize).toInt())
        val columns = VerticalText.columns(normalized, maxPerColumn)
        val columnAdvance = fontSize * 1.5f
        val totalWidth = columns.size * columnAdvance
        val startX = (w + totalWidth) / 2f - columnAdvance / 2f // rightmost column first

        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(0x1A, 0x1A, 0x1A)
            textSize = fontSize
            textAlign = android.graphics.Paint.Align.CENTER
            typeface = android.graphics.Typeface.DEFAULT
        }
        val fontMetrics = paint.fontMetrics
        val lineAdvance = fontSize

        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            columns.forEachIndexed { columnIndex, column ->
                val centerX = startX - columnIndex * columnAdvance
                // Vertically center the column's glyphs.
                var i = 0
                var glyphIndex = 0
                val glyphCount = column.codePointCount(0, column.length)
                val contentHeight = glyphCount * lineAdvance
                val baselineCenter = (h - contentHeight) / 2f + lineAdvance / 2f
                while (i < column.length) {
                    val cp = column.codePointAt(i)
                    val glyph = String(Character.toChars(cp))
                    val centerY = baselineCenter + glyphIndex * lineAdvance
                    val baseline = centerY - (fontMetrics.ascent + fontMetrics.descent) / 2f
                    native.drawText(glyph, centerX, baseline, paint)
                    i += Character.charCount(cp)
                    glyphIndex++
                }
            }
        }
    }
}

/**
 * Reader chrome button that translates the current page or toggles its overlay. Shows a spinner while
 * the page is being detected/recognized/translated, a filled icon while the translation is on screen,
 * and a dimmed icon otherwise (tapping a ready page flips back to the original).
 */
@Composable
fun TranslationControlButton(
    state: TranslationState?,
    showingTranslation: Boolean,
    contentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    IconButton(onClick = onClick, modifier = modifier) {
        when (state) {
            is TranslationState.Loading -> CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.dp,
                color = contentColor,
            )
            else -> Icon(
                imageVector = Icons.Outlined.Translate,
                contentDescription = null,
                tint = when {
                    showingTranslation -> contentColor
                    state is TranslationState.Error -> contentColor.copy(alpha = 0.7f)
                    else -> contentColor.copy(alpha = 0.45f)
                },
            )
        }
    }
}
