package com.kmworks.kmreader.ui.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.mangatranslation.data.TranslationSettingsStore
import com.kmworks.kmreader.core.mangatranslation.data.TranslationStore
import com.kmworks.kmreader.core.mangatranslation.localizedFailureMessage
import com.kmworks.kmreader.core.mangatranslation.inference.BuiltInModels
import com.kmworks.kmreader.core.mangatranslation.inference.ModelManager
import com.kmworks.kmreader.core.mangatranslation.model.MangaModelInfo
import com.kmworks.kmreader.core.mangatranslation.model.ModelStatus
import com.kmworks.kmreader.core.mangatranslation.model.ModelThinkingCapability
import com.kmworks.kmreader.core.mangatranslation.model.TranslationPreferences
import com.kmworks.kmreader.core.mangatranslation.model.ApiFormat
import com.kmworks.kmreader.core.mangatranslation.model.TranslationProvider
import com.kmworks.kmreader.core.mangatranslation.model.ThinkingLength
import com.kmworks.kmreader.core.mangatranslation.network.MangaTranslationPrompt
import com.kmworks.kmreader.core.mangatranslation.network.ModelsDevDirectory
import com.kmworks.kmreader.core.mangatranslation.network.TranslationProviderClient
import com.kmworks.kmreader.core.network.SessionManager
import com.kmworks.kmreader.core.network.instanceStorageKey
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Settings page for manga translation. Preferences are per-instance (the active session), while the
 * provider list is device-level; both are persisted through [TranslationSettingsStore]. Model
 * download/delete is delegated to [ModelManager], whose status flow drives the model rows live.
 */
@HiltViewModel
class MangaTranslationSettingsViewModel @Inject constructor(
    private val settings: TranslationSettingsStore,
    private val modelManager: ModelManager,
    private val translationStore: TranslationStore,
    private val sessionManager: SessionManager,
    private val providerClient: TranslationProviderClient,
    private val modelsDevDirectory: ModelsDevDirectory,
    @ApplicationContext private val context: Context,
) : ViewModel() {

    val preferences: StateFlow<TranslationPreferences> = settings.preferences
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TranslationPreferences())

    val providers: StateFlow<List<TranslationProvider>> = settings.providers
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val modelStatus: StateFlow<Map<String, ModelStatus>> = modelManager.status
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val modelProgress: StateFlow<Map<String, Float>> = modelManager.progress
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** Terminal worker failure; transient retries keep the model in Downloading state. */
    val modelError: StateFlow<String?> = modelManager.error

    init {
        modelManager.refreshStatus()
    }

    fun setEnabled(enabled: Boolean) = launch { settings.setEnabled(enabled) }

    fun setAutoTranslate(enabled: Boolean) = launch { settings.setAutoTranslate(enabled) }

    fun setProvider(id: String?) = launch { settings.setProvider(id) }

    fun setLanguages(source: String, target: String) = launch { settings.setLanguages(source, target) }

    fun setIncludeMetadata(enabled: Boolean) = launch { settings.setIncludeMetadata(enabled) }

    fun setRecognizerModel(id: String) = launch { settings.setRecognizerModel(id) }

    /** Downloaded packages can be selected independently for detector/recognizer, like iOS. */
    fun selectModel(info: MangaModelInfo) = launch {
        if (modelManager.isReady(info)) selectModelNow(info)
    }

    private suspend fun selectModelNow(info: MangaModelInfo) {
        val current = settings.currentPreferences()
        when (info.role) {
            "detector" -> settings.setModels(info.id, current.recognizerModelId)
            "recognizer" -> settings.setModels(current.detectorModelId, info.id)
        }
    }

    fun saveProvider(provider: TranslationProvider) = launch {
        settings.upsertProvider(provider)
        // First service added: select it so the reader can run without a second trip here.
        if (settings.currentPreferences().providerId == null) settings.setProvider(provider.id)
    }

    fun deleteProvider(id: String) = launch { settings.deleteProvider(id) }

    fun downloadModel(info: MangaModelInfo) = launch {
        modelManager.clearError()
        if (modelManager.isReady(info)) {
            selectModelNow(info)
            return@launch
        }
        runCatching { modelManager.enqueueDownload(info) }
            .onFailure { modelManager.markFailed(info, it) }
    }

    fun deleteModel(info: MangaModelInfo) = launch {
        modelManager.delete(info)
        val current = settings.currentPreferences()
        when (info.role) {
            "detector" if current.detectorModelId == info.id ->
                settings.setModels(null, current.recognizerModelId)
            "recognizer" if current.recognizerModelId == info.id ->
                settings.setModels(current.detectorModelId, null)
        }
        modelManager.refreshStatus()
    }

    /** Drop every cached page translation of the active instance (e.g. after a recognition-code fix). */
    fun clearTranslationCache() = launch {
        translationStore.clearInstance(sessionManager.activeSession.value.instanceStorageKey())
    }

    /** Look up public reasoning metadata for the entered endpoint/model; never sends the API key. */
    suspend fun lookupModelCapabilities(endpoint: String, model: String) =
        modelsDevDirectory.lookup(endpoint, model)

    /** Models returned by the last successful Fetch Models, for the model picker dropdown. */
    private val _availableModels = MutableStateFlow<List<String>>(emptyList())
    val availableModels: StateFlow<List<String>> = _availableModels

    private val _fetchingModels = MutableStateFlow(false)
    val fetchingModels: StateFlow<Boolean> = _fetchingModels

    /** Result of the last fetch/test: success message or a readable failure reason. */
    private val _fetchMessage = MutableStateFlow<String?>(null)
    val fetchMessage: StateFlow<String?> = _fetchMessage

    /**
     * Fetch the provider's model list (iOS "Fetch Models"). Doubles as the connectivity test: a
     * successful call proves the base URL + API key work, and the message reports the outcome either way.
     */
    fun fetchModels(baseUrl: String, apiKey: String, format: ApiFormat) = launch {
        _fetchingModels.value = true
        _fetchMessage.value = null
        val provider = TranslationProvider(
            id = "", displayName = "", format = format,
            baseUrl = baseUrl.trim(), apiKey = apiKey.trim(), model = "",
        )
        runCatching { withContext(Dispatchers.IO) { providerClient.fetchModels(provider) } }
            .onSuccess { models ->
                _availableModels.value = models
                _fetchMessage.value = if (models.isEmpty()) {
                    context.getString(R.string.manga_translation_fetch_models_empty_success)
                } else {
                    context.getString(R.string.manga_translation_fetch_models_success, models.size)
                }
            }
            .onFailure { e ->
                _availableModels.value = emptyList()
                _fetchMessage.value = context.localizedFailureMessage(
                    e,
                    R.string.manga_translation_fetch_models_failed,
                )
            }
        _fetchingModels.value = false
    }

    private val _testing = MutableStateFlow(false)
    val testing: StateFlow<Boolean> = _testing

    /** Result of the last translation test: the translated text on success, or the failure reason. */
    private val _testMessage = MutableStateFlow<String?>(null)
    val testMessage: StateFlow<String?> = _testMessage

    /**
     * Send a REAL translation request with a short probe text (iOS `testProvider`), so the test proves
     * the provider can actually translate with the entered model — not merely that it is reachable.
     * Shows the returned translation on success.
     */
    fun testTranslation(
        baseUrl: String,
        apiKey: String,
        format: ApiFormat,
        model: String,
        promptOverride: String,
        enableThinking: Boolean?,
        thinkingLength: String,
        thinkingCapability: ModelThinkingCapability,
    ) = launch {
        _testing.value = true
        _testMessage.value = null
        val provider = TranslationProvider(
            id = "", displayName = "", format = format,
            baseUrl = baseUrl.trim(), apiKey = apiKey.trim(), model = model.trim(),
            promptOverride = MangaTranslationPrompt.normalizeCustomPrompt(promptOverride),
            enableThinking = enableThinking, thinkingLength = thinkingLength,
            thinkingCapability = thinkingCapability,
        )
        val prefs = settings.currentPreferences()
        val testText = if (prefs.sourceLanguage.startsWith("ja")) "これはテストです。" else "This is a test."
        val prompt = MangaTranslationPrompt.systemPrompt(
            prefs.sourceLanguage,
            prefs.targetLanguage,
            customPrompt = provider.promptOverride,
        )
        runCatching {
            withContext(Dispatchers.IO) {
                providerClient.translate(
                    provider,
                    listOf(0 to testText),
                    prompt,
                    enableThinking = provider.enableThinking,
                    thinkingLength = ThinkingLength.fromPref(provider.thinkingLength),
                )
            }
        }.onSuccess { blocks ->
            _testMessage.value = blocks.joinToString(" / ") { it.text }
                .ifEmpty { context.getString(R.string.manga_translation_test_empty_success) }
        }.onFailure { e ->
            _testMessage.value = context.localizedFailureMessage(
                e,
                R.string.manga_translation_test_failed,
            )
        }
        _testing.value = false
    }

    /** The built-in models to list (detector first, then recognizer). */
    val models: List<MangaModelInfo> = BuiltInModels.all

    private fun launch(block: suspend () -> Unit) = viewModelScope.launch { block() }
}
