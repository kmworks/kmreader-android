package com.kmworks.kmreader.ui.lists

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ListAlt
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import com.kmworks.kmreader.ui.components.AppModalDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.data.ImageLoaderEntryPoint
import com.kmworks.kmreader.core.local.session.ActiveSession
import com.kmworks.kmreader.data.SampleData.ListEntry
import com.kmworks.kmreader.ui.components.AppFormTextField
import com.kmworks.kmreader.ui.components.AppSecondaryButton
import com.kmworks.kmreader.ui.components.MiuixPanelHeader
import com.kmworks.kmreader.ui.components.MiuixPanelSection
import com.kmworks.kmreader.ui.theme.AppUiStyle
import com.kmworks.kmreader.ui.theme.LocalAppUiStyle
import dagger.hilt.android.EntryPointAccessors
import top.yukonga.miuix.kmp.basic.Icon as MiuixIcon
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** "Add to collection/read list" picker (mirrors CollectionPickerSheet/ReadListPickerSheet; tap = done). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddToListSheet(
    collections: List<ListEntry>,
    readLists: List<ListEntry>,
    onSelect: (ListEntry) -> Unit,
    onDismiss: () -> Unit,
    alreadyInIds: Set<Int> = emptySet(),
    /** Content the picker acts on; a list created from here is born holding it (Komga rejects empty bodies). */
    selection: ListSelection = ListSelection(),
    /** Create a read list seeded with [selection]: on success the new entry is reported back (and immediately
     *  selected). When null — or when [selection] carries no content — the "New Read List" button is hidden. */
    onCreateReadList: ((
        name: String,
        summary: String,
        ordered: Boolean,
        selection: ListSelection,
        onDone: (ListEntry?) -> Unit,
    ) -> Unit)? = null,
    /** Create a collection seeded with the selected series. When null — or without series in [selection] — the
     *  "New Collection" button is hidden; a read-list picker therefore never offers it. */
    onCreateCollection: ((
        name: String,
        ordered: Boolean,
        selection: ListSelection,
        onDone: (ListEntry?) -> Unit,
    ) -> Unit)? = null,
) {
    // On My Device: its collections and read lists exist because a file declares them in ComicInfo.
    // There is no write to perform, so the picker explains that instead of offering a tap that can
    // only fail. Read through the same entry point the cover loader uses, because a composable has
    // no constructor to inject into.
    val context = LocalContext.current
    val entryPoint = remember(context) {
        EntryPointAccessors.fromApplication(
            context.applicationContext,
            ImageLoaderEntryPoint::class.java,
        )
    }
    val sessionManager = remember(entryPoint) { entryPoint.sessionManager() }
    val activeSession by sessionManager.activeSession.collectAsState()
    val localSession = activeSession is ActiveSession.Local

    val showCreateCollection = !localSession &&
        onCreateCollection != null && selection.seriesIds.isNotEmpty()
    val showCreateReadList = !localSession && onCreateReadList != null &&
        (selection.bookIds.isNotEmpty() || selection.seriesIds.isNotEmpty())

    if (localSession) {
        AppModalDialog(onDismissRequest = onDismiss) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.lists_add_to_list_title),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.common_close))
                    }
                }
                Text(
                    text = stringResource(R.string.lists_local_read_only_note),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
                TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) {
                    Text(stringResource(R.string.common_close))
                }
            }
        }
        return
    }

    // Create sub-flow: "readlist" / "collection" / null. A failed create keeps the sheet open with an error
    // instead of silently returning to the picker (the request used to fail with an invisible HTTP 400).
    var createMode by remember { mutableStateOf<String?>(null) }
    var createBusy by remember { mutableStateOf(false) }
    var createFailed by remember { mutableStateOf(false) }
    val closeCreate: () -> Unit = {
        createMode = null
        createBusy = false
        createFailed = false
    }

    // Mirrors the original picker's .searchable: the query filters the candidates by name, while the
    // create actions stay available — a search miss is often exactly when a new list is wanted.
    var query by remember { mutableStateOf("") }
    val visibleCollections = remember(collections, query) { collections.filterByQuery(query) }
    val visibleReadLists = remember(readLists, query) { readLists.filterByQuery(query) }
    val noMatches = query.isNotBlank() && visibleCollections.isEmpty() && visibleReadLists.isEmpty()

    if (createMode == "readlist") {
        ReadListEditSheet(
            onSave = { name, summary, ordered ->
                createFailed = false
                createBusy = true
                onCreateReadList?.invoke(name, summary, ordered, selection) { entry ->
                    createBusy = false
                    if (entry != null) {
                        closeCreate()
                        onSelect(entry)
                        onDismiss()
                    } else {
                        createFailed = true
                    }
                }
            },
            onDismiss = closeCreate,
            busy = createBusy,
            errorText = if (createFailed) stringResource(R.string.lists_create_failed) else null,
            // Reuse an existing read list instead of creating a duplicate (the name is compared
            // case-insensitively; suggestions cover near-matches).
            existingNames = readLists.map { it.title }.distinct(),
            onUseExisting = { existing ->
                readLists.firstOrNull { it.title.equals(existing, ignoreCase = true) }?.let { entry ->
                    closeCreate()
                    if (entry.id !in alreadyInIds) {
                        onSelect(entry)
                    }
                    onDismiss()
                }
            },
        )
        return
    }
    if (createMode == "collection") {
        CollectionEditSheet(
            onSave = { name, ordered ->
                createFailed = false
                createBusy = true
                onCreateCollection?.invoke(name, ordered, selection) { entry ->
                    createBusy = false
                    if (entry != null) {
                        closeCreate()
                        onSelect(entry)
                        onDismiss()
                    } else {
                        createFailed = true
                    }
                }
            },
            onDismiss = closeCreate,
            busy = createBusy,
            errorText = if (createFailed) stringResource(R.string.lists_create_failed) else null,
            existingNames = collections.map { it.title }.distinct(),
            onUseExisting = { existing ->
                collections.firstOrNull { it.title.equals(existing, ignoreCase = true) }?.let { entry ->
                    closeCreate()
                    if (entry.id !in alreadyInIds) {
                        onSelect(entry)
                    }
                    onDismiss()
                }
            },
        )
        return
    }
    val miuix = LocalAppUiStyle.current == AppUiStyle.Miuix
    AppModalDialog(onDismissRequest = onDismiss) {
        if (miuix) {
            Column(
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .fillMaxWidth()
                    .align(Alignment.CenterHorizontally)
                    .heightIn(max = 560.dp)
                    .padding(bottom = 20.dp),
            ) {
                MiuixPanelHeader(
                    title = stringResource(R.string.lists_add_to_list_title),
                    onDismiss = onDismiss,
                )
                AppFormTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = "",
                    placeholder = stringResource(R.string.common_search),
                    leadingIcon = {
                        MiuixIcon(
                            Icons.Filled.Search,
                            contentDescription = null,
                            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                )
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp),
                ) {
                    if (visibleCollections.isNotEmpty()) {
                        MiuixPanelSection(stringResource(R.string.lists_group_collections)) {
                            visibleCollections.forEach { entry ->
                                MiuixListTargetRow(
                                    entry = entry,
                                    imageVector = Icons.Outlined.CollectionsBookmark,
                                    countLabel = pluralStringResource(
                                        R.plurals.lists_series_count,
                                        entry.count,
                                        entry.count,
                                    ),
                                    alreadyIn = entry.id in alreadyInIds,
                                    onClick = {
                                        onSelect(entry)
                                        onDismiss()
                                    },
                                )
                            }
                        }
                    }
                    if (visibleReadLists.isNotEmpty()) {
                        MiuixPanelSection(stringResource(R.string.lists_group_readlists)) {
                            visibleReadLists.forEach { entry ->
                                MiuixListTargetRow(
                                    entry = entry,
                                    imageVector = Icons.AutoMirrored.Outlined.ListAlt,
                                    countLabel = pluralStringResource(
                                        R.plurals.book_count,
                                        entry.count,
                                        entry.count,
                                    ),
                                    alreadyIn = entry.id in alreadyInIds,
                                    onClick = {
                                        onSelect(entry)
                                        onDismiss()
                                    },
                                )
                            }
                        }
                    }
                    if (noMatches) {
                        MiuixText(
                            text = stringResource(R.string.lists_no_matches),
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(start = 4.dp, top = 16.dp),
                        )
                    }
                }
                if (showCreateCollection || showCreateReadList) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (showCreateCollection) {
                            AppSecondaryButton(
                                text = stringResource(R.string.collection_new_action),
                                onClick = { createMode = "collection" },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (showCreateReadList) {
                            AppSecondaryButton(
                                text = stringResource(R.string.readlist_new_action),
                                onClick = { createMode = "readlist" },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        } else {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.lists_add_to_list_title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.common_close))
                }
            }

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(stringResource(R.string.common_search)) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
            )

            if (visibleCollections.isNotEmpty()) {
                GroupLabel(stringResource(R.string.lists_group_collections))
                visibleCollections.forEach { entry ->
                    ListTargetRow(
                        entry = entry,
                        icon = { tint ->
                            Icon(
                                Icons.Outlined.CollectionsBookmark,
                                contentDescription = null,
                                tint = tint,
                            )
                        },
                        countLabel = pluralStringResource(
                            R.plurals.lists_series_count,
                            entry.count,
                            entry.count,
                        ),
                        alreadyIn = entry.id in alreadyInIds,
                        onClick = {
                            onSelect(entry)
                            onDismiss()
                        },
                    )
                }
            }
            if (visibleReadLists.isNotEmpty()) {
                GroupLabel(stringResource(R.string.lists_group_readlists))
                visibleReadLists.forEach { entry ->
                    ListTargetRow(
                        entry = entry,
                        icon = { tint ->
                            Icon(
                                Icons.AutoMirrored.Outlined.ListAlt,
                                contentDescription = null,
                                tint = tint,
                            )
                        },
                        countLabel = pluralStringResource(
                            R.plurals.book_count,
                            entry.count,
                            entry.count,
                        ),
                        alreadyIn = entry.id in alreadyInIds,
                        onClick = {
                            onSelect(entry)
                            onDismiss()
                        },
                    )
                }
            }

            if (noMatches) {
                Text(
                    text = stringResource(R.string.lists_no_matches),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 16.dp),
                )
            }

            if (showCreateCollection) {
                OutlinedButton(
                    onClick = { createMode = "collection" },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp),
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.collection_new_action))
                }
            }
            if (showCreateReadList) {
                OutlinedButton(
                    onClick = { createMode = "readlist" },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = if (showCreateCollection) 8.dp else 16.dp),
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.readlist_new_action))
                }
            }
        }
        }
    }
}

@Composable
private fun MiuixListTargetRow(
    entry: ListEntry,
    imageVector: ImageVector,
    countLabel: String,
    alreadyIn: Boolean,
    onClick: () -> Unit,
) {
    val tint = if (alreadyIn) {
        MiuixTheme.colorScheme.disabledOnSecondaryVariant
    } else {
        MiuixTheme.colorScheme.onSurfaceVariantSummary
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !alreadyIn, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MiuixIcon(imageVector, contentDescription = null, tint = tint)
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            MiuixText(
                text = entry.title,
                style = MiuixTheme.textStyles.body1,
                color = if (alreadyIn) tint else MiuixTheme.colorScheme.onSurface,
                maxLines = 1,
            )
            MiuixText(
                text = countLabel,
                style = MiuixTheme.textStyles.body2,
                color = tint,
                maxLines = 1,
            )
        }
        if (alreadyIn) {
            MiuixIcon(
                Icons.Filled.Check,
                contentDescription = stringResource(R.string.lists_already_in_list),
                tint = MiuixTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun GroupLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
    )
}

/** Selectable target row: icon + name/count; disabled with a check when already a member
 *  (mirrors the EntityPickerSheet row). */
@Composable
private fun ListTargetRow(
    entry: ListEntry,
    icon: @Composable (androidx.compose.ui.graphics.Color) -> Unit,
    countLabel: String,
    alreadyIn: Boolean,
    onClick: () -> Unit,
) {
    val tint = if (alreadyIn) {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !alreadyIn, onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon(tint)
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (alreadyIn) tint else MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = countLabel,
                style = MaterialTheme.typography.bodySmall,
                color = tint,
            )
        }
        if (alreadyIn) {
            Icon(
                Icons.Filled.Check,
                contentDescription = stringResource(R.string.lists_already_in_list),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

/** Case-insensitive name filter for the picker (mirrors the original .searchable predicate). */
private fun List<ListEntry>.filterByQuery(query: String): List<ListEntry> {
    val trimmed = query.trim()
    if (trimmed.isEmpty()) return this
    return filter { it.title.contains(trimmed, ignoreCase = true) }
}
