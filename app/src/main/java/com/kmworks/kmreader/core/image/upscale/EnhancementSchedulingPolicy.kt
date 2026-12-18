package com.kmworks.kmreader.core.image.upscale

/** Pure scheduling rules, kept separate from the native worker so they can be tested on the JVM. */
internal object EnhancementSchedulingPolicy {
    const val MAX_PENDING_TASKS = 6
    const val MAX_PENDING_PRELOADS = 3
    const val SLOW_MAX_PENDING_PRELOADS = 1

    /** A slow device gets useful look-ahead without building a multi-page native backlog. */
    fun preloadAhead(configured: Int, isSlow: Boolean): Int =
        if (isSlow) configured.coerceIn(0, SLOW_MAX_PENDING_PRELOADS) else configured.coerceAtLeast(0)

    fun canAdmitPreload(preloadCount: Int, totalCount: Int, isSlow: Boolean): Boolean {
        val preloadLimit = if (isSlow) SLOW_MAX_PENDING_PRELOADS else MAX_PENDING_PRELOADS
        return preloadCount < preloadLimit && totalCount < MAX_PENDING_TASKS
    }

    /** Only queued tasks are offered to this rule; running native work is never cancelled. */
    fun shouldCancelQueued(key: String, retainedKeys: Set<String>): Boolean = key !in retainedKeys

    /** A page can be visible and inside the preload range at once; its strongest role always wins. */
    fun mergePriority(current: Int?, incoming: Int): Int = maxOf(current ?: incoming, incoming)

    /**
     * Visible work always wins. Otherwise alternate foreground (normally adjacent-page) and preload
     * work: a continuous stream of adjacent compositions must not starve every background page.
     */
    fun shouldSelectPreload(
        lastPriority: Int?,
        hasVisible: Boolean,
        hasForeground: Boolean,
        backgroundPaused: Boolean,
    ): Boolean {
        if (backgroundPaused || hasVisible) return false
        if (!hasForeground) return true
        return lastPriority != null && lastPriority > ImageEnhancer.PRIORITY_PRELOAD
    }
}
