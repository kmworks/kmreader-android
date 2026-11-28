package com.kmworks.kmreader.core.image.upscale

import com.kmworks.kmreader.ui.reader.UpscaleMode
import kotlin.math.max
import kotlin.math.min

/**
 * Pure trigger decision, mirroring the iOS ReaderUpscaleDecision semantics: upscale only when a
 * low-resolution source would be enlarged for display — the point is to add detail to content the
 * screen must scale up anyway, not to reprocess already-crisp pages.
 */
object UpscaleDecision {

    /**
     * @param srcWidth/srcHeight decoded source dimensions
     * @param screenWidth/screenHeight display target size in px
     * @param maxTextureWidth/maxTextureHeight device texture limits (0 = unknown, skips the guard)
     * @param cover true when the page is painted with `ContentScale.Crop` (one half of a split
     *   spread) instead of fitted inside the cell; see [displayScale]
     */
    fun shouldUpscale(
        srcWidth: Int,
        srcHeight: Int,
        screenWidth: Int,
        screenHeight: Int,
        config: UpscaleConfig,
        maxTextureWidth: Int = 0,
        maxTextureHeight: Int = 0,
        cover: Boolean = false,
    ): Boolean {
        if (srcWidth <= 0 || srcHeight <= 0 || screenWidth <= 0 || screenHeight <= 0) return false

        return when (config.mode) {
            UpscaleMode.Off -> false
            UpscaleMode.Auto ->
                fitsEngineBudget(srcWidth, srcHeight) &&
                    fitsTexture(srcWidth, srcHeight, maxTextureWidth, maxTextureHeight) &&
                    displayScale(srcWidth, srcHeight, screenWidth, screenHeight, cover) >
                    config.autoTriggerScale
        }
    }

    /**
     * Screen pixels the page gets per source pixel.
     *
     * A fitted cell keeps the *smaller* of the two ratios: the page is scaled down until both axes
     * fit, so the tighter axis decides. A cropped cell keeps the *larger* one: the page is scaled up
     * until it covers the cell and the overflow is clipped away.
     *
     * The cropped case exists because a wide page is displayed as two half cells (ContentScale.Crop
     * in `ReaderScreen.PageImage`, matching the iOS cropImageForSplitMode). Each cell is also exactly
     * half the spread's aspect, so its width is half of what the page is painted at: passing it
     * through min() reported exactly half the painted scale, and a 1760x1300 spread enlarged to
     * ~1.8x in a 1600x2364 cell read as 0.9x and was never upscaled — while the same page without
     * the split qualified. Splitting a book therefore silently switched upscaling off for every
     * spread in it.
     */
    private fun displayScale(
        srcWidth: Int,
        srcHeight: Int,
        screenWidth: Int,
        screenHeight: Int,
        cover: Boolean,
    ): Float {
        val widthRatio = screenWidth.toFloat() / srcWidth
        val heightRatio = screenHeight.toFloat() / srcHeight
        return if (cover) max(widthRatio, heightRatio) else min(widthRatio, heightRatio)
    }

    /**
     * A page the engine cannot hold is not "not worth it" but "impossible": queueing it would
     * allocate the 2x bitmap, be refused natively and count as a failed run towards the enhancer's
     * circuit breaker — three webtoon strips in a row and the whole book loses enhancement. The
     * budget is the engine's own ([Waifu2xBridge.MAX_OUTPUT_WIDTH] and friends), so the decision
     * and the refusal can never disagree.
     */
    private fun fitsEngineBudget(srcWidth: Int, srcHeight: Int): Boolean {
        val outWidth = srcWidth * Waifu2xBridge.SCALE
        val outHeight = srcHeight * Waifu2xBridge.SCALE
        return outWidth <= Waifu2xBridge.MAX_OUTPUT_WIDTH &&
            outHeight <= Waifu2xBridge.MAX_OUTPUT_HEIGHT &&
            outWidth.toLong() * outHeight <= Waifu2xBridge.MAX_OUTPUT_PIXELS
    }

    /**
     * A 2x output that cannot fit a texture would be downscaled on draw, destroying the gain.
     * With only Auto left this is a safety net rather than a routine skip: a source small enough
     * to pass the trigger scale is far below any modern device's texture limit.
     */
    private fun fitsTexture(srcWidth: Int, srcHeight: Int, maxTextureWidth: Int, maxTextureHeight: Int): Boolean {
        if (maxTextureWidth > 0 && srcWidth * Waifu2xBridge.SCALE > maxTextureWidth) return false
        if (maxTextureHeight > 0 && srcHeight * Waifu2xBridge.SCALE > maxTextureHeight) return false
        return true
    }
}
