package com.kmworks.kmreader.ui.reader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.kmworks.kmreader.R
import com.kmworks.kmreader.ui.components.AppModalDialog
import com.kmworks.kmreader.ui.components.AppPrimaryButton
import com.kmworks.kmreader.ui.components.AppSecondaryButton
import com.kmworks.kmreader.ui.components.MiuixPanelHeader
import com.kmworks.kmreader.ui.components.MiuixPanelProgress
import com.kmworks.kmreader.ui.theme.AppUiStyle
import com.kmworks.kmreader.ui.theme.LocalAppUiStyle
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.kmworks.kmreader.core.download.DownloadTaskUi
import com.kmworks.kmreader.core.epub.EpubSearchResult
import com.kmworks.kmreader.ui.components.AppFormTextField

/** Cache prerequisite for full-book search (mirrors the iOS local-chapter extraction contract). */
@Composable
fun EpubSearchCacheDialog(
    state: EpubSearchCacheUiState,
    onCache: () -> Unit,
    onDismiss: () -> Unit,
) {
    val status = state.task?.status
    val active = state.downloadRequested ||
        status == DownloadTaskUi.Status.Downloading || status == DownloadTaskUi.Status.Queued
    val message = stringResource(
        when {
            active -> R.string.epub_search_cache_in_progress
            status == DownloadTaskUi.Status.Paused -> R.string.epub_search_cache_paused
            status == DownloadTaskUi.Status.Failed -> R.string.epub_search_cache_failed
            else -> R.string.epub_search_cache_required
        },
    )
    val actionLabel = stringResource(
        when (status) {
            DownloadTaskUi.Status.Failed -> R.string.common_retry
            DownloadTaskUi.Status.Paused -> R.string.offline_resume
            else -> R.string.epub_search_cache_action
        },
    )
    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        AppModalDialog(onDismissRequest = onDismiss) {
            Column(modifier = Modifier.padding(bottom = 20.dp)) {
                MiuixPanelHeader(title = stringResource(R.string.epub_search_title), onDismiss = onDismiss)
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    MiuixText(message, style = MiuixTheme.textStyles.body1)
                    if (active) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            MiuixPanelProgress(size = 20.dp)
                            Spacer(Modifier.width(12.dp))
                            MiuixText(
                                stringResource(state.task?.status?.labelRes ?: R.string.download_status_downloading),
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AppSecondaryButton(
                        text = stringResource(R.string.common_cancel),
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                    )
                    AppPrimaryButton(
                        text = actionLabel,
                        onClick = onCache,
                        enabled = !active,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.epub_search_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    stringResource(
                        when {
                            active -> R.string.epub_search_cache_in_progress
                            status == DownloadTaskUi.Status.Paused -> R.string.epub_search_cache_paused
                            status == DownloadTaskUi.Status.Failed -> R.string.epub_search_cache_failed
                            else -> R.string.epub_search_cache_required
                        },
                    ),
                )
                if (active) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(12.dp))
                        Text(
                            stringResource(state.task?.status?.labelRes ?: R.string.download_status_downloading),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onCache, enabled = !active) {
                Text(
                    stringResource(
                        when (status) {
                            DownloadTaskUi.Status.Failed -> R.string.common_retry
                            DownloadTaskUi.Status.Paused -> R.string.offline_resume
                            else -> R.string.epub_search_cache_action
                        },
                    ),
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
        },
    )
}

/** Search results remain useful while later chapters are still being read from the cached archive. */
@Composable
fun EpubSearchSheet(
    state: EpubSearchUiState,
    onQueryChange: (String) -> Unit,
    onSelect: (EpubSearchResult) -> Unit,
    onDismiss: () -> Unit,
) {
    AppModalDialog(onDismissRequest = onDismiss, fullHeight = true) {
        val focusRequester = remember { FocusRequester() }
        val keyboard = LocalSoftwareKeyboardController.current
        LaunchedEffect(Unit) {
            focusRequester.requestFocus()
            keyboard?.show()
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 8.dp),
        ) {
            Text(
                stringResource(R.string.epub_search_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onDismiss) {
                Icon(
                    Icons.Filled.Close,
                    contentDescription = stringResource(R.string.common_close),
                )
            }
        }
        AppFormTextField(
            value = state.query,
            onValueChange = onQueryChange,
            label = "",
            singleLine = true,
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            trailingIcon = if (state.query.isEmpty()) null else {
                {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = stringResource(R.string.browse_search_clear),
                        )
                    }
                }
            },
            placeholder = stringResource(R.string.epub_search_hint),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester)
                .padding(horizontal = 20.dp),
        )
        if (state.hasUnavailableChapters) {
            Text(
                stringResource(R.string.epub_search_partial_failure),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
        }
        if (state.query.isNotBlank()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
            ) {
                Text(
                    stringResource(R.string.epub_search_result_count, state.results.size),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                if (state.isSearching) CircularProgressIndicator(modifier = Modifier.size(18.dp))
            }
        }
        LazyColumn(modifier = Modifier.weight(1f)) {
            if (
                state.query.isNotBlank() && state.results.isEmpty() &&
                !state.isSearching && !state.hasUnavailableChapters
            ) {
                item {
                    Text(
                        stringResource(R.string.epub_search_no_results, state.query),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp),
                    )
                }
            }
            items(state.results.size, key = { state.results[it].id }) { index ->
                val result = state.results[index]
                SearchResultRow(result = result, onClick = { onSelect(result) })
            }
        }
    }
}

@Composable
private fun SearchResultRow(result: EpubSearchResult, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Text(
            result.chapterTitle,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            buildAnnotatedString {
                append(result.before)
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(result.match) }
                append(result.after)
            },
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}
