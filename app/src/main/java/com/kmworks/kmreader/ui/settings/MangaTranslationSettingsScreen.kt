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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import com.kmworks.kmreader.core.mangatranslation.model.MangaTranslationLanguage
import com.kmworks.kmreader.core.mangatranslation.model.ModelThinkingCapability
import com.kmworks.kmreader.core.mangatranslation.model.ThinkingCapability
import com.kmworks.kmreader.core.mangatranslation.model.ThinkingCapabilityRegistry
import com.kmworks.kmreader.core.mangatranslation.model.ThinkingLength
import com.kmworks.kmreader.core.mangatranslation.network.MangaTranslationPrompt
import com.kmworks.kmreader.core.mangatranslation.model.ThinkingProviderKey
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.mangatranslation.model.ApiFormat
import com.kmworks.kmreader.core.mangatranslation.inference.MangaModelLibrary
import com.kmworks.kmreader.core.mangatranslation.model.MangaModelInfo
import com.kmworks.kmreader.core.mangatranslation.model.ModelStatus
import com.kmworks.kmreader.core.mangatranslation.model.TranslationProvider
import kotlinx.coroutines.delay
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
    var managingRole by remember { mutableStateOf<String?>(null) }
    val selectedDetector = MangaModelLibrary.selectedModel(prefs.detectorModelId, "detector") {
        modelStatus[it.id] == ModelStatus.Ready
    }
    val selectedRecognizer = MangaModelLibrary.selectedModel(prefs.recognizerModelId, "recognizer") {
        modelStatus[it.id] == ModelStatus.Ready
    }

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
                    SettingsRowDivider()
                    SettingsSwitchRow(
                        title = stringResource(R.string.manga_translation_auto_title),
                        subtitle = stringResource(R.string.manga_translation_auto_subtitle),
                        checked = prefs.autoTranslate,
                        onCheckedChange = viewModel::setAutoTranslate,
                        enabled = prefs.enabled,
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
                    SettingsMenuRow(
                        title = stringResource(R.string.manga_translation_detector),
                        subtitle = selectedDetector?.name ?: stringResource(R.string.manga_translation_model_not_selected),
                        onClick = { managingRole = "detector" },
                    )
                    SettingsRowDivider()
                    SettingsMenuRow(
                        title = stringResource(R.string.manga_translation_recognizer),
                        subtitle = selectedRecognizer?.name ?: stringResource(R.string.manga_translation_model_not_selected),
                        onClick = { managingRole = "recognizer" },
                    )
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
    managingRole?.let { role ->
        ModelManagementDialog(
            role = role,
            viewModel = viewModel,
            onDismiss = { managingRole = null },
        )
    }
}

@Composable
private fun ModelManagementDialog(
    role: String,
    viewModel: MangaTranslationSettingsViewModel,
    onDismiss: () -> Unit,
) {
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val statuses by viewModel.modelStatus.collectAsStateWithLifecycle()
    val downloadProgress by viewModel.modelProgress.collectAsStateWithLifecycle()
    val roleModels = remember(role) { MangaModelLibrary.models(role) }
    val downloaded = roleModels.filter { statuses[it.id] == ModelStatus.Ready }
    val available = roleModels.filter { statuses[it.id] != ModelStatus.Ready }
    val selectedId = if (role == "detector") prefs.detectorModelId else prefs.recognizerModelId
    val selected = MangaModelLibrary.selectedModel(selectedId, role) { statuses[it.id] == ModelStatus.Ready }
    var pendingDelete by remember { mutableStateOf<MangaModelInfo?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(stringResource(
                if (role == "detector") R.string.manga_translation_detector
                else R.string.manga_translation_recognizer
            ))
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                SettingsSection(title = stringResource(R.string.manga_translation_downloaded_models)) {
                    if (downloaded.isEmpty()) {
                        Text(
                            stringResource(R.string.manga_translation_no_models_downloaded),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                    }
                    downloaded.forEachIndexed { index, info ->
                        if (index > 0) SettingsRowDivider()
                        SettingsMenuRow(
                            title = info.name,
                            value = if (selected?.id == info.id) {
                                stringResource(R.string.manga_translation_selected)
                            } else {
                                null
                            },
                            subtitle = modelSubtitle(info),
                            onClick = { viewModel.selectModel(info) },
                        )
                        SettingsDangerRow(
                            text = stringResource(R.string.manga_translation_delete_model),
                            onClick = { pendingDelete = info },
                        )
                    }
                }
                SettingsSection(title = stringResource(R.string.manga_translation_available_models)) {
                    if (available.isEmpty()) {
                        Text(
                            stringResource(R.string.manga_translation_no_additional_models),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                    }
                    available.forEachIndexed { index, info ->
                        if (index > 0) SettingsRowDivider()
                        val status = statuses[info.id] ?: ModelStatus.NotDownloaded
                        SettingsMenuRow(
                            title = info.name,
                            value = stringResource(
                                if (status == ModelStatus.Downloading) R.string.manga_translation_model_downloading
                                else R.string.manga_translation_download_and_use
                            ),
                            subtitle = modelSubtitle(info),
                            onClick = { if (status != ModelStatus.Downloading) viewModel.downloadModel(info) },
                        )
                        if (status == ModelStatus.Downloading) {
                            LinearProgressIndicator(
                                progress = { downloadProgress[info.id] ?: 0f },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.manga_translation_close)) }
        },
    )

    pendingDelete?.let { info ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.manga_translation_delete_model)) },
            text = { Text(info.name) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteModel(info)
                    pendingDelete = null
                }) {
                    Text(stringResource(R.string.manga_translation_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text(stringResource(R.string.manga_translation_cancel))
                }
            },
        )
    }
}

private fun modelDetail(info: MangaModelInfo): String =
    "v${info.version} · ${info.license} · %.1f MB".format(info.files.sumOf { it.bytes } / 1_000_000.0)

@Composable
private fun modelSubtitle(info: MangaModelInfo): String {
    val details = modelDetail(info)
    if (info.role == "detector") return details
    val languageCodes = info.languageCodes
    val locale = LocalConfiguration.current.locales[0]
    val languages = languageCodes.map { MangaTranslationLanguage.displayName(it, locale) }
    return languages.joinToString(" / ") + " · " + details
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
    var promptOverride by rememberSaveable { mutableStateOf(initial?.promptOverride ?: "") }
    var format by remember { mutableStateOf(initial?.format ?: ApiFormat.OpenAICompatible) }
    // Reasoning-model thinking, configured per provider/model (support differs per model).
    var enableThinking by remember { mutableStateOf(initial?.enableThinking ?: false) }
    var thinkingLength by rememberSaveable { mutableStateOf(initial?.thinkingLength ?: ThinkingLength.DEFAULT.prefValue) }
    var thinkingCapability by remember {
        mutableStateOf(initial?.thinkingCapability ?: ModelThinkingCapability())
    }
    val id = remember { initial?.id ?: UUID.randomUUID().toString() }
    val valid = name.isNotBlank() && baseUrl.isNotBlank() && model.isNotBlank() &&
        (initial != null || apiKey.isNotBlank())
    val availableModels by viewModel.availableModels.collectAsStateWithLifecycle()
    val fetchingModels by viewModel.fetchingModels.collectAsStateWithLifecycle()
    val fetchMessage by viewModel.fetchMessage.collectAsStateWithLifecycle()
    val testing by viewModel.testing.collectAsStateWithLifecycle()
    val testMessage by viewModel.testMessage.collectAsStateWithLifecycle()
    var modelMenuOpen by remember { mutableStateOf(false) }
    val observedCapabilities by ThinkingCapabilityRegistry.capabilities.collectAsStateWithLifecycle()
    val capabilityKey = remember(baseUrl, format, model) {
        ThinkingProviderKey(baseUrl.trim(), format, model.trim())
    }
    val rejectedEfforts = observedCapabilities[capabilityKey]?.rejectedEfforts.orEmpty()
    val supportedThinkingLengths = remember(format, thinkingCapability, rejectedEfforts) {
        ThinkingCapability.supportedLengths(format, thinkingCapability, rejectedEfforts)
    }
    val alwaysThinks = remember(format, thinkingCapability, rejectedEfforts) {
        ThinkingCapability.alwaysThinks(format, thinkingCapability, rejectedEfforts)
    }
    // models.dev is the primary source of actual model capabilities; persisted values remain usable
    // offline. Debounce free-text model edits so every keystroke does not trigger a directory lookup.
    LaunchedEffect(baseUrl, model) {
        if (baseUrl.trim() != initial?.baseUrl || model.trim() != initial?.model) {
            thinkingCapability = ModelThinkingCapability()
        }
        if (baseUrl.isBlank() || model.isBlank()) return@LaunchedEffect
        delay(500)
        viewModel.lookupModelCapabilities(baseUrl.trim(), model.trim())?.let { thinkingCapability = it }
    }
    LaunchedEffect(alwaysThinks, thinkingCapability.reasoning) {
        if (alwaysThinks) enableThinking = true
        if (thinkingCapability.reasoning == false) enableThinking = false
    }
    LaunchedEffect(enableThinking, supportedThinkingLengths) {
        if (enableThinking == true && thinkingLength !in supportedThinkingLengths.map { it.prefValue }) {
            thinkingLength = ThinkingLength.DEFAULT.prefValue
        }
    }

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
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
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
                OutlinedTextField(
                    value = promptOverride,
                    onValueChange = {
                        promptOverride = it.take(MangaTranslationPrompt.MAX_PROMPT_OVERRIDE_LENGTH)
                    },
                    label = { Text(stringResource(R.string.manga_translation_provider_prompt_override)) },
                    placeholder = { Text(stringResource(R.string.manga_translation_provider_prompt_override_hint)) },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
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
                        onClick = {
                            viewModel.testTranslation(
                                baseUrl, apiKey, format, model, promptOverride, enableThinking, thinkingLength,
                                thinkingCapability,
                            )
                        },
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
                // Hide reasoning controls only when the directory explicitly says the model has none.
                if (thinkingCapability.reasoning != false) {
                    SettingsSwitchRow(
                        title = stringResource(R.string.manga_translation_thinking_title),
                        subtitle = stringResource(
                            if (alwaysThinks) R.string.manga_translation_thinking_always_on
                            else R.string.manga_translation_thinking_subtitle
                        ),
                        checked = enableThinking == true,
                        onCheckedChange = { enableThinking = it },
                        enabled = !alwaysThinks,
                    )
                    if (enableThinking == true) {
                        // Directory efforts are authoritative; runtime rejections remove values live.
                        SettingsPickerRow(
                            title = stringResource(R.string.manga_translation_thinking_length),
                            selectedLabel = thinkingLengthLabel(thinkingLength),
                            options = supportedThinkingLengths.map { it.prefValue to thinkingLengthLabel(it.prefValue) },
                            onSelect = { thinkingLength = it },
                        )
                    }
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
                            promptOverride = MangaTranslationPrompt.normalizeCustomPrompt(promptOverride),
                            enableThinking = enableThinking,
                            thinkingLength = thinkingLength,
                            thinkingCapability = thinkingCapability,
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
    ThinkingLength.MINIMAL -> stringResource(R.string.thinking_length_minimal)
    ThinkingLength.LOW -> stringResource(R.string.thinking_length_low)
    ThinkingLength.MEDIUM -> stringResource(R.string.thinking_length_medium)
    ThinkingLength.HIGH -> stringResource(R.string.thinking_length_high)
    ThinkingLength.XHIGH -> stringResource(R.string.thinking_length_xhigh)
    ThinkingLength.MAX -> stringResource(R.string.thinking_length_max)
}

private fun formatLabel(format: ApiFormat): String = when (format) {
    ApiFormat.OpenAICompatible -> "OpenAI (Chat)"
    ApiFormat.OpenAIResponses -> "OpenAI (Responses)"
    ApiFormat.Gemini -> "Gemini"
}
