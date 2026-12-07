package com.kmworks.kmreader.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kmworks.kmreader.R
import com.kmworks.kmreader.ui.theme.AppUiStyle
import com.kmworks.kmreader.ui.theme.LocalAppUiStyle
import top.yukonga.miuix.kmp.basic.Card as MiuixCard
import top.yukonga.miuix.kmp.basic.Checkbox as MiuixCheckbox
import top.yukonga.miuix.kmp.basic.Icon as MiuixIcon
import top.yukonga.miuix.kmp.basic.IconButton as MiuixIconButton
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator as MiuixInfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.basic.TextField as MiuixTextField
import top.yukonga.miuix.kmp.basic.TextFieldDefaults
import top.yukonga.miuix.kmp.basic.Button as MiuixButton
import top.yukonga.miuix.kmp.basic.ButtonDefaults as MiuixButtonDefaults
import top.yukonga.miuix.kmp.basic.TextButton as MiuixTextButton
import top.yukonga.miuix.kmp.basic.Switch as MiuixSwitch
import top.yukonga.miuix.kmp.basic.TabRow as MiuixTabRow
import top.yukonga.miuix.kmp.basic.TabRowDefaults as MiuixTabRowDefaults
import top.yukonga.miuix.kmp.basic.Slider as MiuixSlider
import top.yukonga.miuix.kmp.basic.SliderDefaults as MiuixSliderDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Shared text input with a real Miuix field in Miuix mode and the original Material field otherwise. */
@Composable
fun AppFormTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    singleLine: Boolean = true,
    minLines: Int = 1,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    isError: Boolean = false,
    supportingText: String? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
) {
    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        Column(modifier = modifier) {
            MiuixTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.fillMaxWidth(),
                label = label.ifBlank { placeholder.orEmpty() },
                useLabelAsPlaceholder = label.isBlank() && placeholder != null,
                enabled = enabled,
                readOnly = readOnly,
                keyboardOptions = keyboardOptions,
                keyboardActions = keyboardActions,
                leadingIcon = leadingIcon?.let { icon ->
                    {
                        Box(
                            modifier = Modifier.padding(start = 12.dp, end = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) { icon() }
                    }
                },
                trailingIcon = trailingIcon?.let { icon ->
                    {
                        Box(
                            modifier = Modifier.padding(start = 6.dp, end = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) { icon() }
                    }
                },
                singleLine = singleLine,
                minLines = minLines,
                visualTransformation = visualTransformation,
                textStyle = MiuixTheme.textStyles.main.copy(color = MiuixTheme.colorScheme.onSurface),
                colors = TextFieldDefaults.textFieldColors(
                    // The stock dark label (#7C7C7C) disappears against the dialog. The field fill
                    // is one elevation above it; normal labels use primary content, errors stay red.
                    backgroundColor = MiuixTheme.colorScheme.secondaryContainer,
                    labelColor = if (isError) {
                        MiuixTheme.colorScheme.error
                    } else {
                        MiuixTheme.colorScheme.onSurface
                    },
                    borderColor = if (isError) {
                        MiuixTheme.colorScheme.error
                    } else {
                        MiuixTheme.colorScheme.primary
                    },
                ),
            )
            if (supportingText != null) {
                MiuixText(
                    text = supportingText,
                    style = MiuixTheme.textStyles.body2,
                    color = if (isError) {
                        MiuixTheme.colorScheme.error
                    } else {
                        MiuixTheme.colorScheme.onSurfaceVariantSummary
                    },
                    modifier = Modifier.padding(start = 16.dp, top = 4.dp),
                )
            }
        }
        return
    }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        label = { Text(label) },
        placeholder = placeholder?.let { { Text(it) } },
        singleLine = singleLine,
        minLines = minLines,
        enabled = enabled,
        readOnly = readOnly,
        isError = isError,
        supportingText = supportingText?.let { text -> { Text(text) } },
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        visualTransformation = visualTransformation,
    )
}

/** A choice chip: filled tonal in Material, compact primary/secondary button in Miuix. */
@Composable
fun AppChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        MiuixTextButton(
            text = label,
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            minHeight = 36.dp,
            cornerRadius = 16.dp,
            insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            colors = if (selected) {
                MiuixButtonDefaults.textButtonColorsPrimary()
            } else {
                MiuixButtonDefaults.textButtonColors(
                    color = MiuixTheme.colorScheme.secondaryContainer,
                    textColor = MiuixTheme.colorScheme.onSurface,
                )
            },
            textStyle = MiuixTheme.textStyles.button.copy(
                color = when {
                    !enabled && selected -> MiuixTheme.colorScheme.disabledOnPrimaryButton
                    !enabled -> MiuixTheme.colorScheme.disabledOnSecondaryVariant
                    selected -> MiuixTheme.colorScheme.onPrimary
                    else -> MiuixTheme.colorScheme.onSurface
                },
            ),
        )
        return
    }
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        modifier = modifier,
        enabled = enabled,
    )
}

@Composable
fun AppTabBar(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        MiuixTabRow(
            tabs = labels,
            selectedTabIndex = selectedIndex,
            onTabSelected = onSelect,
            modifier = modifier.padding(bottom = 12.dp),
            colors = MiuixTabRowDefaults.tabRowColors(
                backgroundColor = Color.Transparent,
                contentColor = MiuixTheme.colorScheme.onSurface,
                selectedBackgroundColor = MiuixTheme.colorScheme.secondaryContainer,
                selectedContentColor = MiuixTheme.colorScheme.primary,
            ),
            minWidth = 52.dp,
            maxWidth = 72.dp,
            height = 32.dp,
            cornerRadius = 8.dp,
            itemSpacing = 3.dp,
        )
        return
    }
    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()).padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        labels.forEachIndexed { index, label ->
            AppChoiceChip(
                selected = selectedIndex == index,
                onClick = { onSelect(index) },
                label = label,
            )
        }
    }
}

@Composable
fun AppPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    destructive: Boolean = false,
) {
    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        MiuixButton(
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            colors = if (destructive) {
                MiuixButtonDefaults.buttonColorsPrimary(
                    color = MiuixTheme.colorScheme.error,
                    contentColor = MiuixTheme.colorScheme.onError,
                )
            } else {
                MiuixButtonDefaults.buttonColorsPrimary()
            },
        ) {
            MiuixText(
                text = text,
                color = when {
                    !enabled -> MiuixTheme.colorScheme.onSurface.copy(alpha = 0.55f)
                    destructive -> MiuixTheme.colorScheme.onError
                    else -> MiuixTheme.colorScheme.onPrimary
                },
            )
        }
        return
    }
    Button(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        colors = if (destructive) {
            ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError,
            )
        } else {
            ButtonDefaults.buttonColors()
        },
    ) {
        Text(text)
    }
}

@Composable
fun AppSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    destructive: Boolean = false,
) {
    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        MiuixButton(
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            colors = MiuixButtonDefaults.buttonColors(
                color = MiuixTheme.colorScheme.secondaryContainer,
                contentColor = if (destructive) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.onSurface,
            ),
        ) {
            MiuixText(
                text = text,
                color = when {
                    !enabled -> MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.65f)
                    destructive -> MiuixTheme.colorScheme.error
                    else -> MiuixTheme.colorScheme.onSurface
                },
            )
        }
        return
    }
    FilledTonalButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        colors = if (destructive) {
            secondaryButtonColors(contentColor = MaterialTheme.colorScheme.error)
        } else {
            secondaryButtonColors()
        },
    ) {
        Text(text)
    }
}

@Composable
fun AppTextAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    destructive: Boolean = false,
) {
    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        MiuixTextButton(
            text = text,
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            minHeight = 32.dp,
            insideMargin = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            colors = MiuixButtonDefaults.textButtonColors(
                color = Color.Transparent,
                textColor = if (destructive) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.primary,
            ),
            textStyle = MiuixTheme.textStyles.button.copy(
                color = when {
                    !enabled -> MiuixTheme.colorScheme.disabledOnSecondaryVariant
                    destructive -> MiuixTheme.colorScheme.error
                    else -> MiuixTheme.colorScheme.primary
                },
            ),
        )
        return
    }
    TextButton(onClick = onClick, modifier = modifier, enabled = enabled) {
        Text(
            text,
            color = if (destructive) MaterialTheme.colorScheme.error else Color.Unspecified,
        )
    }
}

@Composable
fun AppCheckbox(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        MiuixCheckbox(
            state = ToggleableState(checked),
            onClick = onCheckedChange?.let { change -> { change(!checked) } },
            modifier = modifier,
            enabled = enabled,
        )
        return
    }
    Checkbox(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        enabled = enabled,
    )
}

@Composable
fun AppSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        MiuixSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = modifier,
            enabled = enabled,
        )
        return
    }
    Switch(checked = checked, onCheckedChange = onCheckedChange, modifier = modifier, enabled = enabled)
}

@Composable
fun AppSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null,
    thumbColor: Color? = null,
    activeTrackColor: Color? = null,
    inactiveTrackColor: Color? = null,
) {
    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        MiuixSlider(
            value = value,
            onValueChange = onValueChange,
            modifier = modifier,
            enabled = enabled,
            valueRange = valueRange,
            steps = steps,
            onValueChangeFinished = onValueChangeFinished,
            colors = MiuixSliderDefaults.sliderColors(
                foregroundColor = activeTrackColor ?: MiuixTheme.colorScheme.primary,
                backgroundColor = inactiveTrackColor ?: MiuixTheme.colorScheme.sliderBackground,
                thumbColor = thumbColor ?: MiuixTheme.colorScheme.primary,
            ),
        )
        return
    }
    Slider(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        valueRange = valueRange,
        steps = steps,
        onValueChangeFinished = onValueChangeFinished,
        colors = SliderDefaults.colors(
            thumbColor = thumbColor ?: MaterialTheme.colorScheme.primary,
            activeTrackColor = activeTrackColor ?: MaterialTheme.colorScheme.primary,
            inactiveTrackColor = inactiveTrackColor ?: MaterialTheme.colorScheme.surfaceVariant,
        ),
    )
}

@Composable
fun AppMenuItem(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    destructive: Boolean = false,
) {
    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        val contentColor = when {
            !enabled -> MiuixTheme.colorScheme.disabledOnSecondaryVariant
            destructive -> MiuixTheme.colorScheme.error
            else -> MiuixTheme.colorScheme.onBackground
        }
        // Dropdown containers measure their content intrinsically. Miuix BasicComponent's custom
        // Layout is not safe in that pass, so use a plain Row with the same Miuix visual semantics.
        Row(
            modifier = modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clickable(enabled = enabled, onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leadingIcon != null) {
                leadingIcon()
                Spacer(Modifier.width(12.dp))
            }
            MiuixText(
                text = text,
                style = MiuixTheme.textStyles.body1,
                color = contentColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (trailingIcon != null) {
                Spacer(Modifier.width(12.dp))
                trailingIcon()
            }
        }
        return
    }
    DropdownMenuItem(
        text = {
            Text(
                text = text,
                color = if (destructive) MaterialTheme.colorScheme.error else Color.Unspecified,
            )
        },
        onClick = onClick,
        modifier = modifier,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        enabled = enabled,
    )
}

/** String-labelled option field with an anchored Miuix list popup, including inside edit dialogs. */
@Composable
fun <T> AppDropdownField(
    selectedLabel: String,
    options: List<Pair<T, String>>,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    var expanded by remember { mutableStateOf(false) }
    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        Box(modifier = modifier) {
            MiuixButton(
                onClick = { expanded = true },
                enabled = enabled,
                modifier = Modifier.fillMaxWidth(),
                colors = MiuixButtonDefaults.buttonColors(
                    color = MiuixTheme.colorScheme.secondaryContainer,
                    contentColor = MiuixTheme.colorScheme.onSurface,
                ),
            ) {
                MiuixText(
                    selectedLabel,
                    color = if (enabled) {
                        MiuixTheme.colorScheme.onSurface
                    } else {
                        MiuixTheme.colorScheme.onSurfaceVariantSummary
                    },
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                top.yukonga.miuix.kmp.basic.Icon(
                    Icons.Filled.ArrowDropDown,
                    contentDescription = null,
                    tint = MiuixTheme.colorScheme.onSurface,
                )
            }
            KmDropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                modifier = Modifier.heightIn(max = 400.dp),
            ) {
                options.forEach { (value, label) ->
                    AppMenuItem(
                        text = label,
                        onClick = {
                            expanded = false
                            onSelect(value)
                        },
                        trailingIcon = if (label == selectedLabel) {
                            {
                                top.yukonga.miuix.kmp.basic.Icon(
                                    Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = MiuixTheme.colorScheme.primary,
                                )
                            }
                        } else {
                            null
                        },
                    )
                }
            }
        }
        return
    }
    Box(modifier = modifier) {
        OutlinedButton(
            onClick = { expanded = true },
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                selectedLabel,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
        }
        KmDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.heightIn(max = 400.dp),
        ) {
            options.forEach { (value, label) ->
                DropdownMenuItem(
                    text = { Text(label) },
                    onClick = {
                        expanded = false
                        onSelect(value)
                    },
                    trailingIcon = if (label == selectedLabel) {
                        { Icon(Icons.Filled.Check, contentDescription = null) }
                    } else {
                        null
                    },
                )
            }
        }
    }
}

@Composable
fun AppDialogHeader(
    title: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val miuix = LocalAppUiStyle.current == AppUiStyle.Miuix
    Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (miuix) {
            MiuixText(
                text = title,
                style = MiuixTheme.textStyles.title2,
                color = MiuixTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        } else {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        if (miuix) {
            MiuixIconButton(onClick = onDismiss, enabled = enabled) {
                MiuixIcon(
                    Icons.Filled.Close,
                    contentDescription = stringResource(R.string.common_close),
                    tint = MiuixTheme.colorScheme.onSurface,
                )
            }
        } else {
            IconButton(onClick = onDismiss, enabled = enabled) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.common_close))
            }
        }
    }
}

/** Fixed Miuix dialog header. The caller owns the scrolling body and fixed bottom actions. */
@Composable
internal fun MiuixPanelHeader(
    title: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    leadingContent: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingContent != null) {
            leadingContent()
            Spacer(Modifier.width(10.dp))
        }
        MiuixText(
            text = title,
            style = MiuixTheme.textStyles.main.copy(
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = MiuixTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        MiuixIconButton(onClick = onDismiss) {
            MiuixIcon(
                Icons.Filled.Close,
                contentDescription = stringResource(R.string.common_close),
                tint = MiuixTheme.colorScheme.onSurface,
            )
        }
    }
}

/** Native Miuix inset-grouped section used by form/search dialogs. */
@Composable
internal fun MiuixPanelSection(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        MiuixText(
            text = title,
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.padding(start = 4.dp, top = 16.dp, bottom = 8.dp),
        )
        MiuixCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 16.dp,
            insideMargin = PaddingValues(0.dp),
            content = content,
        )
    }
}

@Composable
internal fun MiuixPanelCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    MiuixCard(
        modifier = modifier.fillMaxWidth(),
        cornerRadius = 16.dp,
        insideMargin = PaddingValues(0.dp),
        content = content,
    )
}

@Composable
internal fun MiuixPanelProgress(modifier: Modifier = Modifier, size: Dp = 24.dp) {
    MiuixInfiniteProgressIndicator(
        modifier = modifier,
        color = MiuixTheme.colorScheme.primary,
        size = size,
    )
}
