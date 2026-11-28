package com.kmworks.kmreader.core.image.upscale

import com.kmworks.kmreader.ui.reader.DenoiseLevel
import com.kmworks.kmreader.ui.reader.UpscaleMode
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Trigger-decision contract: Off never upscales; Auto upscales only pages the screen would enlarge
 * by more than the trigger scale (iOS ReaderUpscaleDecision semantics), never past the engine's
 * output budget or the texture limit, and measures a cropped spread half by the scale it is
 * actually painted at.
 */
class UpscaleDecisionTest {

    private val auto = UpscaleConfig(mode = UpscaleMode.Auto, denoise = DenoiseLevel.Low)
    private val off = auto.copy(mode = UpscaleMode.Off)

    @Test
    fun `off never upscales`() {
        assertFalse(UpscaleDecision.shouldUpscale(400, 600, 1200, 2400, off))
    }

    @Test
    fun `auto upscales low-resolution pages enlarged on screen`() {
        // 400x600 page on a 1200x2400 screen: display scale 3.0, well past the 1.05 default.
        assertTrue(UpscaleDecision.shouldUpscale(400, 600, 1200, 2400, auto))
    }

    @Test
    fun `auto leaves pages at or below the trigger scale alone`() {
        // Display scale exactly 1.0: the screen is not enlarging the page at all.
        assertFalse(UpscaleDecision.shouldUpscale(1200, 2400, 1200, 2400, auto))
        // 1.04 is below the 1.05 default (iOS compares strictly greater).
        assertFalse(UpscaleDecision.shouldUpscale(1150, 2300, 1200, 2400, auto))
        // High-resolution pages displayed below the trigger scale are not reprocessed.
        assertFalse(UpscaleDecision.shouldUpscale(1600, 2400, 1200, 2400, auto))
    }

    @Test
    fun `auto honors a custom trigger scale`() {
        // 800x1200 on 1200x2400: required scale is exactly 1.5, so the result depends only on the
        // threshold — the default upscales it, the top of the iOS slider does not.
        assertTrue(UpscaleDecision.shouldUpscale(800, 1200, 1200, 2400, auto))
        assertTrue(UpscaleDecision.shouldUpscale(800, 1200, 1200, 2400, auto.copy(autoTriggerScale = 1.2f)))
        assertFalse(UpscaleDecision.shouldUpscale(800, 1200, 1200, 2400, auto.copy(autoTriggerScale = 1.5f)))
    }

    @Test
    fun `texture limit rejects a 2x output that could not be drawn`() {
        // Independent of the ratio check and of the engine budget: 1600x1200 is 3200x2400 when
        // upscaled, which fits an 8192-px texture but not a 2048-px one. The display size is
        // synthetic — no real screen is this large.
        assertFalse(
            UpscaleDecision.shouldUpscale(
                1600, 1200, 3200, 2400, auto,
                maxTextureWidth = 2048, maxTextureHeight = 2048,
            ),
        )
        assertTrue(
            UpscaleDecision.shouldUpscale(
                1600, 1200, 3200, 2400, auto,
                maxTextureWidth = 8192, maxTextureHeight = 8192,
            ),
        )
    }

    @Test
    fun `engine output budget rejects a page no run could produce`() {
        // A webtoon strip is inside the budget: 720x5632 -> 1440x11264, about 16 MP.
        assertTrue(UpscaleDecision.shouldUpscale(720, 5632, 1600, 12507, auto))
        // 2x of a tall page is banded, but the output bitmap still has to fit: 1500x8000 would be
        // 3000x16000, past the pixel budget, so the page is never queued (a queued one would fail
        // natively and feed the circuit breaker).
        assertFalse(UpscaleDecision.shouldUpscale(1500, 8000, 3000, 16000, auto))
        // Wider than one fused pass, which is the width cap: 2500x1120 -> 5000x2240.
        assertFalse(UpscaleDecision.shouldUpscale(2500, 1120, 3000, 1344, auto))
    }

    @Test
    fun `cropped half of a spread is measured by the painted scale`() {
        // A 1760x1300 spread split into two cells: the cell is 1600x2364 and the page is painted
        // with ContentScale.Crop, so it is drawn at 2364/1300 = 1.8x even though the cell width
        // alone reads 1600/1760 = 0.9x. Fitted (unsplit) the page lands in a 1600x1182 cell at 0.9x.
        assertFalse(UpscaleDecision.shouldUpscale(1760, 1300, 1600, 1182, auto))
        assertTrue(UpscaleDecision.shouldUpscale(1760, 1300, 1600, 2364, auto, cover = true))
        // The cropped scale is the larger ratio in both directions, not tied to the long axis.
        assertFalse(UpscaleDecision.shouldUpscale(2000, 1479, 1600, 2366, auto))
        assertTrue(UpscaleDecision.shouldUpscale(2000, 1479, 1600, 2366, auto, cover = true))
    }

    @Test
    fun `invalid dimensions never upscale`() {
        assertFalse(UpscaleDecision.shouldUpscale(0, 600, 1200, 2400, auto))
        assertFalse(UpscaleDecision.shouldUpscale(400, 600, 0, 2400, auto))
    }
}
