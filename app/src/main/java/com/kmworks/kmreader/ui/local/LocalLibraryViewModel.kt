package com.kmworks.kmreader.ui.local

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kmworks.kmreader.core.data.toUiBook
import com.kmworks.kmreader.core.local.catalog.LocalCatalogRepository
import com.kmworks.kmreader.core.local.db.LocalImportJobEntity
import com.kmworks.kmreader.core.local.db.LocalImportState
import com.kmworks.kmreader.core.local.importer.LocalImportManager
import com.kmworks.kmreader.core.network.ServerConfigStore
import com.kmworks.kmreader.data.Book
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** User-visible problems of the shelf; the screen owns the wording (both locales). */
enum class LocalLibraryMessage { Unsupported, Partial, DeleteFailed }

/** On My Device shelf state: the catalog plus whatever the import queue is doing. */
data class LocalLibraryUiState(
    val loading: Boolean = true,
    val books: List<Book> = emptyList(),
    /** True while at least one import is copying/validating/committing. */
    val importing: Boolean = false,
    val importCurrent: String? = null,
    val failedImports: List<LocalImportJobEntity> = emptyList(),
    /** A saved Komga instance exists, so the shelf can offer the way back. */
    val canSwitchToServer: Boolean = false,
    /** The last user-visible import problem (unsupported file, unreadable source, …). */
    val message: LocalLibraryMessage? = null,
)

/**
 * The On My Device shelf. Everything it shows comes from `kmreader_local.db`; nothing here ever asks
 * a server, so the screen behaves the same in airplane mode and while a Komga instance is saved.
 *
 * Imports are fired at [LocalImportManager] and the shelf reloads when the queue drains: the queue is
 * the source of truth for progress, the catalog for content.
 */
@HiltViewModel
class LocalLibraryViewModel @Inject constructor(
    private val catalog: LocalCatalogRepository,
    private val importer: LocalImportManager,
    private val configStore: ServerConfigStore,
) : ViewModel() {

    private val _state = MutableStateFlow(LocalLibraryUiState())
    val state: StateFlow<LocalLibraryUiState> = _state.asStateFlow()

    init {
        refresh()
        // A job that was interrupted by a kill is re-queued the moment the shelf opens: the user sees
        // it continue instead of a row that silently stays "copying" forever.
        viewModelScope.launch(Dispatchers.IO) { importer.recoverInterrupted() }
        viewModelScope.launch {
            importer.progress.collect { progress ->
                _state.value = _state.value.copy(
                    importing = progress.running,
                    importCurrent = progress.current,
                )
                if (!progress.running) refresh()
            }
        }
    }

    fun refresh() {
        viewModelScope.launch {
            val snapshot = withContext(Dispatchers.IO) {
                ShelfSnapshot(
                    books = catalog.books().map { it.toUiBook() },
                    failed = catalog.importJobs().filter { it.state == LocalImportState.FAILED },
                    canSwitchToServer = configStore.config.first()?.isConfigured == true,
                )
            }
            _state.value = _state.value.copy(
                loading = false,
                books = snapshot.books,
                failedImports = snapshot.failed,
                canSwitchToServer = snapshot.canSwitchToServer,
            )
        }
    }

    private data class ShelfSnapshot(
        val books: List<Book>,
        val failed: List<LocalImportJobEntity>,
        val canSwitchToServer: Boolean,
    )

    fun import(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            var accepted = 0
            var rejected = 0
            uris.forEach { uri ->
                if (importer.enqueue(uri) != null) accepted++ else rejected++
            }
            if (rejected > 0) {
                _state.value = _state.value.copy(
                    message = if (accepted == 0) LocalLibraryMessage.Unsupported else LocalLibraryMessage.Partial,
                )
            }
        }
    }

    fun retry(jobId: String) {
        importer.retry(jobId)
    }

    /**
     * Delete from the device. The reconciler removes the original first, so a book that cannot be
     * deleted keeps its row and stays visible instead of turning into an unreachable file.
     */
    fun delete(book: Book) {
        viewModelScope.launch(Dispatchers.IO) {
            val dtoId = com.kmworks.kmreader.core.data.DetailIdRegistry.bookDtoId(book.id) ?: return@launch
            val deleted = catalog.deleteBook(dtoId)
            if (!deleted) _state.value = _state.value.copy(message = LocalLibraryMessage.DeleteFailed)
            refresh()
        }
    }

    /** Leave On My Device for the saved server. The local library is untouched. */
    fun switchToServer() {
        viewModelScope.launch {
            val config = configStore.config.first() ?: return@launch
            configStore.save(config)
        }
    }

    fun consumeMessage() {
        _state.value = _state.value.copy(message = null)
    }
}
