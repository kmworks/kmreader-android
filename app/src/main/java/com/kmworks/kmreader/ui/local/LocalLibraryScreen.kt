package com.kmworks.kmreader.ui.local

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.navigation.compose.hiltViewModel
import com.kmworks.kmreader.R
import com.kmworks.kmreader.data.Book
import com.kmworks.kmreader.ui.components.CoverArt
import com.kmworks.kmreader.ui.components.CoverAspectRatio
import com.kmworks.kmreader.ui.components.GlassTopBar
import com.kmworks.kmreader.ui.components.KmDropdownMenu
import com.kmworks.kmreader.ui.components.glassTopBarTopPadding
import com.kmworks.kmreader.ui.reader.ReaderScreen

/**
 * On My Device: the whole Local Mode root.
 *
 * It is deliberately its own root instead of the Komga tab skeleton. Every tab is built on server
 * repositories and server-side filtering; reusing them here would either show empty screens or, far
 * worse, start requests for an instance that is not the active one. The shelf shows the local
 * catalog and hands a book to the shared DIVINA/PDF reader, which reads the managed file directly.
 */
@Composable
fun LocalLibraryScreen(
    viewModel: LocalLibraryViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var openBook by remember { mutableStateOf<Book?>(null) }
    var pendingDelete by remember { mutableStateOf<Book?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }

    // The picker accepts every book format this PR can read. Providers disagree about MIME types
    // (a .cbz is often reported as octet-stream), so the list is broad and the importer validates
    // the actual bytes instead of trusting the picker's filter.
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris -> viewModel.import(uris) }

    val unsupported = stringResource(R.string.local_import_unsupported)
    val partial = stringResource(R.string.local_import_partial)
    val deleteFailed = stringResource(R.string.local_delete_failed)
    LaunchedEffect(state.message) {
        val text = when (state.message) {
            LocalLibraryMessage.Unsupported -> unsupported
            LocalLibraryMessage.Partial -> partial
            LocalLibraryMessage.DeleteFailed -> deleteFailed
            null -> null
        }
        if (text != null) {
            snackbar.showSnackbar(text)
            viewModel.consumeMessage()
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val contentPadding = PaddingValues(
            start = 16.dp,
            top = glassTopBarTopPadding() + 16.dp,
            end = 16.dp,
            bottom = 24.dp,
        )
        when {
            state.loading -> Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }

            state.books.isEmpty() -> EmptyShelf(
                importing = state.importing,
                current = state.importCurrent,
                onImport = { picker.launch(BOOK_MIME_TYPES) },
            )

            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 116.dp),
                modifier = Modifier.fillMaxSize(),
                contentPadding = contentPadding,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                // A failed import is otherwise invisible: the file simply never appears. The banner
                // names the count and offers the retry that re-queues those jobs.
                if (state.failedImports.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        ImportFailureBanner(
                            count = state.failedImports.size,
                            onRetry = { state.failedImports.forEach { viewModel.retry(it.jobId) } },
                        )
                    }
                }
                items(state.books, key = { it.id }) { book ->
                    LocalBookCard(
                        book = book,
                        onClick = { openBook = book },
                        onDelete = { pendingDelete = book },
                    )
                }
            }
        }

        GlassTopBar(
            title = stringResource(R.string.local_title),
            modifier = Modifier.zIndex(1f).align(Alignment.TopCenter),
            sheetVisible = false,
            largeTitle = true,
            actions = {
                IconButton(onClick = { picker.launch(BOOK_MIME_TYPES) }) {
                    Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.local_import_action))
                }
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.common_more))
                    }
                    KmDropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.local_import_action)) },
                            onClick = {
                                menuOpen = false
                                picker.launch(BOOK_MIME_TYPES)
                            },
                        )
                        if (state.canSwitchToServer) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.local_switch_to_server)) },
                                onClick = {
                                    menuOpen = false
                                    viewModel.switchToServer()
                                },
                            )
                        }
                    }
                }
            },
        )

        // Import progress sits under the bar so a multi-file import is visible without blocking the shelf.
        if (state.importing) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(top = glassTopBarTopPadding() + 44.dp, start = 16.dp, end = 16.dp),
            ) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                state.importCurrent?.let { name ->
                    Text(
                        text = stringResource(R.string.local_importing, name),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }

        SnackbarHost(
            hostState = snackbar,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(16.dp),
        )

        // The reader covers the shelf instead of replacing it: the grid stays composed, so coming
        // back keeps its scroll position, and the system back key leaves the reader rather than the
        // app (the page stack that normally owns that gesture is not in play here).
        val reading = openBook
        if (reading != null) {
            BackHandler {
                openBook = null
                viewModel.refresh()
            }
            Box(modifier = Modifier.fillMaxSize()) {
                ReaderScreen(
                    book = reading,
                    onBack = {
                        openBook = null
                        viewModel.refresh()
                    },
                )
            }
        }
    }

    pendingDelete?.let { book ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.local_delete_title)) },
            text = { Text(stringResource(R.string.local_delete_body, book.title)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDelete = null
                        viewModel.delete(book)
                    },
                ) { Text(stringResource(R.string.common_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}

@Composable
private fun ImportFailureBanner(count: Int, onRetry: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.errorContainer)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.local_import_failed, count),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onRetry) {
            Text(stringResource(R.string.common_retry))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LocalBookCard(
    book: Book,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .combinedClickable(onClick = onClick, onLongClick = onDelete),
    ) {
        CoverArt(
            title = book.title,
            hue = book.hue,
            stableId = book.id,
            modifier = Modifier.fillMaxWidth().aspectRatio(CoverAspectRatio),
            followThumbnailPreference = true,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = if (book.oneshot) book.title else book.titleLine,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        book.progress?.let { progress ->
            Spacer(Modifier.height(4.dp))
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().height(3.dp),
            )
        }
    }
}

@Composable
private fun EmptyShelf(
    importing: Boolean,
    current: String?,
    onImport: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.MenuBook,
            contentDescription = null,
            modifier = Modifier.size(56.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.local_empty_title),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.local_empty_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        if (importing) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(12.dp))
                Text(
                    text = current?.let { stringResource(R.string.local_importing, it) }
                        ?: stringResource(R.string.local_importing_generic),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            TextButton(onClick = onImport) {
                Text(stringResource(R.string.local_import_action))
            }
        }
    }
}

/** Everything the importer can validate. CBR/RAR is not part of this PR and is not offered. */
private val BOOK_MIME_TYPES = arrayOf(
    "application/zip",
    "application/x-cbz",
    "application/vnd.comicbook+zip",
    "application/pdf",
    "application/octet-stream",
)
