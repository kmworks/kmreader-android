package com.kmworks.kmreader.core.image.upscale

import com.kmworks.kmreader.ui.reader.DenoiseLevel
import com.kmworks.kmreader.ui.reader.UpscalePrecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EnhancementSchedulingPolicyTest {

    @Test
    fun `slow device keeps one page of look-ahead instead of disabling preload`() {
        assertEquals(3, EnhancementSchedulingPolicy.preloadAhead(configured = 3, isSlow = false))
        assertEquals(1, EnhancementSchedulingPolicy.preloadAhead(configured = 3, isSlow = true))
        assertEquals(1, EnhancementSchedulingPolicy.preloadAhead(configured = 5, isSlow = true))
        assertEquals(0, EnhancementSchedulingPolicy.preloadAhead(configured = 0, isSlow = true))
    }

    @Test
    fun `preload admission has independent background and total queue budgets`() {
        assertTrue(
            EnhancementSchedulingPolicy.canAdmitPreload(
                preloadCount = 2,
                totalCount = 4,
                isSlow = false,
            ),
        )
        assertFalse(
            EnhancementSchedulingPolicy.canAdmitPreload(
                preloadCount = 3,
                totalCount = 3,
                isSlow = false,
            ),
        )
        assertFalse(
            EnhancementSchedulingPolicy.canAdmitPreload(
                preloadCount = 0,
                totalCount = EnhancementSchedulingPolicy.MAX_PENDING_TASKS,
                isSlow = false,
            ),
        )
    }

    @Test
    fun `slow device admits only one background task`() {
        assertTrue(
            EnhancementSchedulingPolicy.canAdmitPreload(
                preloadCount = 0,
                totalCount = 3,
                isSlow = true,
            ),
        )
        assertFalse(
            EnhancementSchedulingPolicy.canAdmitPreload(
                preloadCount = 1,
                totalCount = 3,
                isSlow = true,
            ),
        )
    }

    @Test
    fun `visible work always beats background work`() {
        assertFalse(
            EnhancementSchedulingPolicy.shouldSelectPreload(
                lastPriority = ImageEnhancer.PRIORITY_ADJACENT,
                hasVisible = true,
                hasForeground = true,
                backgroundPaused = false,
            ),
        )
    }

    @Test
    fun `adjacent and background tasks alternate instead of starving preload`() {
        assertTrue(
            EnhancementSchedulingPolicy.shouldSelectPreload(
                lastPriority = ImageEnhancer.PRIORITY_ADJACENT,
                hasVisible = false,
                hasForeground = true,
                backgroundPaused = false,
            ),
        )
        assertFalse(
            EnhancementSchedulingPolicy.shouldSelectPreload(
                lastPriority = ImageEnhancer.PRIORITY_PRELOAD,
                hasVisible = false,
                hasForeground = true,
                backgroundPaused = false,
            ),
        )
    }

    @Test
    fun `idle foreground queue permits preload but interaction pause does not`() {
        assertTrue(
            EnhancementSchedulingPolicy.shouldSelectPreload(
                lastPriority = ImageEnhancer.PRIORITY_PRELOAD,
                hasVisible = false,
                hasForeground = false,
                backgroundPaused = false,
            ),
        )
        assertFalse(
            EnhancementSchedulingPolicy.shouldSelectPreload(
                lastPriority = ImageEnhancer.PRIORITY_ADJACENT,
                hasVisible = false,
                hasForeground = false,
                backgroundPaused = true,
            ),
        )
    }

    @Test
    fun `only queued keys outside the active window are cancelled`() {
        val retained = setOf("visible", "adjacent", "preload")
        assertFalse(EnhancementSchedulingPolicy.shouldCancelQueued("visible", retained))
        assertFalse(EnhancementSchedulingPolicy.shouldCancelQueued("preload", retained))
        assertTrue(EnhancementSchedulingPolicy.shouldCancelQueued("old-page", retained))
        assertTrue(EnhancementSchedulingPolicy.shouldCancelQueued("old-page", emptySet()))
    }

    @Test
    fun `window membership uses the enhancement task key rather than the raw URL`() {
        val url = "file:/book/pages/00001.img"
        val taskKey = EnhancementCache.cacheKey(url, DenoiseLevel.Low, UpscalePrecision.Auto)
        val retainedKeys = setOf(taskKey)

        assertFalse(EnhancementSchedulingPolicy.shouldCancelQueued(taskKey, retainedKeys))
        assertTrue(EnhancementSchedulingPolicy.shouldCancelQueued(url, retainedKeys))
        assertFalse(taskKey == url)
    }

    @Test
    fun `overlapping preload never demotes visible or adjacent pages`() {
        assertEquals(
            ImageEnhancer.PRIORITY_VISIBLE,
            EnhancementSchedulingPolicy.mergePriority(
                ImageEnhancer.PRIORITY_VISIBLE,
                ImageEnhancer.PRIORITY_PRELOAD,
            ),
        )
        assertEquals(
            ImageEnhancer.PRIORITY_ADJACENT,
            EnhancementSchedulingPolicy.mergePriority(
                ImageEnhancer.PRIORITY_ADJACENT,
                ImageEnhancer.PRIORITY_PRELOAD,
            ),
        )
        assertEquals(
            ImageEnhancer.PRIORITY_PRELOAD,
            EnhancementSchedulingPolicy.mergePriority(null, ImageEnhancer.PRIORITY_PRELOAD),
        )
    }
}
