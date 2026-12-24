package com.kmworks.kmreader.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.data.DetailIdRegistry
import com.kmworks.kmreader.core.reader.ReaderTocEntry
import com.kmworks.kmreader.core.reader.ReaderTocSelection
import com.kmworks.kmreader.core.reader.bookNavigationTitle
import com.kmworks.kmreader.core.reader.flattenReaderToc
import com.kmworks.kmreader.core.reader.initialReaderTocExpanded
import com.kmworks.kmreader.data.Book
import com.kmworks.kmreader.ui.components.AppModalDialog

/**
 * Generic reader table-of-contents sheet (Android counterpart of iOS `DivinaTOCSheetView`):
 * hierarchical rows with level indentation, trailing 1-based page number, bookmark marker on
 * current ancestors/leaf, auto-expansion and centered scroll to the current entry.
 */
@Composable
fun ReaderTocSheet(
    entries: List<ReaderTocEntry>,
    currentPage: Int,
    onSelect: (ReaderTocEntry) -> Unit,
    onDismiss: () -> Unit,
) {
    val selection = remember(entries, currentPage) {
        ReaderTocSelection.resolve(entries, (currentPage - 1).coerceAtLeast(0))
    }
    // Seed expansion once per tree (mirrors iOS `@State isExpanded` initialized in `onAppear`); keying
    // on `selection` too would collapse branches the user expanded manually whenever `currentPage` moves.
    var expandedIds by remember(entries) {
        mutableStateOf(initialReaderTocExpanded(selection))
    }
    val rows = remember(entries, expandedIds) { flattenReaderToc(entries, expandedIds) }
    val listState = rememberLazyListState()
    val centerOffset = with(LocalDensity.current) { -180.dp.roundToPx() }
    LaunchedEffect(Unit) {
        val targetId = selection.scrollTargetId ?: return@LaunchedEffect
        val target = rows.indexOfFirst { it.entry.id == targetId }
        if (target > 0) listState.scrollToItem(target, centerOffset)
    }

    AppModalDialog(onDismissRequest = onDismiss) {
        Text(
            text = stringResource(R.string.reader_table_of_contents),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
        )
        HorizontalDivider()
        LazyColumn(state = listState, modifier = Modifier.weight(1f)) {
            items(count = rows.size, key = { index -> rows[index].entry.id }) { index ->
                val row = rows[index]
                val entry = row.entry
                val isCurrent = entry.id in selection.entryIds
                val hasChildren = entry.children.isNotEmpty()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
                            else Color.Transparent,
                        )
                        .clickable { onSelect(entry) }
                        .padding(start = (20 + row.level * 16).dp, end = 8.dp)
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = entry.title,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (isCurrent) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurface,
                        fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (isCurrent) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Icon(
                            Icons.Filled.Bookmark,
                            contentDescription = stringResource(R.string.epub_toc_current),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.width(16.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = entry.pageNumber.toString(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (hasChildren) {
                        IconButton(onClick = {
                            expandedIds = if (entry.id in expandedIds) {
                                expandedIds - entry.id
                            } else {
                                expandedIds + entry.id
                            }
                        }) {
                            Icon(
                                if (entry.id in expandedIds) Icons.Filled.ExpandLess else Icons.Filled.ChevronRight,
                                contentDescription = stringResource(
                                    if (entry.id in expandedIds) R.string.epub_collapse else R.string.epub_expand,
                                ),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
    }
}

/**
 * Series / read-list book navigation sheet (Android counterpart of iOS `DivinaBookNavigationSheetView`):
 * `#number - title` labels (plain title for oneshots), series subtitle in read-list mode, current-book
 * highlight and bookmark icon, and auto-centering on the current book when it loads or updates.
 */
@Composable
fun ReaderBookNavigationSheet(
    books: List<Book>,
    currentBookId: Int,
    currentBookDtoId: String?,
    collectionTitle: String?,
    showsSeriesTitle: Boolean,
    loading: Boolean,
    onSelect: (Book) -> Unit,
    onDismiss: () -> Unit,
) {
    fun isCurrentBook(book: Book): Boolean =
        book.id == currentBookId || (currentBookDtoId != null && DetailIdRegistry.bookDtoId(book.id) == currentBookDtoId)
    val listState = rememberLazyListState()
    val currentIndex = books.indexOfFirst(::isCurrentBook)
    val centerOffset = with(LocalDensity.current) { -180.dp.roundToPx() }
    LaunchedEffect(currentBookId, currentBookDtoId, books) {
        if (currentIndex <= 0) return@LaunchedEffect
        val visible = listState.layoutInfo.visibleItemsInfo
        if (visible.none { it.index == currentIndex }) {
            listState.scrollToItem(currentIndex, centerOffset)
        }
    }

    AppModalDialog(onDismissRequest = onDismiss) {
        Text(
            text = stringResource(R.string.reader_book_navigation),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
        )
        if (!collectionTitle.isNullOrBlank()) {
            Text(
                text = collectionTitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 12.dp),
            )
        }
        if (loading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        HorizontalDivider()
        LazyColumn(state = listState, modifier = Modifier.weight(1f)) {
            items(count = books.size, key = { index -> books[index].id }) { index ->
                val item = books[index]
                val isCurrent = isCurrentBook(item)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                            else Color.Transparent,
                        )
                        .clickable { onSelect(item) }
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = bookNavigationTitle(item.oneshot, item.number, item.title),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (isCurrent) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (showsSeriesTitle && item.seriesTitle.isNotEmpty()) {
                                Text(
                                    text = item.seriesTitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (isCurrent) {
                            Spacer(modifier = Modifier.width(12.dp))
                            Icon(
                                Icons.Filled.Bookmark,
                                contentDescription = stringResource(R.string.epub_toc_current),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.width(18.dp),
                            )
                        }
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
    }
}
