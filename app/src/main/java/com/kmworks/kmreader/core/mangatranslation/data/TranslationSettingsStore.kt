package com.kmworks.kmreader.core.mangatranslation.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.kmworks.kmreader.core.network.ServerConfigStore
import com.kmworks.kmreader.core.network.instanceStorageKey
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton
import com.kmworks.kmreader.core.mangatranslation.model.TranslationPreferences
import com.kmworks.kmreader.core.mangatranslation.model.TranslationProvider
import com.kmworks.kmreader.core.mangatranslation.model.cacheSignature

private val Context.mangaTranslationSettings by preferencesDataStore(name = "manga_translation")

/**
 * Settings for manga translation, mirroring iOS `MangaProviderLibrary` + `AppConfig.mangaTranslation`.
 *
 * Two scopes:
 * - Preferences (enabled, selected models, languages, metadata opt-in) are per-instance and keyed by the
 *   active session, exactly like AppSettingsStore: Komga instances never share a model choice or language.
 * - The provider list is device-level: an API key belongs to the person who owns the device, not to a
 *   library. It is stored locally only and is never synced through ClientSettingsSync.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class TranslationSettingsStore @Inject constructor(
    @ApplicationContext context: Context,
    private val serverConfig: ServerConfigStore,
    private val secrets: TranslationSecretStore,
) {
    private val store = context.mangaTranslationSettings
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val activeInstanceKey: Flow<String> = serverConfig.activeSession
        .map { it.instanceStorageKey() }
        .distinctUntilChanged()

    private fun scopedName(prefix: String, instance: String): String = "$prefix@${instance.ifBlank { "none" }}"

    /** Preferences of the active instance; a fresh instance gets the defaults. */
    val preferences: Flow<TranslationPreferences> =
        activeInstanceKey.flatMapLatest { instance ->
            store.data.map { prefs ->
                val raw = prefs[stringPreferencesKey(scopedName(PREFS_PREFIX, instance))]
                if (raw.isNullOrBlank()) TranslationPreferences()
                else runCatching { json.decodeFromString<TranslationPreferences>(raw) }
                    .getOrDefault(TranslationPreferences())
            }
        }

    /** Device-level list of configured providers. */
    val providers: Flow<List<TranslationProvider>> = store.data.map { prefs ->
        val raw = prefs[stringPreferencesKey(PROVIDERS_KEY)] ?: return@map emptyList()
        runCatching { json.decodeFromString<List<TranslationProvider>>(raw) }
            .getOrDefault(emptyList())
            .map { provider -> provider.copy(apiKey = secrets.decrypt(provider.apiKey)) }
    }

    suspend fun currentPreferences(): TranslationPreferences = preferences.first()

    suspend fun setPreferences(update: (TranslationPreferences) -> TranslationPreferences) {
        val instance = activeInstanceKey.first()
        val key = stringPreferencesKey(scopedName(PREFS_PREFIX, instance))
        store.edit { prefs ->
            val current = prefs[key]?.let { raw ->
                runCatching { json.decodeFromString<TranslationPreferences>(raw) }.getOrNull()
            } ?: TranslationPreferences()
            prefs[key] = json.encodeToString(update(current))
        }
    }

    suspend fun setEnabled(enabled: Boolean) = setPreferences { it.copy(enabled = enabled) }

    suspend fun setAutoTranslate(enabled: Boolean) = setPreferences { it.copy(autoTranslate = enabled) }

    suspend fun bookTranslationOverride(bookId: String): Boolean? =
        currentPreferences().bookTranslationOverrides[bookId]

    suspend fun setBookTranslationOverride(bookId: String, enabled: Boolean) = setPreferences { prefs ->
        prefs.copy(bookTranslationOverrides = prefs.bookTranslationOverrides + (bookId to enabled))
    }

    suspend fun setProvider(id: String?) = setPreferences { it.copy(providerId = id) }

    suspend fun setModels(detectorId: String?, recognizerId: String?) =
        setPreferences { it.copy(detectorModelId = detectorId, recognizerModelId = recognizerId) }

    suspend fun setLanguages(source: String, target: String) =
        setPreferences { it.copy(sourceLanguage = source, targetLanguage = target) }

    suspend fun setIncludeMetadata(enabled: Boolean) = setPreferences { it.copy(includeMetadata = enabled) }

    /** Select the on-device OCR engine (BuiltInModels.RECOGNIZER_ID = manga-ocr, KEMOLATE_ID = Kemolate). */
    suspend fun setRecognizerModel(id: String) = setPreferences { it.copy(recognizerModelId = id) }

    suspend fun currentProvider(): TranslationProvider? {
        val prefs = currentPreferences()
        val id = prefs.providerId ?: return null
        return providers.first().firstOrNull { it.id == id }
    }

    suspend fun upsertProvider(provider: TranslationProvider) {
        store.edit { prefs ->
            val key = stringPreferencesKey(PROVIDERS_KEY)
            val current = prefs[key]?.let { raw ->
                runCatching { json.decodeFromString<List<TranslationProvider>>(raw) }.getOrNull()
            }.orEmpty().toMutableList()
            val idx = current.indexOfFirst { it.id == provider.id }
            val secured = provider.copy(apiKey = secrets.encrypt(provider.apiKey))
            if (idx >= 0) current[idx] = secured else current.add(secured)
            prefs[key] = json.encodeToString(current.toList())
        }
    }

    suspend fun deleteProvider(id: String) {
        val instance = activeInstanceKey.first()
        val prefsKey = stringPreferencesKey(scopedName(PREFS_PREFIX, instance))
        val selected = store.data.first()[prefsKey]?.let { raw ->
            runCatching { json.decodeFromString<TranslationPreferences>(raw) }.getOrNull()
        }?.providerId
        store.edit { prefs ->
            val key = stringPreferencesKey(PROVIDERS_KEY)
            val current = prefs[key]?.let { raw ->
                runCatching { json.decodeFromString<List<TranslationProvider>>(raw) }.getOrNull()
            }.orEmpty().filterNot { it.id == id }
            prefs[key] = json.encodeToString(current)
            if (selected == id) {
                // Clear the selection under the active instance when its provider disappears.
                val p = prefs[prefsKey]?.let { raw ->
                    runCatching { json.decodeFromString<TranslationPreferences>(raw) }.getOrNull()
                } ?: TranslationPreferences()
                prefs[prefsKey] = json.encodeToString(p.copy(providerId = null))
            }
        }
    }

    /** Resolve the composite provider signature used by the cache key. */
    suspend fun providerSignature(): String {
        val prefs = currentPreferences()
        val provider = currentProvider()
        return provider.cacheSignature(prefs.sourceLanguage, prefs.targetLanguage)
    }

    companion object {
        private const val PREFS_PREFIX = "manga_translation_prefs"
        private const val PROVIDERS_KEY = "manga_translation_providers"
    }
}
