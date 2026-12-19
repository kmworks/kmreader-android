package com.kmworks.kmreader.ui.library

/** Identity and generation of one options restore. Main-thread confined by LibraryViewModel. */
internal data class OptionsRestoreToken(
    val instance: String,
    val generation: Long,
)

/**
 * Prevents a slower restore of the previous instance from becoming ready after a newer session.
 * The ViewModel mirrors [readyInstance] into its query-gate StateFlow only after publishing both panels.
 */
internal class LibraryOptionsRestoreTracker {
    private var generation = 0L
    private var active: OptionsRestoreToken? = null

    var readyInstance: String? = null
        private set

    fun begin(instance: String): OptionsRestoreToken {
        val token = OptionsRestoreToken(instance, ++generation)
        active = token
        readyInstance = null
        return token
    }

    fun complete(token: OptionsRestoreToken): Boolean {
        if (active != token) return false
        readyInstance = token.instance
        return true
    }
}
