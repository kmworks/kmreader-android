package com.kmworks.kmreader.core.network

import android.content.Context
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.kmworks.kmreader.core.local.session.ActiveSession
import com.kmworks.kmreader.core.local.session.LocalInstance
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Server instance and credentials. Auth schemes per the Komga docs: Basic Auth or `X-API-Key`. */
data class ServerConfig(
    val baseUrl: String,
    val username: String = "",
    val password: String = "",
    val apiKey: String = "",
    /** Determined from UserDto.roles during the login probe and saved with the session (gates admin capabilities such as komf). */
    val isAdmin: Boolean = false,
    /**
     * Address that names this instance's local caches, independent of which endpoint is active.
     *
     * Same server, several routes: switching from the public URL to the LAN address must not look
     * like another server, or every cache, pin and per-instance preference would go cold. Blank
     * means "use [baseUrl]" — which is exactly the pre-endpoint behaviour, so existing installs
     * keep their cache namespace without a migration.
     */
    val cacheKeyUrl: String = "",
    /** Synchronous snapshot of the active address's secret HTTP headers. */
    val customHeaders: List<CustomHttpHeader> = emptyList(),
) {
    val useApiKey: Boolean get() = apiKey.isNotBlank()
    val isConfigured: Boolean get() = baseUrl.isNotBlank() && (useApiKey || (username.isNotBlank() && password.isNotBlank()))

    /** Normalized base URL (trailing slash removed). */
    val normalizedBaseUrl: String get() = baseUrl.trimEnd('/')

    /** Address that anchors the caches (see [cacheKeyUrl]). */
    val normalizedCacheKeyUrl: String
        get() = cacheKeyUrl.trimEnd('/').ifBlank { normalizedBaseUrl }

    /**
     * Stable, non-secret identity of this instance (same key the instance list dedupes on).
     * Used to namespace on-disk caches per server account, so it must never include credentials.
     */
    val cacheNamespace: String get() = "$normalizedCacheKeyUrl#$username"

    /**
     * Host + account identity of the Komga session token (`X-Auth-Token`).
     *
     * Deliberately the same shape as [cacheNamespace] but kept separate: a session token is only
     * valid on the host that issued it, so this must keep naming the actual address even if the
     * cache identity later stops depending on a single endpoint.
     */
    val sessionIdentity: String get() = "$normalizedBaseUrl#$username"
}

/**
 * Stable, non-secret token of an instance identity ([ServerConfig.cacheNamespace]) that is safe inside a
 * preference key name, an on-disk directory name and a Room column: letters, digits and `-._#` survive,
 * everything else becomes `_`.
 *
 * Two accounts of the same server are two instances (the username is part of the identity), so per-instance
 * state never leaks between them.
 */
fun serverInstanceKey(namespace: String): String {
    val cleaned = namespace.map { ch ->
        if (ch.isLetterOrDigit() || ch in "-._#") ch else '_'
    }.joinToString("")
    return cleaned.trim('.', '_', '#').take(96).ifBlank { "default" }
}

/** [serverInstanceKey] of this configuration's identity (empty while no server is configured). */
fun ServerConfig?.instanceStorageKey(): String = this?.let { serverInstanceKey(it.cacheNamespace) }.orEmpty()

/**
 * Instance key of the **active session**, for per-instance preferences (library scope, pins, presets).
 *
 * A Komga session keeps exactly the key it always had, so existing preferences are untouched. On My
 * Device gets its own key: it deliberately preserves the Komga configuration while active, so keying
 * preferences on that configuration wrote a local choice into the server's namespace — switching
 * between the two then showed the other instance's library ids and overwrote its remembered scope.
 */
fun ActiveSession.instanceStorageKey(): String = when (this) {
    is ActiveSession.Komga -> config.instanceStorageKey()
    is ActiveSession.Local -> serverInstanceKey(LocalInstance.cacheNamespace(instanceId))
    ActiveSession.SignedOut -> ""
}

private val Context.serverConfigStore by preferencesDataStore(name = "server_config")

/** Persistence of the instance configuration (DataStore). */
class ServerConfigStore(private val context: Context) {

    private object Keys {
        val BaseUrl = stringPreferencesKey("base_url")
        val Username = stringPreferencesKey("username")
        val Password = stringPreferencesKey("password")
        val ApiKey = stringPreferencesKey("api_key")
        val IsAdmin = booleanPreferencesKey("is_admin")
        /** Address anchoring the instance's caches, independent of the active endpoint (blank = base_url). */
        val CacheKeyUrl = stringPreferencesKey("cache_key_url")
        /** Active address's custom HTTP headers (JSON array; missing on legacy installs = empty). */
        val CustomHeadersJson = stringPreferencesKey("custom_headers_json")
        /** Saved server instance list (JSON array, mirrors the iOS komga_instance table). */
        val InstancesJson = stringPreferencesKey("instances_json")
        /**
         * Which instance owns the current session. Missing on installs written before Local Mode:
         * those fall back to "a configured Komga session is active", exactly the old behaviour.
         */
        val ActiveSessionKind = stringPreferencesKey("active_session_kind")
        /** Fixed local-instance id; only meaningful when [ActiveSessionKind] is [ACTIVE_SESSION_LOCAL]. */
        val ActiveSessionId = stringPreferencesKey("active_session_id")
        /**
         * Monotonic counter bumped only when the active *instance identity* changes (switch/login/
         * local/logout), never on same-instance writes such as lastUsedAt or endpoint changes.
         * The UI folds it into each tab's saveable-state key so switching servers drops scroll
         * positions — including when switching back to a previously used server, whose Session
         * value compares equal and would otherwise restore its old offset.
         */
        val SessionEpoch = longPreferencesKey("session_epoch")
    }

    private val json = Json { ignoreUnknownKeys = true }

    private fun decodeCustomHeaders(raw: String?): List<CustomHttpHeader> =
        raw?.takeIf { it.isNotBlank() }?.let { text ->
            runCatching { json.decodeFromString<List<CustomHttpHeader>>(text) }
                .getOrNull()
                ?.let(CustomHttpHeader::normalized)
        }.orEmpty()

    val config: Flow<ServerConfig?> = context.serverConfigStore.data.map(::readActiveConfig)

    /**
     * Bumped whenever the active instance *identity* changes (switch / login / local / logout).
     * Same-instance writes (lastUsedAt, endpoint change) leave it untouched. The UI folds this into
     * each tab's saveable-state key so a switch drops scroll positions, including when returning to
     * a previously used server whose [ActiveSession] value compares equal.
     */
    val sessionEpoch: Flow<Long> = context.serverConfigStore.data.map { it[Keys.SessionEpoch] ?: 0L }

    /**
     * Active instance kind. Kept beside the Komga credentials instead of replacing them: entering
     * On My Device preserves the saved server configuration, so returning to the server needs no
     * new login and clearing server data can never delete the local library.
     */
    val activeSession: Flow<ActiveSession> = context.serverConfigStore.data.map(::readActiveSession)

    private fun readActiveConfig(prefs: Preferences): ServerConfig? {
        val baseUrl = prefs[Keys.BaseUrl].orEmpty()
        if (baseUrl.isBlank()) return null
        return ServerConfig(
            baseUrl = baseUrl,
            username = prefs[Keys.Username].orEmpty(),
            password = prefs[Keys.Password].orEmpty(),
            apiKey = prefs[Keys.ApiKey].orEmpty(),
            isAdmin = prefs[Keys.IsAdmin] ?: false,
            cacheKeyUrl = prefs[Keys.CacheKeyUrl].orEmpty(),
            customHeaders = decodeCustomHeaders(prefs[Keys.CustomHeadersJson]),
        )
    }

    private fun readActiveSession(prefs: Preferences): ActiveSession =
        resolveActiveSession(
            kind = prefs[Keys.ActiveSessionKind],
            localInstanceId = prefs[Keys.ActiveSessionId],
            config = readActiveConfig(prefs),
        )

    private fun writeActiveConfig(prefs: MutablePreferences, config: ServerConfig) {
        prefs[Keys.BaseUrl] = config.normalizedBaseUrl
        prefs[Keys.Username] = config.username
        prefs[Keys.Password] = config.password
        prefs[Keys.ApiKey] = config.apiKey
        prefs[Keys.IsAdmin] = config.isAdmin
        prefs[Keys.CacheKeyUrl] = config.normalizedCacheKeyUrl
        prefs[Keys.CustomHeadersJson] = json.encodeToString(CustomHttpHeader.normalized(config.customHeaders))
        markKomgaActive(prefs)
    }

    /** Saving, probing or logging in to a Komga instance always leaves Local Mode. */
    private fun markKomgaActive(prefs: MutablePreferences) {
        prefs[Keys.ActiveSessionKind] = ACTIVE_SESSION_KOMGA
        prefs.remove(Keys.ActiveSessionId)
    }

    /** Saved instance list, ordered by lastUsedAt descending (mirrors iOS fetchServerDisplayItems). */
    val instances: Flow<List<ServerInstance>> = context.serverConfigStore.data.map { prefs ->
        decodeInstances(prefs[Keys.InstancesJson])
            .ifEmpty {
                // Migration: when only the legacy single-value keys exist, seed the current configuration as the first instance
                val baseUrl = prefs[Keys.BaseUrl].orEmpty()
                if (baseUrl.isBlank()) {
                    emptyList()
                } else {
                    listOf(
                        ServerInstance.fromConfig(
                            ServerConfig(
                                baseUrl = baseUrl,
                                username = prefs[Keys.Username].orEmpty(),
                                password = prefs[Keys.Password].orEmpty(),
                                apiKey = prefs[Keys.ApiKey].orEmpty(),
                                isAdmin = prefs[Keys.IsAdmin] ?: false,
                                cacheKeyUrl = prefs[Keys.CacheKeyUrl].orEmpty(),
                            ),
                        ),
                    )
                }
            }
            .sortedByDescending { it.lastUsedAt }
    }

    private fun decodeInstances(raw: String?): List<ServerInstance> =
        raw?.takeIf { it.isNotBlank() }?.let { text ->
            runCatching { json.decodeFromString<List<ServerInstance>>(text) }
                // Rows written before endpoints existed carry only baseUrl: normalized() derives the
                // endpoint list and the cache anchor from it, which is the key the caches already use.
                .getOrNull()?.map { it.normalized() }
        }.orEmpty()

    /**
     * Write the active session. [bumpEpoch] advances the instance-identity epoch, which drops the UI's
     * saved tab state (scroll positions and drafts). Switching to a different instance must bump; a
     * same-instance edit (renaming, changing a password/API key, endpoint failover) must not yank the
     * user back to the top of every tab.
     */
    suspend fun save(config: ServerConfig, bumpEpoch: Boolean = true) {
        context.serverConfigStore.edit { prefs ->
            writeActiveConfig(prefs, config)
            if (bumpEpoch) bumpSessionEpoch(prefs)
        }
    }

    /** Advance the identity-change epoch inside the same DataStore transaction as the session write. */
    private fun bumpSessionEpoch(prefs: MutablePreferences) {
        prefs[Keys.SessionEpoch] = (prefs[Keys.SessionEpoch] ?: 0L) + 1
    }

    /**
     * Replace the active session only if it is still [expected]. DataStore serializes the whole edit,
     * so a probe that finished after another login/switch cannot write its stale configuration back.
     */
    suspend fun saveIfCurrent(expected: ServerConfig, config: ServerConfig): Boolean {
        var saved = false
        context.serverConfigStore.edit { prefs ->
            // A probe started on the server must not drag the app back out of On My Device.
            if (prefs[Keys.ActiveSessionKind] == ACTIVE_SESSION_LOCAL) return@edit
            if (readActiveConfig(prefs) != expected) return@edit
            writeActiveConfig(prefs, config)
            saved = true
        }
        return saved
    }

    /**
     * Persist a successful login and activate its canonical instance in one DataStore transaction
     * (mirrors iOS upsertInstance): deduped by any saved address + username; repeated logins refresh
     * credentials and lastUsedAt without creating orphan instances. Activating the upserted row is
     * important when login used a new address: the active config must keep the existing cache anchor.
     * [displayName] is the optional custom name; an existing instance keeps its name when it is blank.
     */
    suspend fun activateLogin(config: ServerConfig, displayName: String? = null): ServerConfig {
        val trimmedName = displayName?.trim().orEmpty()
        var activated: ServerConfig? = null
        context.serverConfigStore.edit { prefs ->
            val list = decodeInstances(prefs[Keys.InstancesJson]).toMutableList()
            // Signing in through a different address of an already saved server must refresh that
            // instance, not create a duplicate with its own caches.
            val existingIndex = list.indexOfFirst {
                it.username == config.username && it.containsUrl(config.normalizedBaseUrl)
            }
            val instance = if (existingIndex >= 0) {
                val existing = list[existingIndex]
                ServerInstance.fromConfig(
                    config,
                    existingId = existing.id,
                    createdAt = existing.createdAt,
                    name = trimmedName.ifBlank { existing.name },
                    endpoints = existing.endpoints,
                    cacheKeyUrl = existing.cacheKeyUrl,
                    // Re-logging in must not silently strip the server's privacy flag.
                    protected = existing.protected,
                )
            } else {
                ServerInstance.fromConfig(config, name = trimmedName)
            }
            if (existingIndex >= 0) list[existingIndex] = instance else list.add(instance)
            prefs[Keys.InstancesJson] = json.encodeToString(list)
            val active = instance.toConfig()
            writeActiveConfig(prefs, active)
            bumpSessionEpoch(prefs)
            activated = active
        }
        return checkNotNull(activated)
    }

    /** Update an instance's lastUsedAt (called after switching/login, keeping the list order fresh). */
    suspend fun touchInstance(config: ServerConfig) {
        context.serverConfigStore.edit { prefs ->
            val list = decodeInstances(prefs[Keys.InstancesJson])
            val index = list.indexOfFirst {
                it.username == config.username && it.containsUrl(config.normalizedBaseUrl)
            }
            if (index >= 0) {
                val updated = list.toMutableList()
                updated[index] = updated[index].copy(lastUsedAt = System.currentTimeMillis())
                prefs[Keys.InstancesJson] = json.encodeToString(updated)
            }
        }
    }

    /**
     * Record the address an instance is now using, keeping the cache anchor untouched
     * (mirrors iOS `updateInstanceActiveEndpoint`). The new address joins the endpoint list
     * when switching to one that was not saved yet.
     */
    suspend fun updateInstanceActiveEndpoint(id: String, url: String) {
        val normalized = ServerEndpoint.normalizeServerUrl(url)
        if (id.isBlank() || normalized.isEmpty()) return
        context.serverConfigStore.edit { prefs ->
            val list = decodeInstances(prefs[Keys.InstancesJson]).toMutableList()
            val index = list.indexOfFirst { it.id == id }
            if (index < 0) return@edit
            val instance = list[index]
            list[index] = instance.copy(
                baseUrl = normalized,
                endpoints = ServerEndpoint.normalized(instance.endpoints + ServerEndpoint(url = normalized)),
            )
            prefs[Keys.InstancesJson] = json.encodeToString(list)
        }
    }

    /**
     * Full instance update (saved from the edit page): replaced by id; if any of the updated
     * addresses already belongs to another instance of the same account, that other instance is
     * removed (mirrors the dedup semantics of the iOS upsertInstance).
     */
    suspend fun updateInstance(updated: ServerInstance) {
        context.serverConfigStore.edit { prefs ->
            val list = decodeInstances(prefs[Keys.InstancesJson])
            if (list.none { it.id == updated.id }) return@edit
            val normalized = updated.normalized()
            val next = list
                .filter { other ->
                    if (other.id == normalized.id) return@filter true
                    val sharesAddress = other.username == normalized.username &&
                        other.allEndpoints.any { normalized.containsUrl(it.normalizedUrl) }
                    !sharesAddress
                }
                .map { if (it.id == normalized.id) normalized else it }
                .sortedByDescending { it.lastUsedAt }
            prefs[Keys.InstancesJson] = json.encodeToString(next)
        }
    }

    /** Delete an instance (including credentials; mirrors iOS deleteServerDisplayItem). */
    suspend fun deleteInstance(id: String) {
        context.serverConfigStore.edit { prefs ->
            val remaining = decodeInstances(prefs[Keys.InstancesJson]).filterNot { it.id == id }
            prefs[Keys.InstancesJson] = json.encodeToString(remaining)
        }
    }

    /**
     * Enter On My Device. The saved Komga credentials stay untouched: they are the way back to the
     * server, and clearing server state later must not be able to interpret this as a logout.
     */
    suspend fun activateLocal(instanceId: String = LocalInstance.ID) {
        val id = instanceId.takeIf { it.isNotBlank() } ?: LocalInstance.ID
        context.serverConfigStore.edit { prefs ->
            prefs[Keys.ActiveSessionKind] = ACTIVE_SESSION_LOCAL
            prefs[Keys.ActiveSessionId] = id
            bumpSessionEpoch(prefs)
        }
    }

    /** Clear only the active session keys, keeping the instance rows (mirrors the iOS default logout: still one tap away from switching back). */
    suspend fun clearActiveSession() {
        context.serverConfigStore.edit { prefs ->
            prefs.remove(Keys.BaseUrl)
            prefs.remove(Keys.Username)
            prefs.remove(Keys.Password)
            prefs.remove(Keys.ApiKey)
            prefs.remove(Keys.IsAdmin)
            // The cache anchor goes with the session: the next sign-in re-establishes its own.
            prefs.remove(Keys.CacheKeyUrl)
            prefs.remove(Keys.CustomHeadersJson)
            prefs.remove(Keys.ActiveSessionKind)
            prefs.remove(Keys.ActiveSessionId)
            bumpSessionEpoch(prefs)
        }
    }

    suspend fun clear() {
        context.serverConfigStore.edit { it.clear() }
    }
}

private const val ACTIVE_SESSION_KOMGA = "komga"
private const val ACTIVE_SESSION_LOCAL = "local"

/**
 * Resolve the saved session kind with the legacy rule intact: before Local Mode existed the only
 * signal was a configured Komga server, so a missing kind must keep signing those installs in.
 * An unknown future kind is treated as signed out rather than guessing an instance.
 */
internal fun resolveActiveSession(
    kind: String?,
    localInstanceId: String?,
    config: ServerConfig?,
): ActiveSession = when (kind) {
    ACTIVE_SESSION_LOCAL -> ActiveSession.Local(
        localInstanceId?.takeIf { it.isNotBlank() } ?: LocalInstance.ID,
    )
    ACTIVE_SESSION_KOMGA, null -> config
        ?.takeIf { it.isConfigured }
        ?.let(ActiveSession::Komga)
        ?: ActiveSession.SignedOut
    else -> ActiveSession.SignedOut
}
