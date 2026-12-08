package com.kmworks.kmreader.ui.server

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.api.model.BookDto
import com.kmworks.kmreader.core.api.model.PageHashKnownDto
import com.kmworks.kmreader.core.api.model.PageHashMatchDto
import com.kmworks.kmreader.core.api.model.PageHashUnknownDto
import com.kmworks.kmreader.core.data.ImageLoaderEntryPoint
import com.kmworks.kmreader.core.data.StableIds
import com.kmworks.kmreader.core.data.toUiBook
import com.kmworks.kmreader.ui.components.AppChoiceChip
import com.kmworks.kmreader.ui.components.AppModalDialog
import com.kmworks.kmreader.ui.components.AppSecondaryButton
import com.kmworks.kmreader.ui.components.AppTabBar
import com.kmworks.kmreader.ui.components.BatchSelectionToolbar
import com.kmworks.kmreader.ui.components.BookListRow
import com.kmworks.kmreader.ui.components.ConfirmDeleteDialog
import com.kmworks.kmreader.ui.components.MiuixPanelHeader
import com.kmworks.kmreader.ui.components.mediaStatusDetailLabel
import com.kmworks.kmreader.ui.detail.BookBatchEditSheet
import com.kmworks.kmreader.ui.detail.BookBatchMetadataRow
import com.kmworks.kmreader.ui.lists.AddToListSheet
import com.kmworks.kmreader.ui.lists.ListSelection
import com.kmworks.kmreader.ui.theme.AppUiStyle
import com.kmworks.kmreader.ui.theme.LocalAppUiStyle
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Icon as MiuixIcon
import top.yukonga.miuix.kmp.basic.IconButton as MiuixIconButton
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.theme.MiuixTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaManagementScreen(
    onBack: () -> Unit,
    viewModel: MediaManagementViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val batchState by viewModel.batchState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val actionMarkRead = stringResource(R.string.book_mark_read)
    val actionMarkUnread = stringResource(R.string.book_mark_unread)
    val actionEditMetadata = stringResource(R.string.menu_edit_metadata)
    val actionAddToReadList = stringResource(R.string.menu_add_to_read_list)
    val actionDeleteFiles = stringResource(R.string.selection_delete_files)

    // Null means selection is off; an empty set means it is on with no checked rows. Like iOS,
    // selection belongs to this page and Select All covers only the currently loaded window.
    var selectedIds by remember { mutableStateOf<Set<Int>?>(null) }
    var batchAddOpen by remember { mutableStateOf(false) }
    var batchEditOpen by remember { mutableStateOf(false) }
    var batchDeleteOpen by remember { mutableStateOf(false) }
    var batchBookRows by remember { mutableStateOf<List<BookBatchMetadataRow>>(emptyList()) }

    fun closeSelection() {
        selectedIds = null
        batchAddOpen = false
        batchEditOpen = false
        batchDeleteOpen = false
        batchBookRows = emptyList()
    }

    val reportActionFailure: (String) -> Unit = { action ->
        scope.launch {
            @Suppress("LocalContextGetResourceValueCall")
            snackbarHostState.showSnackbar(
                context.getString(R.string.common_action_failed_retry, action),
            )
        }
    }

    val loadedIds = if (state.section == MediaSection.MissingPosters) {
        viewModel.loadedBookIds()
    } else {
        emptyList()
    }
    LaunchedEffect(state.instanceKey, state.section) { closeSelection() }
    LaunchedEffect(loadedIds) {
        val visibleIds = loadedIds.toSet()
        selectedIds = selectedIds?.let { it.intersect(visibleIds) }
    }
    val canEnterSelection = selectedIds == null &&
        state.section == MediaSection.MissingPosters &&
        state.canAdministerOnline &&
        state.books.isNotEmpty() &&
        !batchState.isRunning

    LaunchedEffect(state.section, state.canAdministerOnline, batchState.isRunning) {
        if (!batchState.isRunning &&
            (state.section != MediaSection.MissingPosters || !state.canAdministerOnline)
        ) {
            closeSelection()
        }
    }

    // Resource-backed legacy actions stay configuration-aware; batch outcomes arrive already formatted
    // with per-id counts and diagnostics. Preferring one channel prevents duplicate snackbars.
    val message = state.messageText ?: state.messageRes?.let { stringResource(it) }
    LaunchedEffect(message) {
        message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.consumeMessage()
    }

    BackHandler(onBack = onBack)

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            AdminTopAppBar(
                title = stringResource(R.string.server_admin_media),
                onBack = onBack,
                actions = {
                    if (canEnterSelection) {
                        if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
                            MiuixIconButton(onClick = { selectedIds = emptySet() }) {
                                MiuixIcon(
                                    Icons.Outlined.CheckCircle,
                                    contentDescription = stringResource(R.string.detail_multi_select),
                                )
                            }
                        } else {
                            IconButton(onClick = { selectedIds = emptySet() }) {
                                Icon(
                                    Icons.Outlined.CheckCircle,
                                    contentDescription = stringResource(R.string.detail_multi_select),
                                )
                            }
                        }
                    }
                },
            )
        },
        bottomBar = {
            selectedIds?.let { selection ->
                if (state.section == MediaSection.MissingPosters) {
                    BatchSelectionToolbar(
                        selectedCount = selection.size,
                        totalCount = loadedIds.size,
                        overallTotalCount = state.booksTotal,
                        operationState = batchState,
                        addToListLabel = stringResource(R.string.menu_add_to_read_list),
                        onSelectAll = {
                            selectedIds = if (selection.size == loadedIds.size && loadedIds.isNotEmpty()) {
                                emptySet()
                            } else {
                                loadedIds.toSet()
                            }
                        },
                        onMarkRead = {
                            val started = viewModel.markSelected(selection, read = true) { failed ->
                                selectedIds = failed.takeIf { it.isNotEmpty() }
                            }
                            if (!started) {
                                reportActionFailure(actionMarkRead)
                            }
                        },
                        onMarkUnread = {
                            val started = viewModel.markSelected(selection, read = false) { failed ->
                                selectedIds = failed.takeIf { it.isNotEmpty() }
                            }
                            if (!started) {
                                reportActionFailure(actionMarkUnread)
                            }
                        },
                        onAddToList = {
                            if (selection.isNotEmpty()) {
                                viewModel.refreshReadLists()
                                batchAddOpen = true
                            }
                        },
                        onEditMetadata = {
                            if (selection.isNotEmpty()) {
                                val rows = viewModel.selectedBookMetadataRows(selection)
                                if (rows.size == selection.size) {
                                    batchBookRows = rows
                                    batchEditOpen = true
                                } else {
                                    reportActionFailure(actionEditMetadata)
                                }
                            }
                        },
                        onDeleteFiles = if (state.isAdmin) {
                            { if (selection.isNotEmpty()) batchDeleteOpen = true }
                        } else {
                            null
                        },
                        onCancel = ::closeSelection,
                    )
                }
            }
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (!state.isAdmin) {
                CenteredMessage(R.string.server_admin_admin_required)
                return@Column
            }
            SectionChips(state.section) { section ->
                if (!batchState.isRunning && section != state.section) {
                    closeSelection()
                    viewModel.select(section)
                }
            }
            MediaFilterBar(state, viewModel)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Box(Modifier.fillMaxSize()) {
                when {
                    state.loading -> AdminLoading(
                        modifier = Modifier.align(Alignment.Center),
                    )
                    else -> MediaList(
                        state = state,
                        viewModel = viewModel,
                        selectedIds = selectedIds,
                        onToggleSelected = { id ->
                            if (!batchState.isRunning) {
                                selectedIds = selectedIds?.let { selected ->
                                    if (id in selected) selected - id else selected + id
                                }
                            }
                        },
                    )
                }
            }
        }
    }

    if (batchAddOpen && state.section == MediaSection.MissingPosters) {
        val ids = selectedIds.orEmpty()
        AddToListSheet(
            collections = emptyList(),
            readLists = state.readLists,
            alreadyInIds = viewModel.listsAlreadyContaining(ids),
            selection = ListSelection(bookIds = loadedIds.filter { it in ids }),
            onCreateReadList = viewModel::createReadListEntry,
            onSelect = { entry ->
                val started = viewModel.addSelectedBooksToReadList(entry, ids) { ok ->
                    if (ok) selectedIds = null
                }
                if (!started) {
                    reportActionFailure(actionAddToReadList)
                }
                batchAddOpen = false
            },
            onDismiss = { batchAddOpen = false },
        )
    }

    if (batchEditOpen && batchBookRows.isNotEmpty()) {
        val ids = selectedIds.orEmpty()
        BookBatchEditSheet(
            books = batchBookRows,
            saving = batchState.isRunning,
            completedCount = batchState.completedCount,
            totalCount = if (batchState.isRunning) batchState.totalCount else batchBookRows.size,
            onSave = { bodies ->
                val started = viewModel.updateSelectedBookMetadata(ids, bodies) { failed ->
                    selectedIds = failed.takeIf { it.isNotEmpty() }
                    batchEditOpen = false
                }
                if (!started) {
                    reportActionFailure(actionEditMetadata)
                    batchEditOpen = false
                }
            },
            onDismiss = { batchEditOpen = false },
        )
    }

    if (batchDeleteOpen) {
        val ids = selectedIds.orEmpty()
        ConfirmDeleteDialog(
            title = stringResource(R.string.selection_delete_books_title),
            message = stringResource(R.string.selection_delete_files_message, ids.size),
            onConfirm = {
                val started = viewModel.deleteSelected(ids) { failed ->
                    selectedIds = failed.takeIf { it.isNotEmpty() }
                }
                if (!started) {
                    reportActionFailure(actionDeleteFiles)
                }
            },
            onDismiss = { batchDeleteOpen = false },
        )
    }

    state.matchesHash?.let { hash ->
        MatchesDialog(
            matches = state.matches,
            loading = state.matchesLoading,
            thumbnailUrl = viewModel::thumbnailUrl,
            onDelete = viewModel::deleteMatch,
            onDismiss = viewModel::closeMatches,
        )
    }

    state.pendingDeleteMatches?.let { entry ->
        ConfirmDeleteDialog(
            title = stringResource(R.string.server_admin_media_delete_matches_confirm),
            message = stringResource(R.string.server_admin_media_delete_matches_message, entry.matchCount),
            onConfirm = viewModel::confirmDeleteMatches,
            onDismiss = viewModel::cancelDeleteMatches,
        )
    }

    state.pendingAutoDelete?.let {
        ConfirmDeleteDialog(
            title = stringResource(R.string.server_admin_media_auto_delete_confirm),
            message = stringResource(R.string.server_admin_media_auto_delete_message),
            onConfirm = viewModel::confirmAutoDelete,
            onDismiss = viewModel::cancelAutoDelete,
        )
    }
}

@Composable
private fun SectionChips(selected: MediaSection, onSelect: (MediaSection) -> Unit) {
    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        AppTabBar(
            labels = MediaSection.entries.map {
                stringResource(
                    when (it) {
                        MediaSection.Analysis -> R.string.server_admin_media_analysis
                        MediaSection.MissingPosters -> R.string.server_admin_media_missing_posters
                        MediaSection.Duplicates -> R.string.server_admin_media_duplicates
                        MediaSection.Known -> R.string.server_admin_media_known
                        MediaSection.Unknown -> R.string.server_admin_media_unknown
                    },
                )
            },
            selectedIndex = MediaSection.entries.indexOf(selected),
            onSelect = { onSelect(MediaSection.entries[it]) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        )
        return
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SectionChip(
            labelRes = R.string.server_admin_media_analysis,
            selected = selected == MediaSection.Analysis,
            onClick = { onSelect(MediaSection.Analysis) },
        )
        SectionChip(
            labelRes = R.string.server_admin_media_missing_posters,
            selected = selected == MediaSection.MissingPosters,
            onClick = { onSelect(MediaSection.MissingPosters) },
        )
        SectionChip(
            labelRes = R.string.server_admin_media_duplicates,
            selected = selected == MediaSection.Duplicates,
            onClick = { onSelect(MediaSection.Duplicates) },
        )
        SectionChip(
            labelRes = R.string.server_admin_media_known,
            selected = selected == MediaSection.Known,
            onClick = { onSelect(MediaSection.Known) },
        )
        SectionChip(
            labelRes = R.string.server_admin_media_unknown,
            selected = selected == MediaSection.Unknown,
            onClick = { onSelect(MediaSection.Unknown) },
        )
    }
}

@Composable
private fun SectionChip(labelRes: Int, selected: Boolean, onClick: () -> Unit) {
    AppChoiceChip(selected = selected, onClick = onClick, label = stringResource(labelRes))
}

@Composable
private fun MediaFilterBar(state: MediaUiState, viewModel: MediaManagementViewModel) {
    when (state.section) {
        MediaSection.Analysis -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SectionChip(
                    labelRes = R.string.server_admin_media_error,
                    selected = state.filterError,
                    onClick = viewModel::toggleError,
                )
                SectionChip(
                    labelRes = R.string.server_admin_media_unsupported,
                    selected = state.filterUnsupported,
                    onClick = viewModel::toggleUnsupported,
                )
            }
            if (state.libraries.isEmpty()) return
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SectionChip(
                    labelRes = R.string.server_admin_media_all_libraries,
                    selected = state.selectedLibraryIds.isEmpty(),
                    onClick = viewModel::clearLibraries,
                )
                state.libraries.forEach { library ->
                    AppChoiceChip(
                        selected = library.id in state.selectedLibraryIds,
                        onClick = { viewModel.toggleLibrary(library.id) },
                        label = library.name,
                    )
                }
            }
        }
        MediaSection.Known -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PageHashAction.entries.forEach { action ->
                    AppChoiceChip(
                        selected = action in state.filterActions,
                        onClick = { viewModel.toggleAction(action) },
                        label = stringResource(action.labelRes()),
                    )
                }
            }
        }
        else -> Unit
    }
}

@Composable
private fun MediaList(
    state: MediaUiState,
    viewModel: MediaManagementViewModel,
    selectedIds: Set<Int>?,
    onToggleSelected: (Int) -> Unit,
) {
    when (state.section) {
        MediaSection.Known -> KnownList(state, viewModel)
        MediaSection.Unknown -> UnknownList(state, viewModel)
        MediaSection.Duplicates -> DuplicatesList(state, viewModel)
        else -> BookList(state, viewModel, selectedIds, onToggleSelected)
    }
}

@Composable
private fun BookList(
    state: MediaUiState,
    viewModel: MediaManagementViewModel,
    selectedIds: Set<Int>?,
    onToggleSelected: (Int) -> Unit,
) {
    val libraryNames = remember(state.libraries) { state.libraries.associate { it.id to it.name } }
    val context = LocalContext.current
    val entryPoint = remember {
        EntryPointAccessors.fromApplication(context.applicationContext, ImageLoaderEntryPoint::class.java)
    }
    val pageLoader by entryPoint.imageCacheStore().pageLoader.collectAsStateWithLifecycle()
    val coverLoader by entryPoint.imageCacheStore().coverLoader.collectAsStateWithLifecycle()
    val loader = pageLoader ?: coverLoader
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 8.dp),
    ) {
        if (state.books.isEmpty()) {
            item { EmptyHint(R.string.server_admin_media_no_issues) }
        }
        items(state.books, key = { it.id }) { book ->
            val stableId = StableIds.book(book.id)
            if (state.section == MediaSection.MissingPosters && selectedIds != null) {
                val uiBook = remember(book) { book.toUiBook() }
                BookListRow(
                    book = uiBook,
                    onClick = { onToggleSelected(stableId) },
                    selected = stableId in selectedIds,
                )
            } else {
                AnalysisBookRow(
                    book = book,
                    libraryName = libraryNames[book.libraryId],
                    thumbnailUrl = viewModel.bookThumbnailUrl(book.id),
                    loader = loader,
                )
            }
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 16.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )
        }
        if (state.hasMore) {
            item { LoadMoreRow(onLoadMore = { viewModel.load(reset = false) }) }
        }
    }
}

@Composable
private fun DuplicatesList(state: MediaUiState, viewModel: MediaManagementViewModel) {
    val groups = remember(state.books) { state.books.groupBy { it.fileHash } }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 8.dp),
    ) {
        if (groups.isEmpty()) {
            item { EmptyHint(R.string.server_admin_media_no_duplicates) }
        }
        groups.forEach { (hash, books) ->
            item(key = "hash-$hash") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${hash.take(16)}…",
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = stringResource(R.string.server_admin_media_group_files, books.size),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(books, key = { it.id }) { book ->
                DuplicateBookRow(book)
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    color = MaterialTheme.colorScheme.outlineVariant,
                )
            }
        }
        if (state.hasMore) {
            item { LoadMoreRow(onLoadMore = { viewModel.load(reset = false) }) }
        }
    }
}

@Composable
private fun KnownList(state: MediaUiState, viewModel: MediaManagementViewModel) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 8.dp),
    ) {
        if (state.known.isEmpty()) {
            item { EmptyHint(R.string.server_admin_media_no_known) }
        }
        items(state.known, key = { it.hash }) { entry ->
            KnownHashCard(
                entry = entry,
                onOpenMatches = { viewModel.openMatches(entry.hash) },
                onDeleteMatches = { viewModel.askDeleteMatches(entry) },
                onAutoDelete = { viewModel.askAutoDelete(entry) },
                onAction = { action -> viewModel.updateKnownAction(entry, action) },
            )
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 16.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )
        }
        if (state.hasMore) {
            item { LoadMoreRow(onLoadMore = { viewModel.load(reset = false) }) }
        }
    }
}

@Composable
private fun UnknownList(state: MediaUiState, viewModel: MediaManagementViewModel) {
    val visible = state.unknown.filter { it.hash !in state.processedHashes }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 8.dp),
    ) {
        if (visible.isEmpty() && !state.hasMore) {
            item { EmptyHint(R.string.server_admin_media_no_unknown) }
        }
        items(visible, key = { it.hash }) { entry ->
            UnknownHashCard(
                entry = entry,
                onOpenMatches = { viewModel.openMatches(entry.hash) },
                onAction = { action -> viewModel.markUnknown(entry, action) },
            )
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 16.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )
        }
        if (state.hasMore) {
            item { LoadMoreRow(onLoadMore = { viewModel.load(reset = false) }) }
        }
        if (visible.isNotEmpty()) {
            item {
                BulkActions(visible.size) { action -> viewModel.markAllUnknown(action) }
            }
        }
    }
}

@Composable
private fun BulkActions(count: Int, onAction: (PageHashAction) -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
        Text(
            text = stringResource(R.string.server_admin_media_bulk_actions),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(onClick = { onAction(PageHashAction.Ignore) }) {
                Icon(Icons.Filled.VisibilityOff, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(
                    text = stringResource(R.string.server_admin_media_ignore_remaining, count),
                    modifier = Modifier.padding(start = 6.dp),
                )
            }
            OutlinedButton(onClick = { onAction(PageHashAction.DeleteManual) }) {
                Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(
                    text = stringResource(R.string.server_admin_media_manual_remaining, count),
                    modifier = Modifier.padding(start = 6.dp),
                )
            }
            OutlinedButton(onClick = { onAction(PageHashAction.DeleteAuto) }) {
                Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(
                    text = stringResource(R.string.server_admin_media_auto_remaining, count),
                    modifier = Modifier.padding(start = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun KnownHashCard(
    entry: PageHashKnownDto,
    onOpenMatches: () -> Unit,
    onDeleteMatches: () -> Unit,
    onAutoDelete: () -> Unit,
    onAction: (PageHashAction) -> Unit,
) {
    val action = PageHashAction.entries.firstOrNull { it.raw == entry.action.value }
        ?: PageHashAction.Ignore
    val size = entry.propertySize?.takeIf { it > 0 }
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "${entry.hash.take(16)}…",
                style = MaterialTheme.typography.labelMedium,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            ActionBadge(action)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            size?.let {
                StatBlock(R.string.server_admin_media_size, formatBytes(it))
            }
            StatBlock(R.string.server_admin_media_matches, entry.matchCount.toString())
            if (entry.deleteCount > 0) {
                StatBlock(R.string.server_admin_media_deleted, entry.deleteCount.toString())
            }
        }
        if (size != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                if (entry.deleteCount > 0) {
                    Text(
                        text = stringResource(
                            R.string.server_admin_media_saved,
                            formatBytes(size * entry.deleteCount),
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = Color(0xFF2E7D32),
                    )
                }
                if (entry.matchCount > 0) {
                    Text(
                        text = stringResource(
                            R.string.server_admin_media_can_save,
                            formatBytes(size * entry.matchCount),
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (entry.matchCount > 0) {
                OutlinedButton(onClick = onOpenMatches) {
                    Text(stringResource(R.string.server_admin_media_matches_button, entry.matchCount))
                }
            }
            Spacer(Modifier.weight(1f))
            if (action == PageHashAction.DeleteManual && entry.matchCount > 0) {
                OutlinedButton(onClick = onDeleteMatches) {
                    Text(stringResource(R.string.server_admin_media_delete_matches))
                }
            }
        }
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (action != PageHashAction.Ignore) {
                OutlinedButton(onClick = { onAction(PageHashAction.Ignore) }) {
                    Text(stringResource(PageHashAction.Ignore.labelRes()))
                }
            }
            if (action != PageHashAction.DeleteManual) {
                OutlinedButton(onClick = { onAction(PageHashAction.DeleteManual) }) {
                    Text(stringResource(PageHashAction.DeleteManual.labelRes()))
                }
            }
            if (action != PageHashAction.DeleteAuto && entry.propertySize != null) {
                OutlinedButton(onClick = onAutoDelete) {
                    Text(stringResource(PageHashAction.DeleteAuto.labelRes()))
                }
            }
        }
    }
}

@Composable
private fun UnknownHashCard(
    entry: PageHashUnknownDto,
    onOpenMatches: () -> Unit,
    onAction: (PageHashAction) -> Unit,
) {
    val size = entry.propertySize?.takeIf { it > 0 }
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = "${entry.hash.take(16)}…",
            style = MaterialTheme.typography.labelMedium,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            size?.let { StatBlock(R.string.server_admin_media_size, formatBytes(it)) }
            StatBlock(R.string.server_admin_media_matches, entry.matchCount.toString())
            if (size != null && entry.matchCount > 0) {
                StatBlock(
                    R.string.server_admin_media_can_save_short,
                    formatBytes(size * entry.matchCount),
                )
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (entry.matchCount > 0) {
                OutlinedButton(onClick = onOpenMatches) {
                    Text(stringResource(R.string.server_admin_media_matches_button, entry.matchCount))
                }
            }
            Spacer(Modifier.weight(1f))
        }
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(onClick = { onAction(PageHashAction.Ignore) }) {
                Text(stringResource(PageHashAction.Ignore.labelRes()))
            }
            OutlinedButton(onClick = { onAction(PageHashAction.DeleteManual) }) {
                Text(stringResource(PageHashAction.DeleteManual.labelRes()))
            }
            if (entry.propertySize != null) {
                OutlinedButton(onClick = { onAction(PageHashAction.DeleteAuto) }) {
                    Text(stringResource(PageHashAction.DeleteAuto.labelRes()))
                }
            }
        }
    }
}

@Composable
private fun MatchesDialog(
    matches: List<PageHashMatchDto>,
    loading: Boolean,
    thumbnailUrl: (String, Int) -> String?,
    onDelete: (PageHashMatchDto) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val entryPoint = remember {
        EntryPointAccessors.fromApplication(context.applicationContext, ImageLoaderEntryPoint::class.java)
    }
    val pageLoader by entryPoint.imageCacheStore().pageLoader.collectAsStateWithLifecycle()
    val coverLoader by entryPoint.imageCacheStore().coverLoader.collectAsStateWithLifecycle()
    val loader = pageLoader ?: coverLoader

    val content: @Composable () -> Unit = {
            when {
                loading -> Box(
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    AdminLoading()
                }
                matches.isEmpty() -> Text(stringResource(R.string.server_admin_media_no_matches))
                else -> LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                    items(matches, key = { "${it.bookId}-${it.pageNumber}" }) { match ->
                        MatchRow(
                            match = match,
                            thumbnailUrl = thumbnailUrl(match.bookId, match.pageNumber),
                            loader = loader,
                            onDelete = { onDelete(match) },
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
    }
    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        AppModalDialog(onDismissRequest = onDismiss) {
            Column(modifier = Modifier.heightIn(max = 560.dp).padding(bottom = 20.dp)) {
                MiuixPanelHeader(
                    title = stringResource(R.string.server_admin_media_matches_title),
                    onDismiss = onDismiss,
                )
                Box(modifier = Modifier.weight(1f, fill = false).padding(horizontal = 16.dp)) {
                    content()
                }
                AppSecondaryButton(
                    text = stringResource(R.string.common_close),
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 12.dp),
                )
            }
        }
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.server_admin_media_matches_title)) },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_close)) }
        },
        text = { content() },
    )
}

@Composable
private fun MatchRow(
    match: PageHashMatchDto,
    thumbnailUrl: String?,
    loader: coil3.ImageLoader?,
    onDelete: () -> Unit,
) {
    val miuix = LocalAppUiStyle.current == AppUiStyle.Miuix
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier.size(width = 44.dp, height = 62.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (thumbnailUrl != null && loader != null) {
                AsyncImage(
                    model = thumbnailUrl,
                    contentDescription = null,
                    imageLoader = loader,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(
                    text = stringResource(R.string.server_admin_media_page, match.pageNumber),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            val meta = listOfNotNull(
                stringResource(R.string.server_admin_media_page, match.pageNumber),
                match.mediaType,
                formatBytes(match.fileSize),
            ).joinToString(" · ")
            if (miuix) {
                MiuixText(
                    match.fileName,
                    style = MiuixTheme.textStyles.body1,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                MiuixText(
                    meta,
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            } else {
                Text(
                    text = match.fileName,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (miuix) {
            MiuixIconButton(onClick = onDelete) {
                MiuixIcon(
                    Icons.Filled.Delete,
                    contentDescription = stringResource(R.string.server_admin_media_delete_match),
                    tint = MiuixTheme.colorScheme.error,
                )
            }
        } else {
            IconButton(onClick = onDelete) {
                Icon(
                    Icons.Filled.Delete,
                    contentDescription = stringResource(R.string.server_admin_media_delete_match),
                    tint = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun AnalysisBookRow(
    book: BookDto,
    libraryName: String?,
    thumbnailUrl: String?,
    loader: coil3.ImageLoader?,
) {
    val status = mediaStatusDetailLabel(book.media.status)
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier.size(width = 44.dp, height = 62.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (thumbnailUrl != null && loader != null) {
                AsyncImage(
                    model = thumbnailUrl,
                    contentDescription = null,
                    imageLoader = loader,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = book.name,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                status?.let { (label, color) ->
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        color = color,
                    )
                }
                if (book.media.mediaType.isNotBlank()) {
                    Text(
                        text = book.media.mediaType,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = formatBytes(book.sizeBytes),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (book.media.comment.isNotBlank()) {
                Text(
                    text = book.media.comment,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (libraryName != null) {
                Text(
                    text = libraryName,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (book.deleted) {
                Text(
                    text = stringResource(R.string.server_admin_media_unavailable),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun DuplicateBookRow(book: BookDto) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = book.name,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = book.url,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = listOf(book.seriesTitle, formatBytes(book.sizeBytes)).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (book.deleted) {
            Text(
                text = stringResource(R.string.server_admin_media_unavailable),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
private fun StatBlock(labelRes: Int, value: String) {
    Column {
        Text(
            text = stringResource(labelRes),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(text = value, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun ActionBadge(action: PageHashAction) {
    val color = when (action) {
        PageHashAction.DeleteAuto -> Color(0xFF2E7D32)
        PageHashAction.DeleteManual -> Color(0xFFEF6C00)
        PageHashAction.Ignore -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Text(
        text = stringResource(action.labelRes()),
        style = MaterialTheme.typography.labelSmall,
        color = color,
    )
}

@Composable
private fun EmptyHint(messageRes: Int) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(24.dp),
        horizontalArrangement = Arrangement.Center,
    ) {
        Text(
            text = stringResource(messageRes),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun PageHashAction.labelRes(): Int = when (this) {
    PageHashAction.DeleteAuto -> R.string.server_admin_media_auto_delete
    PageHashAction.DeleteManual -> R.string.server_admin_media_manual_delete
    PageHashAction.Ignore -> R.string.server_admin_media_ignore
}
