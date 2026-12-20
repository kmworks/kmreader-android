package com.kmworks.kmreader.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import com.kmworks.kmreader.core.mangatranslation.model.MangaTranslationLanguage
import com.kmworks.kmreader.core.mangatranslation.model.ThinkingCapability
import com.kmworks.kmreader.core.mangatranslation.model.ThinkingLength
import java.util.Locale
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.mangatranslation.model.ApiFormat
import com.kmworks.kmreader.core.mangatranslation.model.MangaModelInfo
import com.kmworks.kmreader.core.mangatranslation.inference.BuiltInModels
import com.kmworks.kmreader.core.mangatranslation.model.ModelStatus
import com.kmworks.kmreader.core.mangatranslation.model.TranslationProvider
import java.util.UUID

/**
 * Manga translation settings (mirrors the iOS MangaTranslation settings page): an enable switch, the
 * BYOK service list, on-device model management and the source/target languages. Everything is
 * persisted through the view model; provider secrets stay on-device.
 */
@Composable
fun MangaTranslationSettingsScreen(
    onBack: () -> Unit,
    viewModel: MangaTranslationSettingsViewModel = hiltViewModel(),
) {
    SettingsScaffold(
        title = stringResource(R.string.manga_translation_title),
        onBack = onBack,
    ) { padding ->
        MangaTranslationSettingsContent(viewModel = viewModel, modifier = Modifier.fillMaxSize().padding(padding))
    }
}

/**
 * The translation configuration content (service list, model management, languages, cache), shared by
 * the settings page and the reader's long-press bottom sheet — no scaffold/top bar of its own.
 */
@Composable
fun MangaTranslationSettingsContent(
    viewModel: MangaTranslationSettingsViewModel = hiltViewModel(),
    modifier: Modifier = Modifier,
) {
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val providers by viewModel.providers.collectAsStateWithLifecycle()
    val modelStatus by viewModel.modelStatus.collectAsStateWithLifecycle()
    val modelError by viewModel.modelError.collectAsStateWithLifecycle()

    var editing by remember { mutableStateOf<TranslationProvider?>(null) }
    var adding by remember { mutableStateOf(false) }

        LazyColumn(
            modifier = modifier,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            item {
                SettingsSection {
                    SettingsSwitchRow(
                        title = stringResource(R.string.manga_translation_enable_title),
                        subtitle = stringResource(R.string.manga_translation_enable_subtitle),
                        checked = prefs.enabled,
                        onCheckedChange = viewModel::setEnabled,
                    )
                }
            }

            item {
                SettingsSection(
                    title = stringResource(R.string.manga_translation_section_service),
                    footer = stringResource(R.string.manga_translation_service_footer),
                ) {
                    if (providers.isEmpty()) {
                        SettingsValueRow(
                            title = stringResource(R.string.manga_translation_no_provider),
                            value = "",
                        )
                    }
                    providers.forEachIndexed { index, provider ->
                        if (index > 0) SettingsRowDivider()
                        SettingsMenuRow(
                            title = provider.displayName.ifBlank { provider.baseUrl },
                            subtitle = provider.model,
                            value = if (prefs.providerId == provider.id) {
                                stringResource(R.string.manga_translation_selected)
                            } else {
                                null
                            },
                            onClick = { editing = provider },
                        )
                    }
                    if (providers.isNotEmpty()) SettingsRowDivider()
                    SettingsMenuRow(
                        title = stringResource(R.string.manga_translation_add_provider),
                        onClick = { adding = true },
                    )
                }
            }

            item {
                SettingsSection(
                    title = stringResource(R.string.manga_translation_section_models),
                    footer = modelError ?: stringResource(R.string.manga_translation_models_footer),
                ) {
                    // OCR engine selector: manga-ocr (Japanese, default) or Kemolate (ja/ko/zh).
                    // The chosen engine's model row below is the one to download.
                    SettingsPickerRow(
                        title = stringResource(R.string.manga_translation_recognizer_engine),
                        selectedLabel = if (prefs.recognizerModelId == BuiltInModels.KEMOLATE_ID) {
                            stringResource(R.string.manga_translation_engine_kemolate)
                        } else {
                            stringResource(R.string.manga_translation_engine_manga_ocr)
                        },
                        options = listOf(
                            BuiltInModels.RECOGNIZER_ID to stringResource(R.string.manga_translation_engine_manga_ocr),
                            BuiltInModels.KEMOLATE_ID to stringResource(R.string.manga_translation_engine_kemolate),
                        ),
                        onSelect = { viewModel.setRecognizerModel(it) },
                    )
                    SettingsRowDivider()
                    viewModel.models.forEachIndexed { index, info ->
                        if (index > 0) SettingsRowDivider()
                        ModelRow(
                            info = info,
                            status = modelStatus[info.id] ?: ModelStatus.NotDownloaded,
                            onDownload = { viewModel.downloadModel(info) },
                            onDelete = { viewModel.deleteModel(info) },
                        )
                    }
                }
            }

            item {
                SettingsSection(title = stringResource(R.string.manga_translation_section_language)) {
                    SettingsPickerRow(
                        title = stringResource(R.string.manga_translation_source_language),
                        selectedLabel = languageLabel(prefs.sourceLanguage),
                        options = MangaTranslationLanguage.pickerCodes(prefs.sourceLanguage).map { it to languageLabel(it) },
                        onSelect = { viewModel.setLanguages(it, prefs.targetLanguage) },
                    )
                    // iOS source-language footer: series metadata is preferred over the default.
                    Text(
                        text = stringResource(R.string.manga_translation_source_language_footer),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                    SettingsRowDivider()
                    SettingsPickerRow(
                        title = stringResource(R.string.manga_translation_target_language),
                        selectedLabel = languageLabel(prefs.targetLanguage),
                        options = MangaTranslationLanguage.pickerCodes(prefs.targetLanguage).map { it to languageLabel(it) },
                        onSelect = { viewModel.setLanguages(prefs.sourceLanguage, it) },
                    )
                    SettingsRowDivider()
                    SettingsSwitchRow(
                        title = stringResource(R.string.manga_translation_include_metadata_title),
                        subtitle = stringResource(R.string.manga_translation_include_metadata_subtitle),
                        checked = prefs.includeMetadata,
                        onCheckedChange = viewModel::setIncludeMetadata,
                    )
                }
            }

            item {
                SettingsSection(title = stringResource(R.string.manga_translation_section_cache)) {
                    SettingsDangerRow(
                        text = stringResource(R.string.manga_translation_clear_cache),
                        onClick = viewModel::clearTranslationCache,
                    )
                }
            }
        }

    if (adding) {
        ProviderDialog(
            initial = null,
            viewModel = viewModel,
            onDismiss = { adding = false },
            onSave = {
                viewModel.saveProvider(it)
                adding = false
            },
            onDelete = null,
        )
    }
    editing?.let { provider ->
        ProviderDialog(
            initial = provider,
            viewModel = viewModel,
            onDismiss = { editing = null },
            onSave = {
                viewModel.saveProvider(it)
                editing = null
            },
            onDelete = {
                viewModel.deleteProvider(provider.id)
                editing = null
            },
        )
    }
}

@Composable
private fun ModelRow(
    info: MangaModelInfo,
    status: ModelStatus,
    onDownload: () -> Unit,
    onDelete: () -> Unit,
) {
    val title = stringResource(
        if (info.role == "detector") R.string.manga_translation_detector else R.string.manga_translation_recognizer
    )
    val statusLabel = stringResource(
        when (status) {
            ModelStatus.Ready -> R.string.manga_translation_model_ready
            ModelStatus.Downloading -> R.string.manga_translation_model_downloading
            ModelStatus.Failed -> R.string.manga_translation_model_failed
            ModelStatus.NotDownloaded -> R.string.manga_translation_model_not_downloaded
        }
    )
    when (status) {
        ModelStatus.Ready -> SettingsMenuRow(
            title = title,
            value = statusLabel,
            subtitle = "%.1f MB".format(info.files.sumOf { it.bytes } / 1_000_000.0),
            onClick = onDelete,
        )
        else -> SettingsMenuRow(
            title = title,
            value = statusLabel,
            subtitle = "%.1f MB".format(info.files.sumOf { it.bytes } / 1_000_000.0),
            onClick = onDownload,
        )
    }
}

/** Add/edit dialog for a BYOK service. API key is masked; all fields are required to save. */
@Composable
private fun ProviderDialog(
    initial: TranslationProvider?,
    viewModel: MangaTranslationSettingsViewModel,
    onDismiss: () -> Unit,
    onSave: (TranslationProvider) -> Unit,
    onDelete: (() -> Unit)?,
) {
    var name by rememberSaveable { mutableStateOf(initial?.displayName ?: "") }
    var baseUrl by rememberSaveable { mutableStateOf(initial?.baseUrl ?: "") }
    var apiKey by rememberSaveable { mutableStateOf(initial?.apiKey ?: "") }
    var model by rememberSaveable { mutableStateOf(initial?.model ?: "") }
    var format by remember { mutableStateOf(initial?.format ?: ApiFormat.OpenAICompatible) }
    // Reasoning-model thinking, configured per provider/model (support differs per model).
    var enableThinking by remember { mutableStateOf(initial?.enableThinking ?: false) }
    var thinkingLength by rememberSaveable { mutableStateOf(initial?.thinkingLength ?: ThinkingLength.DEFAULT.prefValue) }
    val id = remember { initial?.id ?: UUID.randomUUID().toString() }
    val valid = name.isNotBlank() && baseUrl.isNotBlank() && model.isNotBlank() &&
        (initial != null || apiKey.isNotBlank())
    val availableModels by viewModel.availableModels.collectAsStateWithLifecycle()
    val fetchingModels by viewModel.fetchingModels.collectAsStateWithLifecycle()
    val fetchMessage by viewModel.fetchMessage.collectAsStateWithLifecycle()
    val testing by viewModel.testing.collectAsStateWithLifecycle()
    val testMessage by viewModel.testMessage.collectAsStateWithLifecycle()
    var modelMenuOpen by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (initial == null) R.string.manga_translation_add_provider
                    else R.string.manga_translation_edit_provider
                )
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.manga_translation_provider_name)) },
                    placeholder = { Text(stringResource(R.string.manga_translation_provider_name_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = { Text(stringResource(R.string.manga_translation_provider_base_url)) },
                    placeholder = { Text(stringResource(R.string.manga_translation_provider_base_url_hint)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text(stringResource(R.string.manga_translation_provider_api_key)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                // Model row: free text plus a dropdown once models are fetched (mirrors iOS Fetch Models).
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = model,
                        onValueChange = { model = it },
                        label = { Text(stringResource(R.string.manga_translation_provider_model)) },
                        placeholder = { Text(stringResource(R.string.manga_translation_provider_model_hint)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    if (availableModels.isNotEmpty()) {
                        Box {
                            IconButton(onClick = { modelMenuOpen = true }) {
                                Icon(Icons.Outlined.ArrowDropDown, contentDescription = null)
                            }
                            DropdownMenu(
                                expanded = modelMenuOpen,
                                onDismissRequest = { modelMenuOpen = false },
                            ) {
                                availableModels.forEach { available ->
                                    DropdownMenuItem(
                                        text = { Text(available) },
                                        onClick = {
                                            model = available
                                            modelMenuOpen = false
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
                // Fetch models (also the connectivity test) and an explicit test button.
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { viewModel.fetchModels(baseUrl, apiKey, format) },
                        enabled = !fetchingModels && baseUrl.isNotBlank() && apiKey.isNotBlank(),
                    ) {
                        if (fetchingModels) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Text(stringResource(R.string.manga_translation_fetch_models))
                        }
                    }
                    // Test translation sends a real probe translation with the entered model.
                    TextButton(
                        onClick = { viewModel.testTranslation(baseUrl, apiKey, format, model) },
                        enabled = !testing && baseUrl.isNotBlank() && apiKey.isNotBlank() && model.isNotBlank(),
                    ) {
                        if (testing) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Text(stringResource(R.string.manga_translation_test_translation))
                        }
                    }
                }
                fetchMessage?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                testMessage?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                SettingsPickerRow(
                    title = stringResource(R.string.manga_translation_provider_format),
                    selectedLabel = formatLabel(format),
                    options = ApiFormat.entries.map { it to formatLabel(it) },
                    onSelect = { format = it },
                )
                // Reasoning-model thinking for this provider/model, off by default for bubble translation.
                SettingsSwitchRow(
                    title = stringResource(R.string.manga_translation_thinking_title),
                    subtitle = stringResource(R.string.manga_translation_thinking_subtitle),
                    checked = enableThinking == true,
                    onCheckedChange = { enableThinking = it },
                )
                if (enableThinking == true) {
                    // Offer only the tiers this model actually supports (e.g. Responses xhigh is gpt-5.2+).
                    val supported = ThinkingCapability.supportedLengths(format, model)
                    if (thinkingLength !in supported.map { it.prefValue }) {
                        thinkingLength = ThinkingLength.DEFAULT.prefValue
                    }
                    SettingsPickerRow(
                        title = stringResource(R.string.manga_translation_thinking_length),
                        selectedLabel = thinkingLengthLabel(thinkingLength),
                        options = supported.map { it.prefValue to thinkingLengthLabel(it.prefValue) },
                        onSelect = { thinkingLength = it },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(
                        TranslationProvider(
                            id = id,
                            displayName = name.trim(),
                            format = format,
                            baseUrl = baseUrl.trim(),
                            apiKey = apiKey.trim(),
                            model = model.trim(),
                            enableThinking = enableThinking,
                            thinkingLength = thinkingLength,
                        )
                    )
                },
                enabled = valid,
            ) { Text(stringResource(R.string.manga_translation_save)) }
        },
        dismissButton = {
            androidx.compose.foundation.layout.Row {
                if (onDelete != null) {
                    TextButton(onClick = onDelete) {
                        Text(
                            stringResource(R.string.manga_translation_delete_provider),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.manga_translation_cancel)) }
            }
        },
    )
}

@Composable
private fun languageLabel(code: String): String {
    // Localized language names (i18n) for both the selected value and every menu option.
    // LocalConfiguration is the observable locale source (Locale.getDefault() is not observable in composables).
    val locale = LocalConfiguration.current.locales[0]
    return MangaTranslationLanguage.displayName(code, locale)
}

@Composable
private fun thinkingLengthLabel(prefValue: String): String = when (ThinkingLength.fromPref(prefValue)) {
    ThinkingLength.AUTO -> stringResource(R.string.thinking_length_auto)
    ThinkingLength.LOW -> stringResource(R.string.thinking_length_low)
    ThinkingLength.MEDIUM -> stringResource(R.string.thinking_length_medium)
    ThinkingLength.HIGH -> stringResource(R.string.thinking_length_high)
    ThinkingLength.XHIGH -> stringResource(R.string.thinking_length_xhigh)
}

private fun formatLabel(format: ApiFormat): String = when (format) {
    ApiFormat.OpenAICompatible -> "OpenAI (Chat)"
    ApiFormat.OpenAIResponses -> "OpenAI (Responses)"
    ApiFormat.Gemini -> "Gemini"
}
