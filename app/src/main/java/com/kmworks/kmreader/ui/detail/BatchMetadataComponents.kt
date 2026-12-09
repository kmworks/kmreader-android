package com.kmworks.kmreader.ui.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.kmworks.kmreader.R
import com.kmworks.kmreader.ui.components.AppFormTextField
import com.kmworks.kmreader.ui.components.AppPrimaryButton
import com.kmworks.kmreader.ui.components.AppSecondaryButton
import com.kmworks.kmreader.ui.components.AppSwitch
import com.kmworks.kmreader.ui.components.LockToggle
import com.kmworks.kmreader.ui.components.MetadataDeleteButton
import com.kmworks.kmreader.ui.components.MetadataEntryText
import com.kmworks.kmreader.ui.components.MetadataSectionTitle

/** Enable switch + lock around one shared field, mirroring iOS BatchMetadataField. */
@Composable
internal fun BatchEnabledField(
    title: String,
    enabled: Boolean,
    locked: Boolean,
    busy: Boolean,
    onEnabledChange: (Boolean) -> Unit,
    onLockedChange: (Boolean) -> Unit,
    hint: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MetadataSectionTitle(text = title, modifier = Modifier.weight(1f))
            if (enabled) {
                LockToggle(locked = locked, onToggle = { if (!busy) onLockedChange(!locked) })
            }
            AppSwitch(
                checked = enabled,
                onCheckedChange = onEnabledChange,
                enabled = !busy,
            )
        }
        if (enabled) {
            content()
            if (hint != null) {
                MetadataEntryText(text = hint, secondary = true, maxLines = 3)
            }
        }
    }
}

@Composable
internal fun BatchStringListEditor(
    label: String,
    addLabel: String,
    values: List<String>,
    busy: Boolean,
    onValuesChange: (List<String>) -> Unit,
) {
    var pending by rememberSaveable { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        values.forEachIndexed { index, value ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                MetadataEntryText(text = value, modifier = Modifier.weight(1f))
                MetadataDeleteButton(
                    contentDescription = stringResource(R.string.common_delete),
                    onClick = {
                        if (!busy) onValuesChange(values.filterIndexed { candidate, _ -> candidate != index })
                    },
                )
            }
        }
        AppFormTextField(
            value = pending,
            onValueChange = { pending = it },
            label = label,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        )
        AppSecondaryButton(
            text = addLabel,
            onClick = {
                onValuesChange(values + pending.trim())
                pending = ""
            },
            enabled = !busy && pending.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Generic name/role, kind/name and label/URL editor used by the three book pair fields. */
@Composable
internal fun BatchPairListEditor(
    firstLabel: String,
    secondLabel: String,
    addLabel: String,
    values: List<Pair<String, String>>,
    busy: Boolean,
    onValuesChange: (List<Pair<String, String>>) -> Unit,
) {
    var first by rememberSaveable { mutableStateOf("") }
    var second by rememberSaveable { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        values.forEachIndexed { index, value ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    MetadataEntryText(text = value.first)
                    MetadataEntryText(text = value.second, secondary = true)
                }
                MetadataDeleteButton(
                    contentDescription = stringResource(R.string.common_delete),
                    onClick = {
                        if (!busy) onValuesChange(values.filterIndexed { candidate, _ -> candidate != index })
                    },
                )
            }
        }
        AppFormTextField(
            value = first,
            onValueChange = { first = it },
            label = firstLabel,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        )
        AppFormTextField(
            value = second,
            onValueChange = { second = it },
            label = secondLabel,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
        )
        AppSecondaryButton(
            text = addLabel,
            onClick = {
                onValuesChange(values + (first.trim() to second.trim()))
                first = ""
                second = ""
            },
            enabled = !busy && first.isNotBlank() && second.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal fun BatchLockableTextField(
    label: String,
    value: String,
    locked: Boolean,
    busy: Boolean,
    onValueChange: (String) -> Unit,
    onLockedChange: (Boolean) -> Unit,
    placeholder: String? = null,
    isError: Boolean = false,
    supportingText: String? = null,
    singleLine: Boolean = true,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        AppFormTextField(
            value = value,
            onValueChange = onValueChange,
            label = label,
            placeholder = placeholder,
            enabled = !busy,
            isError = isError,
            supportingText = supportingText,
            singleLine = singleLine,
            minLines = if (singleLine) 1 else 3,
            modifier = Modifier.weight(1f),
        )
        LockToggle(locked = locked, onToggle = { if (!busy) onLockedChange(!locked) })
    }
}

/** Fixed actions keep completed/total progress visible while the parent owns the actual batch job. */
@Composable
internal fun BatchDialogActions(
    saving: Boolean,
    completedCount: Int,
    totalCount: Int,
    canSave: Boolean,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AppSecondaryButton(
            text = stringResource(R.string.common_cancel),
            onClick = onDismiss,
            enabled = !saving,
            modifier = Modifier.weight(1f),
        )
        AppPrimaryButton(
            text = if (saving) {
                stringResource(R.string.batch_save_progress, completedCount, totalCount)
            } else {
                stringResource(R.string.common_save)
            },
            onClick = onSave,
            enabled = !saving && canSave,
            modifier = Modifier.weight(1f),
        )
    }
}
