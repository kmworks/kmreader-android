package com.kmworks.kmreader.core.network

import com.kmworks.kmreader.core.logging.AppLog
import java.util.concurrent.TimeUnit
import okhttp3.Authenticator
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route

/**
 * Credential headers for one request, mirroring iOS `APIClient.applyAuthHeaders`:
 * a stored session token stands in for the credential, so Komga neither re-checks the password
 * nor writes an authentication-activity row per request.
 */
internal fun komgaAuthHeaders(config: ServerConfig, sessionToken: String): Map<String, String> =
    buildMap {
        if (sessionToken.isNotEmpty()) put("X-Auth-Token", sessionToken)
        if (config.useApiKey) {
            // API-key instances keep the key alongside the token: Komga skips re-authenticating the
            // key while the session is valid and falls back to it once the token expires.
            put("X-API-Key", config.apiKey)
        } else if (sessionToken.isEmpty()) {
            put("Authorization", Credentials.basic(config.username, config.password))
        }
    }

/**
 * Whether [url] still points at [baseUrl] (the base itself or a sub-path of it). A late response
 * from an address the app has already left must not rewrite this session's token.
 */
internal fun targetsBaseUrl(url: String, baseUrl: String): Boolean {
    if (baseUrl.isEmpty()) return false
    return url == baseUrl || url.startsWith("$baseUrl/")
}

/**
 * Transparent session refresh on 401, the Android counterpart of the iOS `reLoginActor` retry in
 * `APIClient`: the credential is exchanged for a fresh `X-Auth-Token` and the request is retried
 * once with it.
 *
 * A request that carried no token is not retried: with no token the request already sent the
 * credential, so a 401 means the credential itself is wrong. API-key instances are never retried
 * either — a key cannot be refreshed, which is also how iOS treats them.
 */
internal class KomgaSessionAuthenticator(
    private val config: ServerConfig,
    private val tokens: SessionTokenStore,
) : Authenticator {

    private val identity = config.sessionIdentity

    override fun authenticate(route: Route?, response: Response): Request? {
        if (config.useApiKey) return null
        val usedToken = response.request.header("X-Auth-Token").orEmpty()
        if (usedToken.isEmpty()) return null
        // One refresh per call: OkHttp marks a response that already went through an authenticator
        // by setting its priorResponse, twice means a fresh token was refused too.
        if (response.priorResponse?.priorResponse != null) return null

        // Another call may have refreshed while this one was in flight: reuse its token instead of
        // logging in again, so a burst of 401s costs exactly one login.
        val latest = tokens.token(identity)
        if (latest.isNotEmpty() && latest != usedToken) return response.request.withToken(latest)

        return synchronized(LOGIN_LOCK) {
            val refreshed = tokens.token(identity)
            if (refreshed.isNotEmpty() && refreshed != usedToken) {
                response.request.withToken(refreshed)
            } else {
                val issued = runCatching { requestSessionToken() }.getOrElse { error ->
                    AppLog.w(TAG, "Session refresh failed: ${error.message}")
                    ""
                }
                if (issued.isEmpty()) {
                    null
                } else {
                    AppLog.i(TAG, "Session refreshed after HTTP 401")
                    tokens.putNow(identity, issued)
                    response.request.withToken(issued)
                }
            }
        }
    }

    /** Exchange the credential for a session token (iOS `GET /api/v2/users/me?remember-me=true`). */
    private fun requestSessionToken(): String {
        val request = Request.Builder()
            .url(config.normalizedBaseUrl + "/api/v2/users/me?remember-me=true")
            .header("User-Agent", ApiClients.USER_AGENT)
            // Explicitly empty, mirroring iOS: the dead token must not ride along with the credential.
            .header("X-Auth-Token", "")
            .header("Authorization", Credentials.basic(config.username, config.password))
            .get()
            .build()
        // A dedicated client keeps the refresh out of this instance's own authenticator (no recursion)
        // and out of the reachability accounting, which must not see the refresh as a server failure.
        loginClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                AppLog.w(TAG, "Session refresh rejected: HTTP ${response.code}")
                return ""
            }
            return response.header("X-Auth-Token").orEmpty()
        }
    }

    private fun Request.withToken(token: String): Request =
        newBuilder()
            // The token replaces the credential: Authorization is not re-added.
            .header("X-Auth-Token", token)
            .build()

    /** Refresh client: no authenticator/interceptors except redirect-safe custom headers. */
    private val loginClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(LOGIN_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(LOGIN_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .addNetworkInterceptor(CustomHeadersInterceptor(config.normalizedBaseUrl, config.customHeaders))
        .build()

    private companion object {
        const val TAG = "Auth"

        /** One login at a time across clients: concurrent 401s would otherwise stampede the server. */
        val LOGIN_LOCK = Any()

        const val LOGIN_TIMEOUT_SECONDS = 5L
    }
}
