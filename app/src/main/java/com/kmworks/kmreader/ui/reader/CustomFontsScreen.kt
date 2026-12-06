package com.kmworks.kmreader.ui.reader

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.fonts.FontRepository
import com.kmworks.kmreader.core.network.SessionManager
import com.kmworks.kmreader.data.CustomFont
import com.kmworks.kmreader.data.SampleSystemData
import com.kmworks.kmreader.ui.settings.settingsBackIcon
import com.kmworks.kmreader.ui.settings.SettingsMenuRow
import com.kmworks.kmreader.ui.settings.SettingsRowDivider
import com.kmworks.kmreader.ui.settings.SettingsSection
import com.kmworks.kmreader.ui.settings.SettingsScaffold
import com.kmworks.kmreader.ui.components.MiuixPanelProgress
import com.kmworks.kmreader.ui.theme.AppUiStyle
import com.kmworks.kmreader.ui.theme.LocalAppUiStyle
import top.yukonga.miuix.kmp.basic.Icon as MiuixIcon
import top.yukonga.miuix.kmp.basic.IconButton as MiuixIconButton
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.theme.MiuixTheme
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Server font list state (mirrors Komga FontsApi family management). */
@HiltViewModel
class CustomFontsViewModel @Inject constructor(
    sessionManager: SessionManager,
    private val fontRepository: FontRepository,
) : ViewModel() {

    val hasSession: Boolean = sessionManager.clients.value != null

    private val _families = MutableStateFlow<List<String>?>(null)
    val families: StateFlow<List<String>?> = _families.asStateFlow()

    private val _downloaded = MutableStateFlow<Set<String>>(emptySet())
    val downloaded: StateFlow<Set<String>> = _downloaded.asStateFlow()

    private val _downloading = MutableStateFlow<Set<String>>(emptySet())
    val downloading: StateFlow<Set<String>> = _downloading.asStateFlow()

    init {
        refreshDownloaded()
        if (hasSession) {
            viewModelScope.launch {
                _families.value = fontRepository.families()
            }
        }
    }

    fun refreshDownloaded() {
        _downloaded.value = fontRepository.downloadedFamilies()
    }

    fun download(family: String) {
        if (family in _downloading.value) return
        viewModelScope.launch {
            _downloading.value = _downloading.value + family
            fontRepository.downloadFontFamily(family)
            _downloading.value = _downloading.value - family
            refreshDownloaded()
        }
    }

    fun delete(family: String) {
        fontRepository.deleteFontFamily(family)
        refreshDownloaded()
    }

    /** Imports a local font file (content uri returned by SAF); refreshes the downloaded set when done. */
    fun importFont(uri: Uri) {
        viewModelScope.launch {
            fontRepository.importLocalFont(uri)
            refreshDownloaded()
        }
    }
}

/** Custom font manager (mirrors CustomFontsSheet + Komga FontsApi download flow); falls back to the demo list without a session. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomFontsScreen(
    onBack: () -> Unit,
    viewModel: CustomFontsViewModel = hiltViewModel(),
) {
    // SAF file picker: prefer font MIME types, fall back to wildcards (some vendors do not
    // recognize font/* and would filter everything out)
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let(viewModel::importFont) }
    val launchImport: () -> Unit = {
        importLauncher.launch(
            arrayOf(
                "font/*",
                "application/x-font-ttf",
                "application/x-font-otf",
                "application/x-font-truetype",
                "application/octet-stream",
                "*/*",
            ),
        )
    }

    SettingsScaffold(
        title = stringResource(R.string.fonts_title),
        onBack = onBack,
    ) { padding ->
        if (viewModel.hasSession) {
            RealFontList(
                viewModel = viewModel,
                onImport = launchImport,
                modifier = Modifier.padding(padding),
            )
        } else {
            DemoFontList(
                viewModel = viewModel,
                onImport = launchImport,
                modifier = Modifier.padding(padding),
            )
        }
    }
}

/** Real server font families with download/delete actions. */
@Composable
private fun RealFontList(
    viewModel: CustomFontsViewModel,
    onImport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val families by viewModel.families.collectAsStateWithLifecycle()
    val downloaded by viewModel.downloaded.collectAsStateWithLifecycle()
    val downloading by viewModel.downloading.collectAsStateWithLifecycle()
    val miuix = LocalAppUiStyle.current == AppUiStyle.Miuix

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item {
            SettingsSection {
                SettingsMenuRow(
                    title = stringResource(R.string.fonts_import_button),
                    icon = Icons.Filled.Add,
                    onClick = onImport,
                )
            }
        }
        item {
            SettingsSection(
                title = stringResource(R.string.fonts_server_section),
                footer = stringResource(
                    R.string.fonts_downloaded_summary,
                    downloaded.size,
                    families?.size?.toString() ?: "…",
                ),
            ) {
                val list = families
                when {
                    list == null -> Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (miuix) {
                            MiuixPanelProgress(size = 20.dp)
                            Spacer(Modifier.size(10.dp))
                            MiuixText(
                                stringResource(R.string.fonts_loading_list),
                                style = MiuixTheme.textStyles.body1,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        } else {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp))
                            Spacer(Modifier.size(10.dp))
                            Text(
                                stringResource(R.string.fonts_loading_list),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    list.isEmpty() -> Text(
                        text = stringResource(R.string.fonts_empty_server),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                    else -> list.forEachIndexed { index, family ->
                        if (index > 0) SettingsRowDivider()
                        ServerFontRow(
                            family = family,
                            downloaded = family in downloaded,
                            downloading = family in downloading,
                            onDownload = { viewModel.download(family) },
                            onDelete = { viewModel.delete(family) },
                        )
                    }
                }
            }
        }
    }
}

/** One server family row: name + status + download/delete action. */
@Composable
private fun ServerFontRow(
    family: String,
    downloaded: Boolean,
    downloading: Boolean,
    onDownload: () -> Unit,
    onDelete: () -> Unit,
) {
    FontRow(
        name = family,
        status = when {
            downloading -> stringResource(R.string.fonts_downloading)
            downloaded -> stringResource(R.string.fonts_downloaded_ready)
            else -> stringResource(R.string.fonts_not_downloaded)
        },
        busy = downloading,
        showDownloadedIcon = downloaded,
        onDownload = if (downloaded || downloading) null else onDownload,
        onDelete = if (downloaded && !downloading) onDelete else null,
    )
}

/** Demo fallback list (no session): sample fonts plus locally imported fonts. */
@Composable
private fun DemoFontList(
    viewModel: CustomFontsViewModel,
    onImport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val fonts = remember { SampleSystemData.customFonts.toMutableStateList() }
    // Imported local fonts persist in FontRepository (works without a session too)
    val imported by viewModel.downloaded.collectAsStateWithLifecycle()

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item {
            SettingsSection {
                SettingsMenuRow(
                    title = stringResource(R.string.fonts_import_button),
                    icon = Icons.Filled.Add,
                    onClick = onImport,
                )
            }
        }
        item {
            SettingsSection(
                title = stringResource(R.string.fonts_imported_installed),
                footer = stringResource(R.string.fonts_installed_total, imported.size + fonts.size),
            ) {
                if (imported.isEmpty()) {
                    Text(
                        text = stringResource(R.string.fonts_none_imported),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                } else {
                    imported.sorted().forEachIndexed { index, family ->
                        if (index > 0) SettingsRowDivider()
                        ImportedFontRow(family = family, onDelete = { viewModel.delete(family) })
                    }
                }
            }
        }
        item {
            SettingsSection(title = stringResource(R.string.fonts_system_section)) {
                fonts.forEachIndexed { index, font ->
                    if (index > 0) SettingsRowDivider()
                    DemoFontRow(font = font, onDelete = { fonts.remove(font) })
                }
            }
        }
    }
}

/** Row for a locally imported font (deletable inside the demo list without a session). */
@Composable
private fun ImportedFontRow(family: String, onDelete: () -> Unit) {
    FontRow(
        name = family,
        status = stringResource(R.string.fonts_imported_installed),
        onDelete = onDelete,
    )
}

@Composable
private fun DemoFontRow(font: CustomFont, onDelete: () -> Unit) {
    FontRow(
        name = font.name,
        status = "${font.fileName} · ${font.sizeLabel}",
        onDelete = onDelete,
    )
}

@Composable
private fun FontRow(
    name: String,
    status: String,
    busy: Boolean = false,
    showDownloadedIcon: Boolean = false,
    onDownload: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
) {
    val miuix = LocalAppUiStyle.current == AppUiStyle.Miuix
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (miuix) {
            MiuixIcon(
                Icons.Outlined.TextFields,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        } else {
            Icon(
                Icons.Outlined.TextFields,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            if (miuix) {
                MiuixText(name, style = MiuixTheme.textStyles.body1.copy(fontFamily = FontFamily.Monospace))
                MiuixText(
                    status,
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            } else {
                Text(name, style = MaterialTheme.typography.bodyLarge, fontFamily = FontFamily.Monospace)
                Text(
                    status,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (busy) {
            if (miuix) MiuixPanelProgress(size = 22.dp) else CircularProgressIndicator(modifier = Modifier.size(22.dp))
        } else {
            if (showDownloadedIcon) {
                if (miuix) {
                    MiuixIcon(
                        Icons.Filled.CheckCircle,
                        contentDescription = stringResource(R.string.fonts_downloaded),
                        tint = Color(0xFF34C759),
                        modifier = Modifier.size(20.dp),
                    )
                } else {
                    Icon(
                        Icons.Filled.CheckCircle,
                        contentDescription = stringResource(R.string.fonts_downloaded),
                        tint = Color(0xFF34C759),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            if (onDelete != null) {
                if (miuix) {
                    MiuixIconButton(onClick = onDelete) {
                        MiuixIcon(
                            Icons.Filled.Delete,
                            contentDescription = stringResource(R.string.common_delete),
                            tint = MiuixTheme.colorScheme.error,
                        )
                    }
                } else {
                    IconButton(onClick = onDelete) {
                        Icon(
                            Icons.Filled.Delete,
                            contentDescription = stringResource(R.string.common_delete),
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            } else if (onDownload != null) {
                if (miuix) {
                    MiuixIconButton(onClick = onDownload) {
                        MiuixIcon(
                            Icons.Filled.Download,
                            contentDescription = stringResource(R.string.common_download),
                            tint = MiuixTheme.colorScheme.primary,
                        )
                    }
                } else {
                    IconButton(onClick = onDownload) {
                        Icon(
                            Icons.Filled.Download,
                            contentDescription = stringResource(R.string.common_download),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
    }
}
