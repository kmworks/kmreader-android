package com.kmworks.kmreader.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kmworks.kmreader.core.mangatranslation.data.TranslationSettingsStore
import com.kmworks.kmreader.core.mangatranslation.data.TranslationStore
import com.kmworks.kmreader.core.mangatranslation.inference.BuiltInModels
import com.kmworks.kmreader.core.mangatranslation.inference.ModelManager
import com.kmworks.kmreader.core.mangatranslation.model.MangaModelInfo
import com.kmworks.kmreader.core.mangatranslation.model.ModelStatus
import com.kmworks.kmreader.core.mangatranslation.model.TranslationPreferences
import com.kmworks.kmreader.core.mangatranslation.model.TranslationProvider
import com.kmworks.kmreader.core.network.SessionManager
import com.kmworks.kmreader.core.network.instanceStorageKey
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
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
) : ViewModel() {

    val preferences: StateFlow<TranslationPreferences> = settings.preferences
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TranslationPreferences())

    val providers: StateFlow<List<TranslationProvider>> = settings.providers
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val modelStatus: StateFlow<Map<String, ModelStatus>> = modelManager.status
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val modelProgress: StateFlow<Map<String, Float>> = modelManager.progress
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** Human-readable download failure, cleared on the next attempt. */
    private val _modelError = MutableStateFlow<String?>(null)
    val modelError: StateFlow<String?> = _modelError

    init {
        modelManager.refreshStatus()
    }

    fun setEnabled(enabled: Boolean) = launch { settings.setEnabled(enabled) }

    fun setProvider(id: String?) = launch { settings.setProvider(id) }

    fun setLanguages(source: String, target: String) = launch { settings.setLanguages(source, target) }

    fun setIncludeMetadata(enabled: Boolean) = launch { settings.setIncludeMetadata(enabled) }

    fun saveProvider(provider: TranslationProvider) = launch {
        settings.upsertProvider(provider)
        // First service added: select it so the reader can run without a second trip here.
        if (settings.currentPreferences().providerId == null) settings.setProvider(provider.id)
    }

    fun deleteProvider(id: String) = launch { settings.deleteProvider(id) }

    fun downloadModel(info: MangaModelInfo) = launch {
        _modelError.value = null
        runCatching { modelManager.download(info) }
            .onFailure { _modelError.value = it.message }
        modelManager.refreshStatus()
    }

    fun deleteModel(info: MangaModelInfo) = launch {
        modelManager.delete(info)
        modelManager.refreshStatus()
    }

    /** Drop every cached page translation of the active instance (e.g. after a recognition-code fix). */
    fun clearTranslationCache() = launch {
        translationStore.clearInstance(sessionManager.activeSession.value.instanceStorageKey())
    }

    /** The built-in models to list (detector first, then recognizer). */
    val models: List<MangaModelInfo> = BuiltInModels.all

    private fun launch(block: suspend () -> Unit) = viewModelScope.launch { block() }
}
