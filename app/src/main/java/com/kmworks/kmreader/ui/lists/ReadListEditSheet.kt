package com.kmworks.kmreader.ui.lists

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import com.kmworks.kmreader.ui.components.AppModalDialog
import com.kmworks.kmreader.ui.components.AppFormTextField
import com.kmworks.kmreader.ui.components.AppPrimaryButton
import com.kmworks.kmreader.ui.components.AppSecondaryButton
import com.kmworks.kmreader.ui.components.AppSwitch
import com.kmworks.kmreader.ui.components.AppTextAction
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import com.kmworks.kmreader.R
import com.kmworks.kmreader.ui.components.MiuixPanelCard
import com.kmworks.kmreader.ui.components.MiuixPanelHeader
import com.kmworks.kmreader.ui.theme.AppUiStyle
import com.kmworks.kmreader.ui.theme.LocalAppUiStyle
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** New/edit read list sheet (mirrors ReadListEditSheet.swift: name/summary/ordered; delete in edit mode). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReadListEditSheet(
    onSave: (name: String, summary: String, ordered: Boolean) -> Unit,
    onDismiss: () -> Unit,
    initialName: String = "",
    initialSummary: String = "",
    initialOrdered: Boolean = true,
    isEdit: Boolean = false,
    onDelete: (() -> Unit)? = null,
    /** A create/update is in flight: the save button is disabled so a double tap cannot create two lists. */
    busy: Boolean = false,
    /** Shown above the buttons after a failed create; the sheet stays open so the input is not lost. */
    errorText: String? = null,
    /** Names of the existing lists of this kind; a create is blocked when the name is taken. */
    existingNames: List<String> = emptyList(),
    /** Offers an existing list that matches (or contains) the typed name; tapping it reuses that list
     *  instead of creating a near-duplicate. */
    onUseExisting: ((name: String) -> Unit)? = null,
) {
    var name by remember { mutableStateOf(initialName) }
    var summary by remember { mutableStateOf(initialSummary) }
    var ordered by remember { mutableStateOf(initialOrdered) }
    val trimmedName = name.trim()
    // Creation only: renaming an existing list to a name that is already taken is the same duplicate.
    val duplicate = !isEdit && existingNames.any { it.equals(trimmedName, ignoreCase = true) }
    val matches = remember(existingNames, trimmedName, isEdit) {
        if (isEdit || trimmedName.isEmpty()) {
            emptyList()
        } else {
            existingNames.filter { it.contains(trimmedName, ignoreCase = true) }.take(3)
        }
    }

    val miuix = LocalAppUiStyle.current == AppUiStyle.Miuix
    val title = stringResource(if (isEdit) R.string.readlist_edit_title else R.string.readlist_new_title)
    AppModalDialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .then(if (miuix) Modifier.heightIn(max = 560.dp) else Modifier)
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
            val formContent: @Composable ColumnScope.() -> Unit = {
            AppFormTextField(
                value = name,
                onValueChange = { name = it },
                label = stringResource(R.string.common_name),
                singleLine = true,
                isError = duplicate,
                supportingText = if (duplicate) stringResource(R.string.lists_name_exists) else null,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
            )
            // Existing lists as suggestions: reuse one instead of creating a near-duplicate.
            if (!isEdit && onUseExisting != null && matches.isNotEmpty()) {
                if (miuix) {
                    MiuixText(
                        text = stringResource(R.string.lists_existing_matches),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                } else {
                    Text(
                        text = stringResource(R.string.lists_existing_matches),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                matches.forEach { existing ->
                    if (miuix) {
                        MiuixText(
                            text = existing,
                            style = MiuixTheme.textStyles.body1,
                            color = MiuixTheme.colorScheme.primary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onUseExisting?.invoke(existing) }
                                .padding(vertical = 6.dp),
                        )
                    } else {
                        Text(
                            text = existing,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onUseExisting?.invoke(existing) }
                                .padding(vertical = 6.dp),
                        )
                    }
                }
            }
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

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (miuix) {
                    MiuixText(
                        text = stringResource(R.string.lists_ordered_toggle),
                        style = MiuixTheme.textStyles.body1,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Text(
                        text = stringResource(R.string.lists_ordered_toggle),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f),
                    )
                }
                AppSwitch(checked = ordered, onCheckedChange = { ordered = it })
            }

            if (errorText != null) {
                if (miuix) {
                    MiuixText(
                        text = errorText,
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                } else {
                    Text(
                        text = errorText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
            }

            if (!miuix) {
                Spacer(Modifier.height(24.dp))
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
                        onClick = { onSave(name.trim(), summary.trim(), ordered) },
                        enabled = name.isNotBlank() && !busy && !duplicate,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            }
            if (miuix) {
                MiuixPanelCard {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        content = formContent,
                    )
                }
            } else {
                Column(content = formContent)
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
                        onClick = { onSave(name.trim(), summary.trim(), ordered) },
                        enabled = name.isNotBlank() && !busy && !duplicate,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}
