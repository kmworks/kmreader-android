package com.kmworks.kmreader.ui.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.kmworks.kmreader.R
import com.kmworks.kmreader.ui.components.AppDialogHeader
import com.kmworks.kmreader.ui.components.AppDropdownField
import com.kmworks.kmreader.ui.components.AppFormTextField
import com.kmworks.kmreader.ui.components.AppModalDialog
import com.kmworks.kmreader.ui.components.MetadataEntryText
import com.kmworks.kmreader.ui.components.languageDisplayName
import com.kmworks.kmreader.ui.components.languagePickerOptions
import kotlinx.serialization.json.JsonObject

/**
 * Shared-field series metadata editor matching kmweb and iOS SeriesBatchEditSheet (PR #1343).
 * The parent supplies batch progress and executes the returned body once per selected series; this
 * composable has no network, ViewModel or coroutine ownership.
 */
@Composable
fun SeriesBatchEditSheet(
    seriesIds: List<String>,
    saving: Boolean = false,
    completedCount: Int = 0,
    totalCount: Int = seriesIds.size,
    onSave: (JsonObject) -> Unit,
    onDismiss: () -> Unit,
) {
    var shared by remember(seriesIds) { mutableStateOf(SeriesBatchMetadata()) }
    var showValidationError by remember(seriesIds) { mutableStateOf(false) }
    LaunchedEffect(shared) { showValidationError = false }

    val context = LocalContext.current
    val displayLocale = LocalConfiguration.current.locales[0]
    val notSetLabel = stringResource(R.string.batch_reading_direction_not_set)
    val noneLanguageLabel = stringResource(R.string.common_none)

    AppModalDialog(onDismissRequest = { if (!saving) onDismiss() }) {
        Column(modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 28.dp)) {
            AppDialogHeader(
                title = pluralStringResource(
                    R.plurals.batch_series_edit_title,
                    seriesIds.size,
                    seriesIds.size,
                ),
                onDismiss = onDismiss,
                enabled = !saving,
            )
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .heightIn(max = 540.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "shared_hint") {
                    MetadataEntryText(
                        text = pluralStringResource(
                            R.plurals.batch_series_shared_hint,
                            seriesIds.size,
                            seriesIds.size,
                        ),
                        secondary = true,
                        maxLines = 4,
                    )
                }
                item(key = SeriesBatchSharedField.STATUS) {
                    BatchEnabledField(
                        title = stringResource(R.string.detail_field_status),
                        enabled = SeriesBatchSharedField.STATUS in shared.enabledFields,
                        locked = shared.locked(SeriesBatchSharedField.STATUS),
                        busy = saving,
                        onEnabledChange = {
                            shared = shared.withFieldEnabled(SeriesBatchSharedField.STATUS, it)
                        },
                        onLockedChange = { shared = shared.withLock(SeriesBatchSharedField.STATUS, it) },
                    ) {
                        AppDropdownField(
                            selectedLabel = SeriesEditValues.statusLabel(shared.status, context),
                            options = seriesStatusOptions.map {
                                it to SeriesEditValues.statusLabel(it, context)
                            },
                            onSelect = { shared = shared.copy(status = it) },
                            enabled = !saving,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                item(key = SeriesBatchSharedField.READING_DIRECTION) {
                    BatchEnabledField(
                        title = stringResource(R.string.detail_field_reading_direction),
                        enabled = SeriesBatchSharedField.READING_DIRECTION in shared.enabledFields,
                        locked = shared.locked(SeriesBatchSharedField.READING_DIRECTION),
                        busy = saving,
                        onEnabledChange = {
                            shared = shared.withFieldEnabled(SeriesBatchSharedField.READING_DIRECTION, it)
                        },
                        onLockedChange = {
                            shared = shared.withLock(SeriesBatchSharedField.READING_DIRECTION, it)
                        },
                        hint = stringResource(R.string.batch_series_direction_not_set_hint),
                    ) {
                        val options = listOf<Pair<String?, String>>(null to notSetLabel) +
                            seriesDirectionOptions.map {
                                it to SeriesEditValues.directionLabel(it, context)
                            }
                        AppDropdownField(
                            selectedLabel = shared.readingDirection?.let {
                                SeriesEditValues.directionLabel(it, context)
                            } ?: notSetLabel,
                            options = options,
                            onSelect = { shared = shared.copy(readingDirection = it) },
                            enabled = !saving,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                item(key = SeriesBatchSharedField.PUBLISHER) {
                    BatchEnabledField(
                        title = stringResource(R.string.browse_kind_publisher),
                        enabled = SeriesBatchSharedField.PUBLISHER in shared.enabledFields,
                        locked = shared.locked(SeriesBatchSharedField.PUBLISHER),
                        busy = saving,
                        onEnabledChange = {
                            shared = shared.withFieldEnabled(SeriesBatchSharedField.PUBLISHER, it)
                        },
                        onLockedChange = { shared = shared.withLock(SeriesBatchSharedField.PUBLISHER, it) },
                    ) {
                        AppFormTextField(
                            value = shared.publisher,
                            onValueChange = { shared = shared.copy(publisher = it) },
                            label = stringResource(R.string.browse_kind_publisher),
                            enabled = !saving,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                item(key = SeriesBatchSharedField.LANGUAGE) {
                    BatchEnabledField(
                        title = stringResource(R.string.browse_kind_language),
                        enabled = SeriesBatchSharedField.LANGUAGE in shared.enabledFields,
                        locked = shared.locked(SeriesBatchSharedField.LANGUAGE),
                        busy = saving,
                        onEnabledChange = {
                            shared = shared.withFieldEnabled(SeriesBatchSharedField.LANGUAGE, it)
                        },
                        onLockedChange = { shared = shared.withLock(SeriesBatchSharedField.LANGUAGE, it) },
                        hint = stringResource(R.string.batch_metadata_empty_clears),
                    ) {
                        AppDropdownField(
                            selectedLabel = if (shared.language.isEmpty()) {
                                noneLanguageLabel
                            } else {
                                languageDisplayName(shared.language, displayLocale)
                            },
                            options = languagePickerOptions.map { code ->
                                code to if (code.isEmpty()) {
                                    noneLanguageLabel
                                } else {
                                    languageDisplayName(code, displayLocale)
                                }
                            },
                            onSelect = { shared = shared.copy(language = it) },
                            enabled = !saving,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                item(key = SeriesBatchSharedField.AGE_RATING) {
                    val invalid = SeriesBatchSharedField.AGE_RATING in shared.enabledFields &&
                        !isValidAgeRatingOrEmpty(shared.ageRating)
                    BatchEnabledField(
                        title = stringResource(R.string.browse_kind_age_rating),
                        enabled = SeriesBatchSharedField.AGE_RATING in shared.enabledFields,
                        locked = shared.locked(SeriesBatchSharedField.AGE_RATING),
                        busy = saving,
                        onEnabledChange = {
                            shared = shared.withFieldEnabled(SeriesBatchSharedField.AGE_RATING, it)
                        },
                        onLockedChange = { shared = shared.withLock(SeriesBatchSharedField.AGE_RATING, it) },
                        hint = stringResource(R.string.batch_metadata_empty_clears),
                    ) {
                        AppFormTextField(
                            value = shared.ageRating,
                            onValueChange = { shared = shared.copy(ageRating = it) },
                            label = stringResource(R.string.browse_kind_age_rating),
                            enabled = !saving,
                            isError = invalid,
                            supportingText = if (invalid) {
                                stringResource(R.string.batch_age_rating_invalid)
                            } else {
                                null
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                item(key = SeriesBatchSharedField.GENRES) {
                    BatchEnabledField(
                        title = stringResource(R.string.detail_section_genres),
                        enabled = SeriesBatchSharedField.GENRES in shared.enabledFields,
                        locked = shared.locked(SeriesBatchSharedField.GENRES),
                        busy = saving,
                        onEnabledChange = {
                            shared = shared.withFieldEnabled(SeriesBatchSharedField.GENRES, it)
                        },
                        onLockedChange = { shared = shared.withLock(SeriesBatchSharedField.GENRES, it) },
                        hint = stringResource(R.string.batch_metadata_replaces_all),
                    ) {
                        BatchStringListEditor(
                            label = stringResource(R.string.detail_section_genres),
                            addLabel = stringResource(R.string.detail_add_genre),
                            values = shared.genres,
                            busy = saving,
                            onValuesChange = { shared = shared.copy(genres = it) },
                        )
                    }
                }
                item(key = SeriesBatchSharedField.TAGS) {
                    BatchEnabledField(
                        title = stringResource(R.string.detail_section_tags),
                        enabled = SeriesBatchSharedField.TAGS in shared.enabledFields,
                        locked = shared.locked(SeriesBatchSharedField.TAGS),
                        busy = saving,
                        onEnabledChange = { shared = shared.withFieldEnabled(SeriesBatchSharedField.TAGS, it) },
                        onLockedChange = { shared = shared.withLock(SeriesBatchSharedField.TAGS, it) },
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
                item(key = SeriesBatchSharedField.SHARING_LABELS) {
                    BatchEnabledField(
                        title = stringResource(R.string.detail_section_sharing_labels),
                        enabled = SeriesBatchSharedField.SHARING_LABELS in shared.enabledFields,
                        locked = shared.locked(SeriesBatchSharedField.SHARING_LABELS),
                        busy = saving,
                        onEnabledChange = {
                            shared = shared.withFieldEnabled(SeriesBatchSharedField.SHARING_LABELS, it)
                        },
                        onLockedChange = {
                            shared = shared.withLock(SeriesBatchSharedField.SHARING_LABELS, it)
                        },
                        hint = stringResource(R.string.batch_metadata_replaces_all),
                    ) {
                        BatchStringListEditor(
                            label = stringResource(R.string.detail_section_sharing_labels),
                            addLabel = stringResource(R.string.detail_add_sharing_label),
                            values = shared.sharingLabels,
                            busy = saving,
                            onValuesChange = { shared = shared.copy(sharingLabels = it) },
                        )
                    }
                }
            }

            if (showValidationError) {
                Text(
                    text = stringResource(R.string.batch_age_rating_invalid),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            BatchDialogActions(
                saving = saving,
                completedCount = completedCount,
                totalCount = totalCount,
                canSave = shared.enabledFields.isNotEmpty(),
                onSave = {
                    if (validateSeriesBatchMetadata(shared).isEmpty()) {
                        buildSeriesBatchMetadataBody(shared)?.let(onSave)
                    } else {
                        showValidationError = true
                    }
                },
                onDismiss = onDismiss,
            )
        }
    }
}
