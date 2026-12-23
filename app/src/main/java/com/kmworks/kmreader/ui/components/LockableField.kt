package com.kmworks.kmreader.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kmworks.kmreader.R
import com.kmworks.kmreader.ui.theme.AppUiStyle
import com.kmworks.kmreader.ui.theme.LocalAppUiStyle
import top.yukonga.miuix.kmp.basic.Icon as MiuixIcon
import top.yukonga.miuix.kmp.basic.IconButton as MiuixIconButton
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * Per-field lock components for metadata editing (mirrors iOS SeriesEditSheet/BookEditSheet semantics):
 * - the initial lock state comes from the server DTO's xxxLock fields;
 * - editing content locks automatically; the lock icon can be toggled manually (including unlock);
 * - on save, the current value is submitted explicitly only when the lock state changed relative
 *   to its initial value (either direction) (true = lock / false = unlock); unchanged submits null
 *   (leaves the server lock state untouched) — see [lockUpdate].
 */

/** Editing state of a single text field: content + lock; editing locks automatically. */
internal class LockedField(initial: String, initialLocked: Boolean = false) {
    var value by mutableStateOf(initial)
    var locked by mutableStateOf(initialLocked)

    fun edit(newValue: String) {
        value = newValue
        locked = true
    }
}

@Composable
internal fun rememberLockedField(initial: String, initialLocked: Boolean = false): LockedField =
    remember(initial, initialLocked) { LockedField(initial, initialLocked) }

/**
 * Lock submit value: lock state changed relative to its initial value (either direction) → submit
 * the current value explicitly; unchanged → null. All three edit sheets follow this rule for
 * book/series update bodies.
 */
internal fun lockUpdate(current: Boolean, initial: Boolean): Boolean? =
    current.takeIf { it != initial }

/** Lock toggle icon (filled = locked, outlined translucent = unlocked). */
@Composable
internal fun LockToggle(locked: Boolean, onToggle: () -> Unit, enabled: Boolean = true) {
    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        MiuixIconButton(onClick = onToggle, enabled = enabled) {
            MiuixIcon(
                if (locked) Icons.Filled.Lock else Icons.Filled.LockOpen,
                contentDescription = stringResource(if (locked) R.string.lock_locked else R.string.lock_unlocked),
                tint = if (locked) MiuixTheme.colorScheme.primary
                else MiuixTheme.colorScheme.onSurfaceSecondary,
                modifier = Modifier.size(18.dp),
            )
        }
        return
    }
    IconButton(onClick = onToggle, enabled = enabled) {
        Icon(
            if (locked) Icons.Filled.Lock else Icons.Filled.LockOpen,
            contentDescription = stringResource(if (locked) R.string.lock_locked else R.string.lock_unlocked),
            tint = if (locked) MaterialTheme.colorScheme.onSurface
            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
internal fun MetadataDeleteButton(
    contentDescription: String,
    onClick: () -> Unit,
) {
    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        MiuixIconButton(onClick = onClick) {
            MiuixIcon(
                Icons.Filled.Delete,
                contentDescription = contentDescription,
                tint = MiuixTheme.colorScheme.error,
                modifier = Modifier.size(18.dp),
            )
        }
        return
    }
    IconButton(onClick = onClick) {
        Icon(
            Icons.Filled.Delete,
            contentDescription = contentDescription,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
internal fun MetadataEntryText(
    text: String,
    modifier: Modifier = Modifier,
    secondary: Boolean = false,
    maxLines: Int = 1,
) {
    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        MiuixText(
            text = text,
            style = if (secondary) MiuixTheme.textStyles.body2 else MiuixTheme.textStyles.body1,
            color = if (secondary) {
                MiuixTheme.colorScheme.onSurfaceVariantSummary
            } else {
                MiuixTheme.colorScheme.onSurface
            },
            modifier = modifier,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
        )
        return
    }
    Text(
        text = text,
        style = if (secondary) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
        color = if (secondary) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
        modifier = modifier,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
internal fun MetadataSectionTitle(
    text: String,
    modifier: Modifier = Modifier,
) {
    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        MiuixText(
            text = text,
            style = MiuixTheme.textStyles.main,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = modifier,
        )
        return
    }
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

/** A single Miuix form card; Material keeps the original flat field flow. */
@Composable
internal fun MetadataEditCard(content: @Composable ColumnScope.() -> Unit) {
    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        MiuixPanelCard {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content,
            )
        }
    } else {
        Column(content = content)
    }
}

/**
 * Lockable text field: lock toggle on the right; editing locks automatically (mirrors lockToggle + onChange auto-lock).
 * [isError]/[supportingText] surface a format problem (e.g. a release date that is not ISO) without hiding the value.
 */
@Composable
internal fun LockableTextField(
    label: String,
    field: LockedField,
    singleLine: Boolean = true,
    placeholder: String = "",
    isError: Boolean = false,
    supportingText: String? = null,
) {
    val miuix = LocalAppUiStyle.current == AppUiStyle.Miuix
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = if (miuix) 16.dp else 0.dp,
                vertical = if (miuix) 8.dp else 4.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppFormTextField(
            value = field.value,
            onValueChange = { field.edit(it) },
            label = label,
            placeholder = placeholder.takeIf { it.isNotBlank() },
            singleLine = singleLine,
            minLines = if (singleLine) 1 else 3,
            isError = isError,
            supportingText = supportingText,
            modifier = Modifier.weight(1f),
        )
        LockToggle(locked = field.locked, onToggle = { field.locked = !field.locked })
    }
}

/**
 * Enum-typed field: label + a row of selectable chips (status/reading direction; values are the
 * server enum tokens). Selecting a new option locks automatically; the lock toggle on the right
 * can be switched manually.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LockableChoiceRow(
    label: String,
    options: List<String>,
    selected: String,
    optionLabel: (String) -> String,
    locked: Boolean,
    onToggleLock: () -> Unit,
    onSelect: (String) -> Unit,
    lockEnabled: Boolean = true,
) {
    val miuix = LocalAppUiStyle.current == AppUiStyle.Miuix
    if (miuix) {
        LockableDropdownRow(
            label = label,
            options = options,
            selected = selected,
            optionLabel = optionLabel,
            locked = locked,
            onToggleLock = onToggleLock,
            onSelect = onSelect,
            lockEnabled = lockEnabled,
        )
        return
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = if (miuix) 16.dp else 0.dp,
                end = if (miuix) 16.dp else 0.dp,
                top = 12.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (miuix) {
            MiuixText(
                label,
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.weight(1f),
            )
        } else {
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
        }
        LockToggle(locked = locked, onToggle = onToggleLock, enabled = lockEnabled)
    }
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = if (miuix) 16.dp else 0.dp)
            .padding(bottom = if (miuix) 10.dp else 0.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { option ->
            AppChoiceChip(
                selected = selected == option,
                onClick = { onSelect(option) },
                label = optionLabel(option),
            )
        }
    }
}

/**
 * Dropdown counterpart to [LockableChoiceRow] for long option lists such as languages. The selected
 * value stays visible when the menu is closed; choosing a different value locks the field via onSelect.
 */
@Composable
internal fun LockableDropdownRow(
    label: String,
    options: List<String>,
    selected: String,
    optionLabel: (String) -> String,
    locked: Boolean,
    onToggleLock: () -> Unit,
    onSelect: (String) -> Unit,
    lockEnabled: Boolean = true,
) {
    val miuix = LocalAppUiStyle.current == AppUiStyle.Miuix
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = if (miuix) 16.dp else 0.dp,
                end = if (miuix) 16.dp else 0.dp,
                top = 12.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (miuix) {
            MiuixText(
                label,
                style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.weight(1f),
            )
        } else {
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = if (miuix) 16.dp else 0.dp)
            .padding(bottom = if (miuix) 10.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppDropdownField(
            selectedLabel = optionLabel(selected),
            options = options.map { option -> option to optionLabel(option) },
            onSelect = { option -> if (option != selected) onSelect(option) },
            modifier = Modifier.weight(1f),
        )
        LockToggle(locked = locked, onToggle = onToggleLock, enabled = lockEnabled)
    }
}

/**
 * List section (genres/tags/links/aliases/sharing labels): title + lock toggle, rows + delete + add.
 * Adding/removing entries is the caller's responsibility for setting the matching lock (edits auto-lock).
 */
@Composable
internal fun LockableListSection(
    title: String,
    locked: Boolean,
    onToggleLock: () -> Unit,
    entries: List<String>,
    onRemove: (Int) -> Unit,
    addLabel: String,
    onAdd: (String, String) -> Unit,
    primaryLabel: String? = null,
    secondaryLabel: String? = null,
    primaryPlaceholder: String = "",
    secondaryPlaceholder: String = "",
) {
    var primary by remember { mutableStateOf("") }
    var secondary by remember { mutableStateOf("") }
    val needsValue = primaryLabel != null
    val canAdd = primary.isNotBlank() && (!needsValue || secondary.isNotBlank())
    val miuix = LocalAppUiStyle.current == AppUiStyle.Miuix

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = if (miuix) 16.dp else 0.dp)
            .padding(top = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (miuix) {
            MiuixText(
                title,
                style = MiuixTheme.textStyles.main,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.weight(1f),
            )
        } else {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
        }
        LockToggle(locked = locked, onToggle = onToggleLock)
    }
    entries.forEachIndexed { index, entry ->
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (miuix) 16.dp else 0.dp)
                .padding(vertical = if (miuix) 4.dp else 0.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (miuix) {
                MiuixText(
                    entry,
                    style = MiuixTheme.textStyles.body1,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            } else {
                Text(
                    entry,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
            }
            if (miuix) {
                MiuixIconButton(onClick = { onRemove(index) }) {
                    MiuixIcon(
                        Icons.Filled.Delete,
                        contentDescription = stringResource(R.string.common_delete),
                        tint = MiuixTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp),
                    )
                }
            } else {
                IconButton(onClick = { onRemove(index) }) {
                    Icon(
                        Icons.Filled.Delete,
                        contentDescription = stringResource(R.string.common_delete),
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
    if (primaryLabel == null) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (miuix) 16.dp else 0.dp)
                .padding(vertical = if (miuix) 4.dp else 0.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppFormTextField(
                value = primary,
                onValueChange = { primary = it },
                label = title,
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
        }
    } else {
        AppFormTextField(
            value = primary,
            onValueChange = { primary = it },
            label = primaryLabel,
            placeholder = primaryPlaceholder.takeIf { it.isNotBlank() },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (miuix) 16.dp else 0.dp),
        )
        AppFormTextField(
            value = secondary,
            onValueChange = { secondary = it },
            label = secondaryLabel ?: "",
            placeholder = secondaryPlaceholder.takeIf { it.isNotBlank() },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (miuix) 16.dp else 0.dp),
        )
    }
    if (miuix) {
        AppSecondaryButton(
            text = addLabel,
            onClick = {
                onAdd(primary.trim(), secondary.trim())
                primary = ""
                secondary = ""
            },
            enabled = canAdd,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(top = 0.dp, bottom = 10.dp),
        )
        return
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            addLabel,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        IconButton(
            onClick = {
                onAdd(primary.trim(), secondary.trim())
                primary = ""
                secondary = ""
            },
            enabled = canAdd,
        ) {
            Icon(Icons.Filled.Add, contentDescription = addLabel, modifier = Modifier.size(18.dp))
        }
    }
}
