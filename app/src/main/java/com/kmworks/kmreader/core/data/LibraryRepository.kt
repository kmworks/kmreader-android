package com.kmworks.kmreader.core.data

import com.kmworks.kmreader.core.api.model.LibraryDto
import com.kmworks.kmreader.core.local.catalog.LocalCatalogRepository
import com.kmworks.kmreader.core.local.session.ActiveSession
import com.kmworks.kmreader.core.network.SessionManager
import javax.inject.Inject
import javax.inject.Singleton

/** Libraries of the current instance; empty without a session. */
@Singleton
class LibraryRepository @Inject constructor(
    private val sessionManager: SessionManager,
    private val localCatalog: LocalCatalogRepository,
) {

    /**
     * Libraries of the current instance; empty without a session, throws on network/HTTP failure.
     *
     * On My Device answers with the managed library plus each linked folder, so the scope picker,
     * the library cards and every "libraryIds" filter keep working without a server.
     */
    suspend fun libraries(): List<LibraryDto> {
        if (sessionManager.activeSession.value is ActiveSession.Local) {
            return localCatalog.libraries()
        }
        val api = sessionManager.clients.value?.libraries ?: return emptyList()
        return api.getLibraries().awaitBodyOrThrow().orEmpty()
    }
}
