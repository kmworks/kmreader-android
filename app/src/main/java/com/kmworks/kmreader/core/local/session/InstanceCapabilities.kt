package com.kmworks.kmreader.core.local.session

/**
 * Server features whose availability differs between a Komga instance and On My Device.
 * Call sites should ask a capability instead of testing `clients != null`, which is true for
 * Komga only and would silently hide local implementations later.
 */
enum class ServerFeature {
    Sse,
    ClientSettings,
    ServerLists,
    Komf,
    Trackers,
    ServerAdmin,
    ServerDownloads,
}

/**
 * What the active instance can do. This is intentionally about ownership and transport, not about
 * whether a particular screen is visible: a local instance still browses, searches and reads, but
 * it must never open a Komga request, SSE stream or server download.
 */
data class InstanceCapabilities(
    val isLocal: Boolean = false,
    val canSync: Boolean = false,
    val canDownloadOffline: Boolean = false,
    val canStreamPages: Boolean = false,
    val canManageServer: Boolean = false,
    val canManageLocalLibrary: Boolean = false,
    val canUseServerLists: Boolean = false,
    val canUseKomf: Boolean = false,
    val canUseTrackers: Boolean = false,
) {
    fun supports(feature: ServerFeature): Boolean = when (feature) {
        ServerFeature.Sse -> canSync
        ServerFeature.ClientSettings -> canSync
        ServerFeature.ServerLists -> canUseServerLists
        ServerFeature.Komf -> canUseKomf
        ServerFeature.Trackers -> canUseTrackers
        ServerFeature.ServerAdmin -> canManageServer
        ServerFeature.ServerDownloads -> canDownloadOffline
    }

    companion object {
        fun of(session: ActiveSession): InstanceCapabilities = when (session) {
            is ActiveSession.Komga -> InstanceCapabilities(
                canSync = true,
                canDownloadOffline = true,
                canStreamPages = true,
                canManageServer = session.config.isAdmin,
                canUseServerLists = true,
                canUseKomf = session.config.isAdmin,
                canUseTrackers = true,
            )
            is ActiveSession.Local -> InstanceCapabilities(
                isLocal = true,
                canManageLocalLibrary = true,
            )
            ActiveSession.SignedOut -> InstanceCapabilities()
        }
    }
}
