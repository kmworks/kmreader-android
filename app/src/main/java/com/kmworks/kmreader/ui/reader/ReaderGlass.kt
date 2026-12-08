package com.kmworks.kmreader.ui.reader

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import com.kmworks.kmreader.ui.components.glassOuterShadow
import top.yukonga.miuix.kmp.blur.BlurDefaults
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.blur.textureBlur

/** Small floating controls need less diffusion than a full-width navigation bar. */
private const val ReaderGlassBlurRadius = 24f
private const val ReaderGlassSaturation = 1.2f
private const val ReaderGlassTintAlpha = 0.60f

/**
 * A page-owned backdrop for floating reader controls. Miuix Blur requires RuntimeShader (API 33+);
 * older Android versions return null and every [readerGlassBlur] call keeps the existing solid fill.
 * The opaque page colour prevents transparent WebView/page regions from smearing into colour bands.
 */
@Composable
internal fun rememberReaderGlassBackdrop(pageBackground: Color, enabled: Boolean = true): LayerBackdrop? {
    if (!enabled || Build.VERSION.SDK_INT < 33) return null
    return rememberLayerBackdrop {
        drawRect(pageBackground)
        drawContent()
    }
}

/** Capture only the page content. Controls must be drawn outside this layer to avoid self-sampling. */
@Composable
internal fun Modifier.readerGlassBackdrop(backdrop: LayerBackdrop?): Modifier =
    if (backdrop == null) this else layerBackdrop(backdrop)

/** Miuix RuntimeShader blur for a floating capsule/disc; null is the intentional legacy fallback. */
@Composable
internal fun Modifier.readerGlassBlur(backdrop: LayerBackdrop?, shape: Shape): Modifier =
    if (backdrop == null) {
        this
    } else {
        textureBlur(
            backdrop = backdrop,
            shape = shape,
            blurRadius = ReaderGlassBlurRadius,
            noiseCoefficient = 0f,
            colors = BlurDefaults.blurColors(saturation = ReaderGlassSaturation),
        ).clip(shape)
    }

/** Soft outer-only depth for solid-mode controls; gradient mode keeps its original flat treatment. */
internal fun Modifier.readerGlassDepth(enabled: Boolean, shape: Shape): Modifier =
    if (enabled) glassOuterShadow(shape = shape, blurRadius = 4.dp, offsetY = 1.dp, alpha = 0.12f) else this

/** Preserve the gradient edge; on solid pages use a quieter page-aware hairline. */
internal fun readerGlassBorderColor(
    pageBackground: Color,
    contentColor: Color,
    solidMode: Boolean,
): Color = contentColor.copy(
    alpha = if (!solidMode) 0.25f else if (pageBackground.luminance() < 0.5f) 0.18f else 0.12f,
)

/** Blur needs a lighter tint so the page remains visible through the control. */
internal fun readerGlassTint(color: Color, backdrop: LayerBackdrop?): Color =
    if (backdrop == null) color else color.copy(alpha = ReaderGlassTintAlpha)
