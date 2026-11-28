package com.kmworks.kmreader.core.network

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

private val Context.sessionTokenDataStore by preferencesDataStore(name = "session_tokens")

/**
 * Komga session tokens (`X-Auth-Token`), one per host + account, mirroring the iOS
 * `AppConfig.current.sessionToken` behaviour: the full credential is exchanged once for a token, and
 * every later request sends only the token. Per-request Basic Auth is what floods the server's
 * authentication log and re-runs the password check on every image, list and SSE frame.
 *
 * Tokens are deliberately scoped per host (`baseUrl#username`) rather than per cache namespace: a
 * Komga session token is only valid on the instance that issued it, so another address of the same
 * server (or another account on the same address) must never receive somebody else's token. The
 * cache identity may later become endpoint-independent; the token may not.
 */
@Singleton
class SessionTokenStore @Inject constructor(
    @ApplicationContext context: Context,
    private val scope: CoroutineScope,
) {

    private object Keys {
        val Tokens = stringPreferencesKey("tokens_json")
    }

    private val store = context.sessionTokenDataStore
    private val json = Json { ignoreUnknownKeys = true }
    private val mapSerializer = MapSerializer(String.serializer(), String.serializer())

    private val lock = Any()
    private val loaded = CompletableDeferred<Unit>()

    /**
     * In-memory mirror: the OkHttp interceptor runs on network threads and must read a token without
     * suspending, so reads go through this copy-on-write map instead of the DataStore.
     */
    @Volatile
    private var tokens: Map<String, String> = emptyMap()

    /**
     * The host+account the app is signed in to right now. Tokens are only accepted from that session
     * (see [putNow]); a late response from an address the app already left must not resurrect a
     * token the user just logged out of.
     */
    @Volatile
    private var activeIdentity: String = ""

    init {
        scope.launch {
            val stored = runCatching { store.data.first()[Keys.Tokens] }.getOrNull()
            val decoded = decode(stored)
            synchronized(lock) {
                // A token captured while the disk read was in flight wins over the older snapshot.
                tokens = decoded + tokens
            }
            loaded.complete(Unit)
        }
    }

    /** Token for [identity] (`baseUrl#username`), or empty when this host has none. */
    fun token(identity: String): String = tokens[identity].orEmpty()

    /** Bind the store to the active session (called by [SessionManager] on every client rebuild). */
    fun setActive(identity: String) {
        activeIdentity = identity
    }

    fun isActive(identity: String): Boolean = identity.isNotEmpty() && identity == activeIdentity

    /**
     * Record a token without suspending (OkHttp interceptor / authenticator callers).
     * Ignored for a host that is not the current session: only an explicit [set] may seed another
     * address (login or edit-server validation).
     */
    fun putNow(identity: String, token: String) {
        if (!isActive(identity) || token.isEmpty() || tokens[identity] == token) return
        synchronized(lock) { tokens = tokens + (identity to token) }
        scope.launch {
            loaded.await()
            persist()
        }
    }

    /** Record a token from a suspend caller (login / edit-server validation of a new address). */
    suspend fun set(identity: String, token: String) {
        if (identity.isBlank() || token.isBlank()) return
        loaded.await()
        synchronized(lock) { tokens = tokens + (identity to token) }
        persist()
    }

    /** Drop the token of one host+account (logout, credential change). */
    suspend fun clear(identity: String) {
        if (identity.isBlank()) return
        loaded.await()
        synchronized(lock) { tokens = tokens - identity }
        persist()
    }

    suspend fun clearAll() {
        loaded.await()
        synchronized(lock) { tokens = emptyMap() }
        store.edit { it.remove(Keys.Tokens) }
    }

    private suspend fun persist() {
        val snapshot = tokens
        store.edit { prefs -> prefs[Keys.Tokens] = json.encodeToString(mapSerializer, snapshot) }
    }

    private fun decode(raw: String?): Map<String, String> =
        raw?.takeIf { it.isNotBlank() }
            ?.let { text -> runCatching { json.decodeFromString(mapSerializer, text) }.getOrNull() }
            .orEmpty()
}
