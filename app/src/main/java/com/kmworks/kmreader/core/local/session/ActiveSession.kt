package com.kmworks.kmreader.core.local.session

import com.kmworks.kmreader.core.network.ServerConfig

/**
 * The device-only library is a fixed instance, not a server connection. Its id never changes and
 * never travels between devices; it only namespaces local rows and caches on this install.
 *
 * The stable UUID mirrors the Apple Local Mode identity. It is deliberately not derived from a
 * path or an account: revoking a SAF directory must not create a second local instance.
 */
object LocalInstance {
    const val ID = "00000000-0000-0000-0000-000000000001"
    const val DEFAULT_LIBRARY_ID = "local-default"

    /**
     * Cache namespace of the local instance. Shaped like a Komga namespace so the existing
     * per-instance cache and preference helpers can use it unchanged, but it can never collide
     * with a real `baseUrl#username` pair.
     */
    fun cacheNamespace(instanceId: String = ID): String = "local#$instanceId"
}

/**
 * Explicit active instance. A blank Komga configuration no longer doubles as "signed out":
 * Local Mode is a signed-in state without a server, and signing out must not erase either side.
 */
sealed interface ActiveSession {
    /** A configured Komga session. Credentials stay in the server config store. */
    data class Komga(val config: ServerConfig) : ActiveSession

    /** On My Device. The id is fixed by [LocalInstance]; no Komga client may be built for it. */
    data class Local(val instanceId: String = LocalInstance.ID) : ActiveSession

    /** No active instance: the login screen is the only valid destination. */
    data object SignedOut : ActiveSession

    val isSignedIn: Boolean
        get() = this is Komga || this is Local

    /** Namespace for per-instance caches and state, or null while signed out. */
    val cacheNamespace: String?
        get() = when (this) {
            is Komga -> config.cacheNamespace
            is Local -> LocalInstance.cacheNamespace(instanceId)
            SignedOut -> null
        }
}
