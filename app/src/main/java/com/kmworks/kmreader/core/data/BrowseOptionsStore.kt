package com.kmworks.kmreader.core.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.kmworks.kmreader.core.network.ServerConfigStore
import com.kmworks.kmreader.core.network.instanceStorageKey
import com.kmworks.kmreader.data.BrowseOptions
import com.kmworks.kmreader.data.BrowseOptionsScope
import com.kmworks.kmreader.data.normalizedFor
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

private val Context.browseOptionsStore: DataStore<Preferences> by preferencesDataStore(
    name = "browse_options",
)

/**
 * Current sort and conditions of the catalogue panels, kept per server instance and per panel.
 *
 * Mirrors the iOS `@AppStorage("seriesBrowseOptions")` / `collectionSeriesBrowseOptions` / … family:
 * leaving a list and coming back (or restarting the app) restores the user's standing choice instead
 * of resetting every panel to defaults. The three surfaces that must stay transient -- the search tab,
 * a dashboard section detail and the library page a metadata chip pushed -- simply never use this store.
 *
 * Per instance like [FilterPresetStore]: conditions name authors, tags and library ids that only mean
 * something on the server they came from. [activeInstance] also makes [options] emit again on a server
 * switch, so a screen can adopt that server's own options instead of carrying the old ones over.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class BrowseOptionsStore @Inject constructor(
    @ApplicationContext context: Context,
    private val serverConfig: ServerConfigStore,
    scope: CoroutineScope,
) {
    private val store = context.browseOptionsStore
    private val json = Json { ignoreUnknownKeys = true }

    private val activeInstance: Flow<String> = serverConfig.activeSession
        .map { it.instanceStorageKey() }
        .distinctUntilChanged()

    /**
     * Options of one panel. Emits the scope default when this instance recorded nothing, and always
     * normalizes the stored sort token against the panel's current vocabulary.
     */
    fun options(target: BrowseOptionsScope): Flow<BrowseOptions> = activeInstance.flatMapLatest { instance ->
        store.data.map { prefs -> decode(prefs[key(instance, target)], target) }
    }

    /** Persist one panel's options for the current instance. */
    suspend fun save(target: BrowseOptionsScope, options: BrowseOptions) {
        val instance = serverConfig.activeSession.first().instanceStorageKey()
        val value = json.encodeToString(options.normalizedFor(target))
        store.edit { prefs -> prefs[key(instance, target)] = value }
        // A page opened right after a change must not read the previous value while the DataStore
        // emission is still in flight (same warm-snapshot rule as AppSettingsStore.browseLayout).
        snapshot.update { it + (slot(instance, target) to value) }
    }

    /**
     * Synchronous best-effort read for a screen's first frame; the cold [options] flow is the authority
     * and corrects a snapshot that was not warm yet.
     */
    fun cached(target: BrowseOptionsScope): BrowseOptions =
        decode(snapshot.value[slot(currentInstance, target)], target)

    private fun decode(raw: String?, target: BrowseOptionsScope): BrowseOptions = raw
        ?.let { runCatching { json.decodeFromString<BrowseOptions>(it) }.getOrNull() }
        ?.normalizedFor(target)
        ?: target.defaultOptions

    /** `@` never occurs in an instance key (it is sanitized), so scopes cannot collide. */
    private fun key(instance: String, target: BrowseOptionsScope) =
        stringPreferencesKey(slot(instance, target))

    private fun slot(instance: String, target: BrowseOptionsScope): String =
        "browse_options@${instance.ifBlank { NO_INSTANCE }}@${target.name}"

    /** Warm copy of the raw JSON strings, collected eagerly from construction like the layout snapshot. */
    private val snapshot = MutableStateFlow<Map<String, String>>(emptyMap())

    /** Instance the warm snapshot belongs to; [cached] uses it instead of suspending for a flow value. */
    @Volatile
    private var currentInstance: String = ""

    init {
        scope.launch {
            activeInstance.flatMapLatest { instance ->
                store.data.map { prefs ->
                    instance to BrowseOptionsScope.entries.mapNotNull { target ->
                        val slot = slot(instance, target)
                        prefs[key(instance, target)]?.let { slot to it }
                    }.toMap()
                }
            }.collect { (instance, values) ->
                currentInstance = instance
                snapshot.value = values
            }
        }
    }

    private companion object {
        /** Instance placeholder while no server is configured (same convention as AppSettingsStore). */
        const val NO_INSTANCE = "none"
    }
}
