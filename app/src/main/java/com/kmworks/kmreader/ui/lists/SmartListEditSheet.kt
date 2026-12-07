package com.kmworks.kmreader.ui.lists

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.FilledTonalButton
import com.kmworks.kmreader.ui.components.secondaryButtonColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.data.LibraryRepository
import com.kmworks.kmreader.core.data.SmartListFilterMapper
import com.kmworks.kmreader.core.data.SmartListRepository
import com.kmworks.kmreader.core.data.SmartListShareTargetDto
import com.kmworks.kmreader.core.network.ServerConfigStore
import com.kmworks.kmreader.data.SmartListTarget
import com.kmworks.kmreader.data.defaultBrowseOptions
import com.kmworks.kmreader.ui.components.AppModalDialog
import com.kmworks.kmreader.ui.components.AppCheckbox
import com.kmworks.kmreader.ui.components.AppChoiceChip
import com.kmworks.kmreader.ui.components.AppFormTextField
import com.kmworks.kmreader.ui.components.AppDropdownField
import com.kmworks.kmreader.ui.components.AppPrimaryButton
import com.kmworks.kmreader.ui.components.AppSecondaryButton
import com.kmworks.kmreader.ui.components.AppTextAction
import com.kmworks.kmreader.ui.components.BrowseOptionsSheet
import com.kmworks.kmreader.ui.components.MiuixPanelCard
import com.kmworks.kmreader.ui.components.MiuixPanelHeader
import com.kmworks.kmreader.ui.components.MiuixPanelSection
import com.kmworks.kmreader.ui.theme.AppUiStyle
import com.kmworks.kmreader.ui.theme.LocalAppUiStyle
import top.yukonga.miuix.kmp.basic.Icon as MiuixIcon
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.preference.CheckboxPreference as MiuixCheckboxPreference
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/**
 * Smart list editor (mirrors the iOS SmartListEditSheet): name / summary / target / filters / sharing /
 * save. Filters are edited through the shared browse panel ([BrowseOptionsSheet], sort hidden), plus the
 * full-text field and the library scope row; the resulting search document is built by
 * [SmartListFilterMapper]. In edit mode the stored document seeds every field and is only resubmitted
 * when something actually changed, so renaming cannot erase filters the panel cannot represent.
 * Visibility and sharees appear for admins only and are omitted from the payload otherwise.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SmartListEditSheet(
    onSave: (
        name: String,
        summary: String,
        target: SmartListTarget,
        search: JsonObject?,
        visibility: String?,
        sharedWithUserIds: List<String>?,
    ) -> Unit,
    onDismiss: () -> Unit,
    initialName: String = "",
    initialSummary: String = "",
    initialTarget: SmartListTarget = SmartListTarget.Book,
    /** Edit mode only: the server search document, reverse-parsed to seed the filters. */
    initialSearch: JsonObject? = null,
    /** Edit mode only: stored sharing; prefilled but only editable/submitted for admins. */
    initialVisibility: String = SmartListVisibilityPrivate,
    initialSharedWithUserIds: List<String> = emptyList(),
    isEdit: Boolean = false,
    onDelete: (() -> Unit)? = null,
    suggestionsViewModel: SmartListEditSuggestionsViewModel = hiltViewModel(),
) {
    val valueSuggestions by suggestionsViewModel.suggestions.collectAsStateWithLifecycle()
    var name by remember { mutableStateOf(initialName) }
    var summary by remember { mutableStateOf(initialSummary) }
    var target by remember { mutableStateOf(initialTarget) }
    val contentType = SmartListFilterMapper.browseContentType(target)
    val filterState = remember(initialSearch, initialTarget) {
        initialSearch?.let {
            SmartListFilterMapper.filterState(SmartListFilterMapper.browseContentType(initialTarget), it)
        }
    }
    val initialOptions = remember(target) {
        filterState?.options ?: defaultBrowseOptions(SmartListFilterMapper.browseContentType(target))
    }
    val initialFullTextSearch = filterState?.fullTextSearch ?: ""
    val initialLibraryIds = filterState?.libraryIds?.toSet() ?: emptySet()
    var options by remember(target) { mutableStateOf(initialOptions) }
    var fullTextSearch by remember { mutableStateOf(initialFullTextSearch) }
    var selectedLibraryIds by remember { mutableStateOf(initialLibraryIds) }
    var librariesExpanded by remember { mutableStateOf(false) }
    var filterSheetOpen by remember { mutableStateOf(false) }
    var visibility by remember { mutableStateOf(initialVisibility) }
    var selectedShareUserIds by remember { mutableStateOf(initialSharedWithUserIds.toSet()) }
    val isAdmin = valueSuggestions.isAdmin
    // The server rejects a SHARED list without sharees, so saving stays blocked until one is picked.
    val sharingIncomplete = isAdmin &&
        visibility == SmartListVisibilityShared &&
        selectedShareUserIds.isEmpty()
    val canSave = name.isNotBlank() && !sharingIncomplete
    // Mirrors the iOS filtersModified baseline: unless the user changed the filters, save leaves the
    // stored document untouched (a rename must not rewrite conditions the panel cannot represent).
    val filtersModified = fullTextSearch.trim() != initialFullTextSearch ||
        selectedLibraryIds != initialLibraryIds ||
        options != initialOptions
    val filterCount = SmartListFilterMapper.activeFilterCount(contentType, options)
    val save = {
        // Create always submits a fresh document; edit only when the filters actually changed.
        val document = SmartListFilterMapper.searchDocument(
            contentType = contentType,
            options = options,
            libraryIds = selectedLibraryIds.sorted(),
            fullTextSearch = fullTextSearch,
        )
        val search = if (isEdit && !filtersModified) null else document
        val visibilityPayload = if (isAdmin) visibility else null
        val sharedWithUserIds = if (isAdmin && visibility == SmartListVisibilityShared) {
            selectedShareUserIds.sorted()
        } else {
            null
        }
        onSave(
            name.trim(),
            summary.trim(),
            target,
            search,
            visibilityPayload,
            sharedWithUserIds,
        )
    }

    val miuix = LocalAppUiStyle.current == AppUiStyle.Miuix
    val title = stringResource(if (isEdit) R.string.smartlist_edit_title else R.string.smartlist_new_title)
    AppModalDialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .then(if (miuix) Modifier.heightIn(max = 640.dp) else Modifier)
                .then(if (!miuix) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                .padding(bottom = if (miuix) 20.dp else 28.dp),
        ) {
            if (miuix) {
                MiuixPanelHeader(title = title, onDismiss = onDismiss)
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.common_close))
                    }
                }
            }
            Column(
                modifier = Modifier
                    .then(
                        if (miuix) {
                            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())
                        } else {
                            Modifier
                        },
                    )
                    .padding(horizontal = if (miuix) 16.dp else 20.dp),
            ) {
            SmartListBasicCard {
            AppFormTextField(
                value = name,
                onValueChange = { name = it },
                label = stringResource(R.string.common_name),
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
            )
            AppFormTextField(
                value = summary,
                onValueChange = { summary = it },
                label = stringResource(R.string.lists_summary),
                singleLine = false,
                minLines = 3,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
            )
            }

            SmartListSection(stringResource(R.string.smartlist_target_type)) {
            if (miuix) {
                AppDropdownField(
                    selectedLabel = stringResource(
                        if (target == SmartListTarget.Book) R.string.common_book else R.string.common_series,
                    ),
                    options = SmartListTarget.entries.map {
                        it to stringResource(if (it == SmartListTarget.Book) R.string.common_book else R.string.common_series)
                    },
                    onSelect = { target = it },
                    enabled = !isEdit,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SmartListTarget.entries.forEach { option ->
                        // Target is immutable after creation (mirrors the original: locked in edit mode)
                        AppChoiceChip(
                            selected = target == option,
                            onClick = { if (!isEdit) target = option },
                            label = stringResource(
                                if (option == SmartListTarget.Book) R.string.common_book else R.string.common_series,
                            ),
                            enabled = !isEdit,
                        )
                    }
                }
            }
            }

            SmartListSection(stringResource(R.string.smartlist_filters)) {
            AppFormTextField(
                value = fullTextSearch,
                onValueChange = { fullTextSearch = it },
                label = stringResource(R.string.smartlist_filters_search_text),
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
            )
            SmartListValueRow(
                title = stringResource(R.string.smartlist_libraries),
                value = if (selectedLibraryIds.isEmpty()) {
                    stringResource(R.string.smartlist_libraries_all)
                } else {
                    stringResource(R.string.smartlist_libraries_count, selectedLibraryIds.size)
                },
                onClick = { librariesExpanded = !librariesExpanded },
                expandable = true,
            )
            if (librariesExpanded) {
                if (valueSuggestions.libraries.isEmpty()) {
                    if (miuix) {
                        MiuixText(
                            text = stringResource(R.string.smartlist_libraries_empty),
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    } else {
                        Text(
                            text = stringResource(R.string.smartlist_libraries_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                } else {
                    valueSuggestions.libraries.forEach { library ->
                        val selected = library.id in selectedLibraryIds
                        if (miuix) {
                            MiuixCheckboxPreference(
                                title = library.name,
                                checked = selected,
                                onCheckedChange = { checked ->
                                    selectedLibraryIds = if (checked) {
                                        selectedLibraryIds + library.id
                                    } else {
                                        selectedLibraryIds - library.id
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                insideMargin = PaddingValues(horizontal = 0.dp, vertical = 4.dp),
                            )
                        } else {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        selectedLibraryIds = if (selected) {
                                            selectedLibraryIds - library.id
                                        } else {
                                            selectedLibraryIds + library.id
                                        }
                                    }
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                AppCheckbox(checked = selected, onCheckedChange = null)
                                Text(
                                    text = library.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.padding(start = 8.dp),
                                )
                            }
                        }
                    }
                }
            }
            // Opens the shared browse filter panel; the summary mirrors the iOS filterSummary line.
            SmartListValueRow(
                title = stringResource(R.string.smartlist_filter_row),
                value = if (filterCount == 0) {
                    stringResource(R.string.smartlist_filters_none)
                } else {
                    stringResource(R.string.smartlist_filters_active, filterCount)
                },
                onClick = { filterSheetOpen = true },
            )
            if (isEdit && filterState?.lossy == true) {
                if (miuix) {
                    MiuixText(
                        text = stringResource(R.string.smartlist_filters_lossy),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                } else {
                    Text(
                        text = stringResource(R.string.smartlist_filters_lossy),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
            }

            // Admins only (mirrors iOS: regular users never see or send the sharing fields).
            if (isAdmin) {
                SmartListSection(stringResource(R.string.smartlist_share_visibility)) {
                if (miuix) {
                    AppDropdownField(
                        selectedLabel = stringResource(visibilityLabel(visibility)),
                        options = VisibilityOptions.map { it to stringResource(visibilityLabel(it)) },
                        onSelect = { visibility = it },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        VisibilityOptions.forEach { option ->
                            AppChoiceChip(
                                selected = visibility == option,
                                onClick = { visibility = option },
                                label = stringResource(visibilityLabel(option)),
                            )
                        }
                    }
                }
                if (visibility == SmartListVisibilityShared) {
                    SheetLabel(stringResource(R.string.smartlist_share_targets))
                    if (valueSuggestions.shareTargets.isEmpty()) {
                        if (miuix) {
                            MiuixText(
                                text = stringResource(R.string.smartlist_share_no_targets),
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        } else {
                            Text(
                                text = stringResource(R.string.smartlist_share_no_targets),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        valueSuggestions.shareTargets.forEach { target ->
                            val selected = target.id in selectedShareUserIds
                            if (miuix) {
                                MiuixCheckboxPreference(
                                    title = target.email.ifBlank { target.id },
                                    checked = selected,
                                    onCheckedChange = { checked ->
                                        selectedShareUserIds = if (checked) {
                                            selectedShareUserIds + target.id
                                        } else {
                                            selectedShareUserIds - target.id
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                insideMargin = PaddingValues(horizontal = 0.dp, vertical = 4.dp),
                                )
                            } else {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            selectedShareUserIds = if (selected) {
                                                selectedShareUserIds - target.id
                                            } else {
                                                selectedShareUserIds + target.id
                                            }
                                        }
                                        .padding(vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    AppCheckbox(checked = selected, onCheckedChange = null)
                                    Text(
                                        text = target.email.ifBlank { target.id },
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.padding(start = 8.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            }
            if (!miuix) {
                Spacer(Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isEdit && onDelete != null) {
                        AppTextAction(
                            text = stringResource(R.string.common_delete),
                            onClick = onDelete,
                            destructive = true,
                        )
                    }
                    AppSecondaryButton(
                        text = stringResource(R.string.common_cancel),
                        onClick = onDismiss,
                    )
                    AppPrimaryButton(
                        text = stringResource(R.string.common_save),
                        onClick = save,
                        enabled = canSave,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            }
            if (miuix) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isEdit && onDelete != null) {
                        AppTextAction(
                            text = stringResource(R.string.common_delete),
                            onClick = onDelete,
                            destructive = true,
                        )
                    }
                    AppSecondaryButton(
                        text = stringResource(R.string.common_cancel),
                        onClick = onDismiss,
                    )
                    AppPrimaryButton(
                        text = stringResource(R.string.common_save),
                        onClick = save,
                        enabled = canSave,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }

    if (filterSheetOpen) {
        BrowseOptionsSheet(
            initialOptions = options,
            onConfirm = {
                options = it
                filterSheetOpen = false
            },
            onDismiss = { filterSheetOpen = false },
            contentType = contentType,
            // A smart list stores conditions only; sorting stays a view preference.
            showsSort = false,
            // Metadata suggestions are scoped to the libraries the list already limits itself to
            // (mirrors the original, which passes the selected library ids).
            suggestionLibraryIds = selectedLibraryIds.sorted().takeIf { it.isNotEmpty() },
        )
    }
}

@Composable
private fun SmartListBasicCard(content: @Composable ColumnScope.() -> Unit) {
    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        MiuixPanelCard {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                content = content,
            )
        }
        return
    }
    Column(content = content)
}

@Composable
private fun SmartListSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        MiuixPanelSection(title) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                content = content,
            )
        }
        return
    }
    SheetLabel(title)
    Column(content = content)
}

@Composable
private fun SmartListValueRow(
    title: String,
    value: String,
    onClick: () -> Unit,
    expandable: Boolean = false,
) {
    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp)
                .clickable(onClick = onClick)
                .padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MiuixText(title, style = MiuixTheme.textStyles.body1, modifier = Modifier.weight(1f))
            MiuixText(
                value,
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            MiuixIcon(
                if (expandable) Icons.Filled.ExpandMore else Icons.Filled.ChevronRight,
                contentDescription = null,
                tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
        return
    }
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
    ) {
        Text(title)
        Spacer(Modifier.weight(1f))
        Text(value, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SheetLabel(text: String) {
    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        MiuixText(
            text = text,
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.padding(top = 12.dp, bottom = 8.dp),
        )
        return
    }
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 20.dp, bottom = 8.dp),
    )
}

/** Library scope row (only the fields the editor needs). */
data class SmartListLibraryOption(val id: String, val name: String)

/** Sources the editor needs: library scope plus (admins only) sharing. */
data class SmartListValueSuggestions(
    val libraries: List<SmartListLibraryOption> = emptyList(),
    val isAdmin: Boolean = false,
    val shareTargets: List<SmartListShareTargetDto> = emptyList(),
)

/** Self-contained suggestion source for the editor; callers need no changes. */
@HiltViewModel
class SmartListEditSuggestionsViewModel @Inject constructor(
    private val libraryRepository: LibraryRepository,
    private val smartListRepository: SmartListRepository,
    private val configStore: ServerConfigStore,
) : ViewModel() {

    private val _suggestions = MutableStateFlow(SmartListValueSuggestions())
    val suggestions: StateFlow<SmartListValueSuggestions> = _suggestions.asStateFlow()

    init {
        viewModelScope.launch {
            val isAdmin = configStore.config.first()?.isAdmin == true
            _suggestions.value = SmartListValueSuggestions(
                libraries = runCatching { libraryRepository.libraries() }
                    .getOrDefault(emptyList())
                    .map { SmartListLibraryOption(id = it.id, name = it.name) },
                isAdmin = isAdmin,
                // share-targets is admin-only: requesting it as a regular user would fail.
                shareTargets = if (isAdmin) {
                    runCatching { smartListRepository.shareTargets() }.getOrDefault(emptyList())
                } else {
                    emptyList()
                },
            )
        }
    }
}

/** Admin visibility choices, in the same order as the dedicated sharing sheet. */
private val VisibilityOptions = listOf(
    SmartListVisibilityPrivate,
    SmartListVisibilityPublic,
    SmartListVisibilityShared,
)

private fun visibilityLabel(option: String): Int = when (option) {
    SmartListVisibilityPublic -> R.string.smartlist_visibility_public
    SmartListVisibilityShared -> R.string.smartlist_visibility_shared
    else -> R.string.smartlist_visibility_private
}
