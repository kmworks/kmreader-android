package com.kmworks.kmreader.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.network.CustomHttpHeader
import com.kmworks.kmreader.ui.theme.AppUiStyle
import com.kmworks.kmreader.ui.theme.LocalAppUiStyle
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Shared editor for one server address's secret HTTP headers (iOS `CustomHeadersEditorView`). */
@Composable
fun CustomHeadersEditor(
    headers: List<CustomHttpHeader>,
    onHeadersChange: (List<CustomHttpHeader>) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    showHint: Boolean = false,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (showHint) CustomHeadersHint(stringResource(R.string.custom_headers_hint))
        headers.forEach { header ->
            key(header.id) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val nameError = when {
                        header.isReserved -> stringResource(R.string.custom_header_reserved)
                        header.trimmedName.isNotEmpty() && !header.hasValidName ->
                            stringResource(R.string.custom_header_invalid_name)
                        else -> null
                    }
                    AppFormTextField(
                        value = header.name,
                        onValueChange = { value ->
                            onHeadersChange(headers.map { if (it.id == header.id) it.copy(name = value) else it })
                        },
                        label = stringResource(R.string.custom_header_name),
                        isError = nameError != null,
                        supportingText = nameError,
                        enabled = enabled,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    val valueError = when {
                        header.hasValidValue -> null
                        header.trimmedValue.isNotEmpty() -> stringResource(R.string.custom_header_invalid_value)
                        header.trimmedName.isNotEmpty() -> stringResource(R.string.custom_header_value_required)
                        else -> null
                    }
                    AppFormTextField(
                        value = header.value,
                        onValueChange = { value ->
                            onHeadersChange(headers.map { if (it.id == header.id) it.copy(value = value) else it })
                        },
                        label = stringResource(R.string.custom_header_value),
                        isError = valueError != null,
                        supportingText = valueError,
                        enabled = enabled,
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    AppTextAction(
                        text = stringResource(R.string.custom_header_remove),
                        onClick = { onHeadersChange(headers.filterNot { it.id == header.id }) },
                        enabled = enabled,
                        destructive = true,
                    )
                }
            }
        }
        AppTextAction(
            text = stringResource(R.string.custom_headers_add),
            onClick = { onHeadersChange(headers + CustomHttpHeader()) },
            enabled = enabled,
        )
    }
}

@Composable
private fun CustomHeadersHint(text: String) {
    if (LocalAppUiStyle.current == AppUiStyle.Miuix) {
        MiuixText(
            text,
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    } else {
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
