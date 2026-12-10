package com.kmworks.kmreader.core.local.reconcile

import com.kmworks.kmreader.core.local.db.LocalSourceKind

/**
 * Ownership rules for local source files.
 *
 * `ownsSourceFile` is false for both managed and linked sources: copying a file into app storage
 * does not make it cache, and no automatic cleanup may ever delete it. Only an explicit user
 * action (delete this managed book, remove this linked library record) may touch the source, and a
 * linked source is never touched at all.
 */
data class LocalSourcePolicy(
    val copiesIntoSandbox: Boolean,
    val ownsSourceFile: Boolean,
    val canDeleteOriginalOnUserRequest: Boolean,
) {
    companion object {
        val MANAGED = LocalSourcePolicy(
            copiesIntoSandbox = true,
            ownsSourceFile = false,
            canDeleteOriginalOnUserRequest = true,
        )
        val LINKED = LocalSourcePolicy(
            copiesIntoSandbox = false,
            ownsSourceFile = false,
            canDeleteOriginalOnUserRequest = false,
        )

        /** Unknown kinds fail closed; a new source type must opt in explicitly. */
        fun forKind(kind: String): LocalSourcePolicy? = when (kind) {
            LocalSourceKind.MANAGED -> MANAGED
            LocalSourceKind.LINKED -> LINKED
            else -> null
        }
    }
}
