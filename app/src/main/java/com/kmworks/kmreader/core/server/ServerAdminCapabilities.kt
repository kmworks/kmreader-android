package com.kmworks.kmreader.core.server

/**
 * Semantic capabilities of the active Komga session. Local-only instances deliberately do not exist
 * on Android yet, so these are derived solely from instance identity, account role and reachability.
 */
data class ServerAdminCapabilities(
    val instanceKey: String,
    val isAdmin: Boolean,
    val isOnline: Boolean,
) {
    /** Server information and administration surfaces available to this account. */
    val canManageServer: Boolean get() = instanceKey.isNotEmpty() && isAdmin

    /** Network operations such as refresh, task/session actions and media maintenance. */
    val canAdministerOnline: Boolean get() = canManageServer && isOnline
}
