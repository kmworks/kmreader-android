package com.kmworks.kmreader.ui.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.data.ContentChangeBus
import com.kmworks.kmreader.core.local.db.LocalSourceScanState
import com.kmworks.kmreader.core.local.linked.LocalLinkedLibraryManager
import com.kmworks.kmreader.core.local.linked.LocalScanResult
import com.kmworks.kmreader.core.local.session.LocalInstance
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * One row of the local-libraries page.
 *
 * [name] is null for the managed shelf: its title is a translated label, and the ViewModel has no
 * context to resolve one.
 */
data class LocalLibraryRow(
    val id: String,
    val name: String?,
    val managed: Boolean,
    val bookCount: Int,
    val scanning: Boolean,
    val scanError: String?,
    val lastScanAtMs: Long?,
    /** A linked folder the user marked one-shot: no grouping by sub-directory. */
    val oneshot: Boolean = false,
)

data class LocalLibrariesUiState(
    val rows: List<LocalLibraryRow> = emptyList(),
    val loading: Boolean = true,
    val busy: Boolean = false,
    /** Outcome of the last add/rescan, shown under the rows until the next one. */
    val lastResult: LocalScanResult? = null,
    /** A failure that produced no [LocalScanResult] (the call itself threw). Never silent. */
    val failure: String? = null,
)

/**
 * Local libraries: the managed shelf (books copied in) and every linked folder.
 *
 * The page exists to answer one question the shelf cannot — *where* do these books come from — and
 * to offer the operations that belong to a folder rather than to a book: how its sub-directories
 * group, rescan it, or forget it. It is the local counterpart of the server list: a linked folder is
 * a library, not a hidden second shelf, so this is where it is created and removed.
 */
@HiltViewModel
class LocalLibrariesViewModel @Inject constructor(
    private val linked: LocalLinkedLibraryManager,
    private val contentChangeBus: ContentChangeBus,
) : ViewModel() {

    private val _state = MutableStateFlow(LocalLibrariesUiState())
    val state = _state.asStateFlow()

    init {
        refresh()
        // An import, a scan or a removal changes what these rows say. The page has no rows to patch,
        // so every change is one re-read.
        viewModelScope.launch {
            contentChangeBus.changes.collect { refresh() }
        }
    }

    fun refresh() {
        viewModelScope.launch {
            val sources = runCatching { linked.sources() }.getOrDefault(emptyList())
            val scanning = linked.scanning.value
            val managedSource = sources.firstOrNull { it.libraryId == LocalInstance.DEFAULT_LIBRARY_ID }
            val rows = buildList {
                // The managed shelf always exists as a destination even before the first import, so
                // its row is synthesised when the catalog has not written a source row yet.
                add(
                    LocalLibraryRow(
                        id = LocalInstance.DEFAULT_LIBRARY_ID,
                        name = managedSource?.displayName,
                        managed = true,
                        bookCount = runCatching {
                            linked.bookCount(LocalInstance.DEFAULT_LIBRARY_ID)
                        }.getOrDefault(0),
                        scanning = false,
                        scanError = null,
                        lastScanAtMs = null,
                    ),
                )
                sources.forEach { source ->
                    if (source.libraryId == LocalInstance.DEFAULT_LIBRARY_ID) return@forEach
                    add(
                        LocalLibraryRow(
                            id = source.libraryId,
                            name = source.displayName,
                            managed = false,
                            bookCount = runCatching { linked.bookCount(source.libraryId) }
                                .getOrDefault(0),
                            scanning = source.libraryId in scanning ||
                                source.scanState == LocalSourceScanState.SCANNING,
                            scanError = source.scanError.takeIf {
                                source.scanState == LocalSourceScanState.FAILED
                            },
                            lastScanAtMs = source.lastScanAtMs,
                            oneshot = source.oneshotLibrary,
                        ),
                    )
                }
            }
            _state.update { it.copy(rows = rows, loading = false) }
        }
    }

    fun addFolder(uri: Uri) {
        _state.update { it.copy(busy = true, lastResult = null, failure = null) }
        viewModelScope.launch {
            // Swallowing the exception left the page looking as if the button did nothing at all;
            // an unwritable grant or a provider that rejects the tree must say so.
            val outcome = runCatching { linked.addTree(uri) }
            _state.update {
                it.copy(
                    busy = false,
                    lastResult = outcome.getOrNull(),
                    failure = outcome.exceptionOrNull()?.let { error ->
                        error.message ?: error.javaClass.simpleName
                    },
                )
            }
            refresh()
        }
    }

    fun rescan(libraryId: String) {
        _state.update { it.copy(busy = true, lastResult = null, failure = null) }
        viewModelScope.launch {
            val outcome = runCatching { linked.scan(libraryId) }
            _state.update {
                it.copy(
                    busy = false,
                    lastResult = outcome.getOrNull(),
                    failure = outcome.exceptionOrNull()?.let { error ->
                        error.message ?: error.javaClass.simpleName
                    },
                )
            }
            refresh()
        }
    }

    /**
     * Flips the folder between "sub-directory = series" and "every file is a one-shot".
     *
     * Nothing is re-read: the catalog already knows which directory each book sits in, so the
     * grouping is recomputed from the rows (see `LocalLinkedLibraryManager.setOneshot`).
     */
    fun setOneshot(libraryId: String, oneshot: Boolean) {
        _state.update { it.copy(busy = true, lastResult = null, failure = null) }
        viewModelScope.launch {
            val outcome = runCatching { linked.setOneshot(libraryId, oneshot) }
            _state.update {
                it.copy(
                    busy = false,
                    lastResult = outcome.getOrNull(),
                    failure = outcome.exceptionOrNull()?.let { error ->
                        error.message ?: error.javaClass.simpleName
                    },
                )
            }
            refresh()
        }
    }

    fun remove(libraryId: String) {
        _state.update { it.copy(busy = true, lastResult = null) }
        viewModelScope.launch {
            runCatching { linked.remove(libraryId) }
            _state.update { it.copy(busy = false) }
            refresh()
        }
    }
}

@Composable
fun LocalLibrariesScreen(
    onBack: () -> Unit,
    viewModel: LocalLibrariesViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var pendingRemoval by remember { mutableStateOf<LocalLibraryRow?>(null) }
    // The system picker is the only way to obtain a tree grant, and the persisted permission it
    // returns is what lets the catalog survive a restart.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) viewModel.addFolder(uri)
    }
    val managedLabel = stringResource(R.string.local_libraries_managed)

    SettingsScaffold(
        title = stringResource(R.string.settings_local_libraries_title),
        onBack = onBack,
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            item {
                Text(
                    text = stringResource(R.string.local_libraries_intro),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(state.rows, key = { it.id }) { row ->
                val title = row.name ?: managedLabel
                if (row.managed) {
                    SettingsSection(footer = stringResource(R.string.local_libraries_managed_subtitle)) {
                        SettingsValueRow(
                            title = title,
                            value = stringResource(R.string.local_libraries_books, row.bookCount),
                        )
                    }
                } else {
                    SettingsSection(title = title, footer = sectionFooter(row)) {
                        SettingsSwitchRow(
                            title = stringResource(R.string.local_libraries_oneshot),
                            subtitle = stringResource(R.string.local_libraries_oneshot_subtitle),
                            checked = row.oneshot,
                            enabled = !state.busy && !row.scanning,
                            onCheckedChange = { viewModel.setOneshot(row.id, it) },
                        )
                        SettingsRowDivider()
                        SettingsMenuRow(
                            title = stringResource(R.string.local_libraries_rescan),
                            subtitle = row.lastScanAtMs?.let {
                                stringResource(R.string.local_libraries_last_scan, formatScanTime(it))
                            },
                            icon = Icons.Outlined.Refresh,
                            onClick = { viewModel.rescan(row.id) },
                        )
                        SettingsRowDivider()
                        SettingsDangerRow(
                            text = stringResource(R.string.local_libraries_remove),
                            icon = Icons.Outlined.Delete,
                            enabled = !state.busy && !row.scanning,
                            onClick = { pendingRemoval = row },
                        )
                    }
                }
            }
            item {
                SettingsSection(
                    footer = state.failure?.let { stringResource(R.string.local_libraries_failed, it) }
                        ?: state.lastResult?.let { describe(it) }
                        ?: if (state.rows.size <= 1) stringResource(R.string.local_libraries_empty) else null,
                ) {
                    SettingsMenuRow(
                        title = stringResource(R.string.local_libraries_add),
                        icon = Icons.Outlined.CreateNewFolder,
                        onClick = { picker.launch(null) },
                    )
                }
            }
        }
    }

    pendingRemoval?.let { row ->
        AlertDialog(
            onDismissRequest = { pendingRemoval = null },
            title = {
                Text(stringResource(R.string.local_libraries_remove_title, row.name.orEmpty()))
            },
            text = { Text(stringResource(R.string.local_libraries_remove_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.remove(row.id)
                        pendingRemoval = null
                    },
                ) {
                    Text(stringResource(R.string.local_libraries_remove))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRemoval = null }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}

/** A failed scan says what happened and what to do about it; a running one says it is running. */
@Composable
private fun sectionFooter(row: LocalLibraryRow): String? = when {
    row.scanError != null -> buildString {
        append(stringResource(R.string.local_libraries_failed, row.scanError))
        append(' ')
        append(stringResource(R.string.local_libraries_grant_lost))
    }
    row.scanning -> stringResource(R.string.local_libraries_scanning)
    else -> null
}

/**
 * What a scan did. The skipped count matters: a folder whose files are all unreadable or in a format
 * the importer does not take otherwise reads as "0 added, 0 removed" — the same message as a folder
 * that is genuinely empty.
 */
@Composable
private fun describe(result: LocalScanResult): String = if (result.failed) {
    stringResource(R.string.local_libraries_failed, result.error.orEmpty())
} else {
    buildString {
        append(stringResource(R.string.local_libraries_scan_result, result.added, result.removed))
        if (result.skipped > 0) {
            append(' ')
            append(stringResource(R.string.local_libraries_scan_skipped, result.skipped))
        }
    }
}

private fun formatScanTime(epochMs: Long): String = runCatching {
    DateTimeFormatter.ofPattern("MM-dd HH:mm")
        .withZone(ZoneId.systemDefault())
        .format(Instant.ofEpochMilli(epochMs))
}.getOrDefault("—")
