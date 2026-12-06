package com.kmworks.kmreader.ui.detail

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.kmworks.kmreader.R
import com.kmworks.kmreader.data.Series
import com.kmworks.kmreader.ui.components.ConfirmDeleteDialog

/**
 * komf dialogs shared by the dashboard/library series context menus: the identify sheet (same UI as the
 * detail page) and the reset confirmation. Both are only reachable when komf is available (admin + feature).
 */
@Composable
fun KomfSeriesContextDialogs(
    identifyTarget: Series?,
    resetTarget: Series?,
    state: KomfSeriesUiState,
    viewModel: KomfSeriesViewModel,
    onRefresh: () -> Unit,
    onDismissIdentify: () -> Unit,
    onDismissReset: () -> Unit,
) {
    identifyTarget?.let { series ->
        KomfIdentifySheet(
            series = series,
            books = state.books,
            ready = state.ready,
            searching = state.searching,
            searchFailed = state.searchFailed,
            results = state.results,
            onSearch = viewModel::komfSearch,
            onIdentify = { provider, providerSeriesId, onSubmitted, onFailed ->
                viewModel.komfIdentify(provider, providerSeriesId, onSubmitted, onFailed)
            },
            onDismiss = onDismissIdentify,
        )
    }
    resetTarget?.let { series ->
        ConfirmDeleteDialog(
            title = stringResource(R.string.komf_reset),
            message = stringResource(R.string.komf_reset_message),
            confirmText = stringResource(R.string.common_reset),
            onConfirm = { viewModel.komfReset(series.id) { ok -> if (ok) onRefresh() } },
            onDismiss = onDismissReset,
        )
    }
}
