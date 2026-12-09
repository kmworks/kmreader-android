package com.kmworks.kmreader.ui.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.kmworks.kmreader.R
import com.kmworks.kmreader.ui.components.AppDialogHeader
import com.kmworks.kmreader.ui.components.AppFormTextField
import com.kmworks.kmreader.ui.components.AppModalDialog
import com.kmworks.kmreader.ui.components.AppSecondaryButton
import com.kmworks.kmreader.ui.components.AppTabBar
import com.kmworks.kmreader.ui.components.MetadataEntryText
import kotlinx.serialization.json.JsonObject

private enum class BookBatchTab {
    SHARED,
    PER_BOOK,
}

/**
 * Editor-only counterpart of iOS BookBatchEditSheet (PR #1343).
 *
 * The screen supplies already loaded baselines and owns the sequential batch controller/network
 * requests. This sheet owns only edit state, validates it, then returns one non-empty PATCH body per
 * changed book. Empty bodies are filtered out here so the parent can never send an empty request.
 */
@Composable
fun BookBatchEditSheet(
    books: List<BookBatchMetadataRow>,
    selectedBookIds: List<String> = books.map { it.id },
    saving: Boolean = false,
    completedCount: Int = 0,
    totalCount: Int = selectedBookIds.size,
    loadError: String? = null,
    onRetryLoad: (() -> Unit)? = null,
    onSave: (Map<String, JsonObject>) -> Unit,
    onDismiss: () -> Unit,
) {
    var tab by rememberSaveable { mutableStateOf(BookBatchTab.SHARED) }
    var shared by remember(selectedBookIds) { mutableStateOf(BookBatchSharedMetadata()) }
    var rows by remember(selectedBookIds) { mutableStateOf(books) }
    var showValidationError by remember(selectedBookIds) { mutableStateOf(false) }
    // A retry may supply additional baselines. Keep edits in rows that were already loaded instead of
    // resetting shared/per-book work whenever the parent publishes a new partial result.
    LaunchedEffect(books) {
        val previous = rows.associateBy { it.id }
        rows = books.map { fresh ->
            val edited = previous[fresh.id]
            if (edited != null && (edited.dirtyFields.isNotEmpty() || edited.touchedLocks.isNotEmpty())) edited else fresh
        }
    }
    LaunchedEffect(shared, rows) { showValidationError = false }

    val hasChanges = shared.enabledFields.isNotEmpty() || rows.any {
        it.dirtyFields.isNotEmpty() || it.touchedLocks.isNotEmpty()
    }

    fun updateRow(updated: BookBatchMetadataRow) {
        rows = rows.map { if (it.id == updated.id) updated else it }
    }

    AppModalDialog(onDismissRequest = { if (!saving) onDismiss() }) {
        Column(modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 28.dp)) {
            AppDialogHeader(
                title = pluralStringResource(
                    R.plurals.batch_books_edit_title,
                    selectedBookIds.size,
                    selectedBookIds.size,
                ),
                onDismiss = onDismiss,
                enabled = !saving,
            )
            AppTabBar(
                labels = listOf(
                    stringResource(R.string.batch_tab_shared_fields),
                    stringResource(R.string.batch_tab_per_book),
                ),
                selectedIndex = tab.ordinal,
                onSelect = { if (!saving) tab = BookBatchTab.entries[it] },
                modifier = Modifier.fillMaxWidth(),
            )

            // A LazyColumn is essential here: each per-book item owns five fields, and composing the
            // entire selection inside one verticalScroll would turn a large batch into hundreds of fields.
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .heightIn(max = 540.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (tab == BookBatchTab.SHARED) {
                    item(key = "shared_hint") {
                        MetadataEntryText(
                            text = pluralStringResource(
                                R.plurals.batch_books_shared_hint,
                                selectedBookIds.size,
                                selectedBookIds.size,
                            ),
                            secondary = true,
                            maxLines = 4,
                        )
                    }
                    item(key = BookBatchSharedField.SUMMARY) {
                        BatchEnabledField(
                            title = stringResource(R.string.book_summary),
                            enabled = BookBatchSharedField.SUMMARY in shared.enabledFields,
                            locked = shared.locked(BookBatchSharedField.SUMMARY),
                            busy = saving,
                            onEnabledChange = {
                                shared = shared.withFieldEnabled(BookBatchSharedField.SUMMARY, it)
                            },
                            onLockedChange = { shared = shared.withLock(BookBatchSharedField.SUMMARY, it) },
                            hint = stringResource(R.string.batch_metadata_empty_clears),
                        ) {
                            AppFormTextField(
                                value = shared.summary,
                                onValueChange = { shared = shared.copy(summary = it) },
                                label = stringResource(R.string.book_summary),
                                singleLine = false,
                                minLines = 3,
                                enabled = !saving,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    item(key = BookBatchSharedField.RELEASE_DATE) {
                        val enabled = BookBatchSharedField.RELEASE_DATE in shared.enabledFields
                        val invalid = enabled && !isValidIsoDateOrEmpty(shared.releaseDate)
                        BatchEnabledField(
                            title = stringResource(R.string.detail_field_release_date),
                            enabled = enabled,
                            locked = shared.locked(BookBatchSharedField.RELEASE_DATE),
                            busy = saving,
                            onEnabledChange = {
                                shared = shared.withFieldEnabled(BookBatchSharedField.RELEASE_DATE, it)
                            },
                            onLockedChange = { shared = shared.withLock(BookBatchSharedField.RELEASE_DATE, it) },
                            hint = stringResource(R.string.batch_metadata_empty_clears),
                        ) {
                            AppFormTextField(
                                value = shared.releaseDate,
                                onValueChange = { shared = shared.copy(releaseDate = it) },
                                label = stringResource(R.string.detail_field_release_date),
                                placeholder = "yyyy-MM-dd",
                                enabled = !saving,
                                isError = invalid,
                                supportingText = if (invalid) {
                                    stringResource(R.string.detail_release_date_invalid)
                                } else {
                                    null
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    item(key = BookBatchSharedField.ISBN) {
                        val enabled = BookBatchSharedField.ISBN in shared.enabledFields
                        val invalid = enabled && !isValidIsbn13OrEmpty(shared.isbn)
                        BatchEnabledField(
                            title = stringResource(R.string.detail_field_isbn),
                            enabled = enabled,
                            locked = shared.locked(BookBatchSharedField.ISBN),
                            busy = saving,
                            onEnabledChange = { shared = shared.withFieldEnabled(BookBatchSharedField.ISBN, it) },
                            onLockedChange = { shared = shared.withLock(BookBatchSharedField.ISBN, it) },
                            hint = stringResource(R.string.batch_metadata_empty_clears),
                        ) {
                            AppFormTextField(
                                value = shared.isbn,
                                onValueChange = { shared = shared.copy(isbn = it) },
                                label = stringResource(R.string.detail_field_isbn),
                                enabled = !saving,
                                isError = invalid,
                                supportingText = if (invalid) {
                                    stringResource(R.string.batch_isbn_invalid)
                                } else {
                                    null
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    item(key = BookBatchSharedField.AUTHORS) {
                        BatchEnabledField(
                            title = stringResource(R.string.detail_section_authors),
                            enabled = BookBatchSharedField.AUTHORS in shared.enabledFields,
                            locked = shared.locked(BookBatchSharedField.AUTHORS),
                            busy = saving,
                            onEnabledChange = { shared = shared.withFieldEnabled(BookBatchSharedField.AUTHORS, it) },
                            onLockedChange = { shared = shared.withLock(BookBatchSharedField.AUTHORS, it) },
                            hint = stringResource(R.string.batch_metadata_replaces_all),
                        ) {
                            BatchPairListEditor(
                                firstLabel = stringResource(R.string.detail_author_name),
                                secondLabel = stringResource(R.string.batch_author_role),
                                addLabel = stringResource(R.string.detail_add_author),
                                values = shared.authors.map { it.name to it.role },
                                busy = saving,
                                onValuesChange = { pairs ->
                                    shared = shared.copy(authors = pairs.map { BatchAuthor(it.first, it.second) })
                                },
                            )
                        }
                    }
                    item(key = BookBatchSharedField.NOTABLE_ENTITIES) {
                        BatchEnabledField(
                            title = stringResource(R.string.edit_tab_entities),
                            enabled = BookBatchSharedField.NOTABLE_ENTITIES in shared.enabledFields,
                            locked = shared.locked(BookBatchSharedField.NOTABLE_ENTITIES),
                            busy = saving,
                            onEnabledChange = {
                                shared = shared.withFieldEnabled(BookBatchSharedField.NOTABLE_ENTITIES, it)
                            },
                            onLockedChange = {
                                shared = shared.withLock(BookBatchSharedField.NOTABLE_ENTITIES, it)
                            },
                            hint = stringResource(R.string.batch_metadata_replaces_all),
                        ) {
                            BatchPairListEditor(
                                firstLabel = stringResource(R.string.batch_entity_kind),
                                secondLabel = stringResource(R.string.common_name),
                                addLabel = stringResource(R.string.notable_add),
                                values = shared.notableEntities.map { it.kind to it.name },
                                busy = saving,
                                onValuesChange = { pairs ->
                                    shared = shared.copy(
                                        notableEntities = pairs.map { BatchNotableEntity(it.first, it.second) },
                                    )
                                },
                            )
                        }
                    }
                    item(key = BookBatchSharedField.TAGS) {
                        BatchEnabledField(
                            title = stringResource(R.string.detail_section_tags),
                            enabled = BookBatchSharedField.TAGS in shared.enabledFields,
                            locked = shared.locked(BookBatchSharedField.TAGS),
                            busy = saving,
                            onEnabledChange = { shared = shared.withFieldEnabled(BookBatchSharedField.TAGS, it) },
                            onLockedChange = { shared = shared.withLock(BookBatchSharedField.TAGS, it) },
                            hint = stringResource(R.string.batch_metadata_replaces_all),
                        ) {
                            BatchStringListEditor(
                                label = stringResource(R.string.detail_section_tags),
                                addLabel = stringResource(R.string.detail_add_tag),
                                values = shared.tags,
                                busy = saving,
                                onValuesChange = { shared = shared.copy(tags = it) },
                            )
                        }
                    }
                    item(key = BookBatchSharedField.LINKS) {
                        BatchEnabledField(
                            title = stringResource(R.string.detail_section_links),
                            enabled = BookBatchSharedField.LINKS in shared.enabledFields,
                            locked = shared.locked(BookBatchSharedField.LINKS),
                            busy = saving,
                            onEnabledChange = { shared = shared.withFieldEnabled(BookBatchSharedField.LINKS, it) },
                            onLockedChange = { shared = shared.withLock(BookBatchSharedField.LINKS, it) },
                            hint = stringResource(R.string.batch_metadata_replaces_all),
                        ) {
                            BatchPairListEditor(
                                firstLabel = stringResource(R.string.detail_field_link_name),
                                secondLabel = stringResource(R.string.detail_field_link_url),
                                addLabel = stringResource(R.string.detail_add_link),
                                values = shared.links.map { it.label to it.url },
                                busy = saving,
                                onValuesChange = { pairs ->
                                    shared = shared.copy(links = pairs.map { BatchLink(it.first, it.second) })
                                },
                            )
                        }
                    }
                } else {
                    loadError?.let { message ->
                        item(key = "load_error") {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = message,
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                if (onRetryLoad != null) {
                                    AppSecondaryButton(
                                        text = stringResource(R.string.common_retry),
                                        onClick = onRetryLoad,
                                        enabled = !saving,
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                        }
                    }
                    item(key = "per_book_hint") {
                        MetadataEntryText(
                            text = stringResource(R.string.batch_books_per_book_hint),
                            secondary = true,
                            maxLines = 5,
                        )
                    }
                    item(key = "number_helpers") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            AppSecondaryButton(
                                text = stringResource(R.string.batch_books_copy_sort_to_number),
                                onClick = { rows = rows.map { it.copyNumberSortToNumber() } },
                                enabled = !saving && rows.isNotEmpty(),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                AppSecondaryButton(
                                    text = stringResource(R.string.batch_books_decrement_all),
                                    onClick = { rows = rows.map { it.shiftedNumberSort(-1.0) ?: it } },
                                    enabled = !saving && rows.isNotEmpty(),
                                    modifier = Modifier.weight(1f),
                                )
                                AppSecondaryButton(
                                    text = stringResource(R.string.batch_books_increment_all),
                                    onClick = { rows = rows.map { it.shiftedNumberSort(1.0) ?: it } },
                                    enabled = !saving && rows.isNotEmpty(),
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                    items(items = rows, key = { it.id }) { row ->
                        BookBatchRowEditor(
                            row = row,
                            busy = saving,
                            onChange = ::updateRow,
                        )
                    }
                }
            }

            if (showValidationError) {
                Text(
                    text = stringResource(R.string.batch_validation_invalid),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            BatchDialogActions(
                saving = saving,
                completedCount = completedCount,
                totalCount = totalCount,
                canSave = hasChanges,
                onSave = {
                    if (validateBookBatchMetadata(shared, rows).isEmpty()) {
                        val bodies = buildBookBatchMetadataBodies(shared, rows, selectedBookIds)
                            .filterValues { it.isNotEmpty() }
                        if (bodies.isNotEmpty()) onSave(bodies)
                    } else {
                        showValidationError = true
                    }
                },
                onDismiss = onDismiss,
            )
        }
    }
}

@Composable
private fun BookBatchRowEditor(
    row: BookBatchMetadataRow,
    busy: Boolean,
    onChange: (BookBatchMetadataRow) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MetadataEntryText(text = row.title.ifBlank { row.id })
        BatchLockableTextField(
            label = stringResource(R.string.common_title),
            value = row.title,
            locked = row.titleLocked,
            busy = busy,
            onValueChange = { onChange(row.withEditedValue(PerBookMetadataField.TITLE, it)) },
            onLockedChange = { onChange(row.withTouchedLock(PerBookMetadataField.TITLE, it)) },
            isError = PerBookMetadataField.TITLE in row.dirtyFields && row.title.isBlank(),
            supportingText = if (PerBookMetadataField.TITLE in row.dirtyFields && row.title.isBlank()) {
                stringResource(R.string.batch_title_required)
            } else {
                null
            },
        )
        BatchLockableTextField(
            label = stringResource(R.string.detail_field_number),
            value = row.number,
            locked = row.numberLocked,
            busy = busy,
            onValueChange = { onChange(row.withEditedValue(PerBookMetadataField.NUMBER, it)) },
            onLockedChange = { onChange(row.withTouchedLock(PerBookMetadataField.NUMBER, it)) },
            isError = PerBookMetadataField.NUMBER in row.dirtyFields && row.number.isBlank(),
            supportingText = if (PerBookMetadataField.NUMBER in row.dirtyFields && row.number.isBlank()) {
                stringResource(R.string.batch_number_required)
            } else {
                null
            },
        )
        val sortInvalid = PerBookMetadataField.NUMBER_SORT in row.dirtyFields &&
            !isValidFiniteNumberSort(row.numberSort)
        BatchLockableTextField(
            label = stringResource(R.string.detail_field_sort_number),
            value = row.numberSort,
            locked = row.numberSortLocked,
            busy = busy,
            onValueChange = { onChange(row.withEditedValue(PerBookMetadataField.NUMBER_SORT, it)) },
            onLockedChange = { onChange(row.withTouchedLock(PerBookMetadataField.NUMBER_SORT, it)) },
            isError = sortInvalid,
            supportingText = if (sortInvalid) stringResource(R.string.batch_number_sort_invalid) else null,
        )
        val dateInvalid = PerBookMetadataField.RELEASE_DATE in row.dirtyFields &&
            !isValidIsoDateOrEmpty(row.releaseDate)
        BatchLockableTextField(
            label = stringResource(R.string.detail_field_release_date),
            value = row.releaseDate,
            locked = row.releaseDateLocked,
            busy = busy,
            onValueChange = { onChange(row.withEditedValue(PerBookMetadataField.RELEASE_DATE, it)) },
            onLockedChange = { onChange(row.withTouchedLock(PerBookMetadataField.RELEASE_DATE, it)) },
            placeholder = "yyyy-MM-dd",
            isError = dateInvalid,
            supportingText = if (dateInvalid) stringResource(R.string.detail_release_date_invalid) else null,
        )
        val isbnInvalid = PerBookMetadataField.ISBN in row.dirtyFields && !isValidIsbn13OrEmpty(row.isbn)
        BatchLockableTextField(
            label = stringResource(R.string.detail_field_isbn),
            value = row.isbn,
            locked = row.isbnLocked,
            busy = busy,
            onValueChange = { onChange(row.withEditedValue(PerBookMetadataField.ISBN, it)) },
            onLockedChange = { onChange(row.withTouchedLock(PerBookMetadataField.ISBN, it)) },
            isError = isbnInvalid,
            supportingText = if (isbnInvalid) stringResource(R.string.batch_isbn_invalid) else null,
        )
    }
}
