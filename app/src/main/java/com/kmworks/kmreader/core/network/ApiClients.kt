package com.kmworks.kmreader.core.network

import com.kmworks.kmreader.core.api.APIKeysApi
import com.kmworks.kmreader.core.api.AnnouncementsApi
import com.kmworks.kmreader.core.api.BooksApi
import com.kmworks.kmreader.core.api.CollectionsApi
import com.kmworks.kmreader.core.api.CurrentUserApi
import com.kmworks.kmreader.core.api.DuplicatePagesApi
import com.kmworks.kmreader.core.api.LibrariesApi
import com.kmworks.kmreader.core.api.ReadlistsApi
import com.kmworks.kmreader.core.api.ReferentialMetadataApi
import com.kmworks.kmreader.core.api.SeriesApi
import com.kmworks.kmreader.core.api.UserSessionApi
import com.kmworks.kmreader.core.data.MetadataApi
import com.kmworks.kmreader.core.data.SmartListsApi
import com.kmworks.kmreader.core.logging.AppLog
import com.kmworks.kmreader.core.server.ServerApi
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.logging.HttpLoggingInterceptor
import okhttp3.sse.EventSource
import okhttp3.sse.EventSourceListener
import okhttp3.sse.EventSources
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.converter.scalars.ScalarsConverterFactory

/**
 * All Komga API clients built from an instance configuration.
 *
 * Authentication mirrors iOS `APIClient`: when a session token is available it is sent as
 * `X-Auth-Token` and the full credential is not repeated; API-key instances send the key as well
 * (Komga skips re-authenticating a key while the token is valid). With no token the request falls
 * back to Basic Auth / the API key, so a fresh install logs in exactly like before.
 *
 * [sessionTokens] is null for temporary clients (login and edit-server validation): those must
 * neither inherit a token from another session nor record the token they get back — the caller
 * persists it explicitly once the credentials are accepted.
 */
class ApiClients(
    config: ServerConfig,
    timeoutSeconds: Int = DEFAULT_TIMEOUT_SECONDS,
    private val reachability: ServerReachability? = null,
    private val sessionTokens: SessionTokenStore? = null,
) {

    // A rebuilt client means another session (or another timeout): start with a clean verdict.
    // The generation also prevents this client's late responses from mutating its replacement's state.
    private val reachabilitySession = reachability?.activate() ?: 0L

    /** Normalized base URL (used to compose direct URLs such as thumbnails). */
    val baseUrl: String = config.normalizedBaseUrl

    /** The configuration this client was built for (SseService tells a rebuild apart from an instance switch). */
    val config: ServerConfig = config

    /** Identity of the instance this client was built for (namespaces the on-disk image caches). */
    val cacheNamespace: String = config.cacheNamespace

    /** Host + account the session token belongs to (see [SessionTokenStore]). */
    private val sessionIdentity: String = config.sessionIdentity

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        isLenient = true
    }

    val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(timeoutSeconds.toLong(), TimeUnit.SECONDS)
        .readTimeout(timeoutSeconds.toLong(), TimeUnit.SECONDS)
        .writeTimeout(timeoutSeconds.toLong(), TimeUnit.SECONDS)
        // Runs for redirect follow-ups too: secrets stay on this address's host.
        .addNetworkInterceptor(CustomHeadersInterceptor(baseUrl, config.customHeaders))
        .addInterceptor { chain ->
            // The token is read per request (not captured once at build time): a refresh issued by
            // the authenticator, or by any other in-flight call, applies to the very next request
            // without rebuilding the client (which would tear down SSE and the image loaders).
            val sessionToken = sessionTokens?.token(sessionIdentity).orEmpty()
            val request = chain.request().newBuilder().apply {
                // Every outbound request carries the app's own UA (mirrors iOS APIClient.applyUserAgent): the
                // default `okhttp/x.y.z` is what reverse proxies and WAFs (openresty/Cloudflare rule sets)
                // refuse outright, which shows up as an SSE endpoint that "cannot connect" on such servers.
                header("User-Agent", USER_AGENT)
                komgaAuthHeaders(config, sessionToken).forEach { (name, value) -> header(name, value) }
                if (sessionToken.isNotEmpty()) removeHeader("Authorization")
            }.build()
            // A reply from an address this client no longer talks to (an endpoint switch happened
            // while the call was in flight) says nothing about the new address: it must not drive the
            // offline verdict or a failover, mirroring iOS `APIClient.targetsCurrentServer`.
            val targetsCurrent = targetsBaseUrl(request.url.toString(), baseUrl)
            // Network-layer failure instrumentation: IO exceptions and non-2xx responses go to AppLog (evidence available on the logs page / in shares).
            // The same two outcomes feed ServerReachability: a response of any status means the server
            // answered (reachable), an IOException means nothing answered (a step towards offline).
            val response = try {
                chain.proceed(request)
            } catch (e: IOException) {
                // A cancelled call (an image whose row scrolled away, a superseded request) proves nothing
                // about the server: counting those let fast scrolling flip the offline indicator on its own.
                if (!chain.call().isCanceled() && targetsCurrent) {
                    AppLog.e("HTTP", "${request.method} ${request.url} network error", e)
                    reachability?.recordFailure(reachabilitySession)
                }
                throw e
            }
            if (!response.isSuccessful) {
                AppLog.w("HTTP", "HTTP ${response.code} ${request.method} ${request.url}")
            }
            // Komga stamps every authenticated response with the session token it used (and with a
            // fresh one on login). Recording it here mirrors iOS `recordSessionTokenIfCurrent`: only
            // a response from the address this client talks to may write the session's token.
            if (sessionTokens != null && targetsCurrent) {
                response.header(SESSION_TOKEN_HEADER)
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { sessionTokens.putNow(sessionIdentity, it) }
            }
            if (targetsCurrent) reachability?.recordSuccess(reachabilitySession)
            response
        }
        .addInterceptor(
            HttpLoggingInterceptor().apply { level = HttpLoggingInterceptor.Level.BASIC },
        )
        // 401 → refresh the session token once and retry (iOS re-login actor). Temporary clients pass
        // no token store, so they never refresh and stay a pure credential probe.
        .apply {
            sessionTokens?.let { authenticator(KomgaSessionAuthenticator(config, it)) }
        }
        .build()

    /**
     * Derived client for the SSE long connection.
     *
     * The read timeout is a liveness watchdog here, not a data timeout. Both servers answer with an SSE
     * `:heartbeat` comment every 15 s, and that comment is a protocol comment: the SSE reader consumes it
     * and the app never sees it, so an app-level idle timer cannot tell "idle stream" from "dead socket".
     * With `readTimeout(0)` nothing ever fires: a socket killed silently by Wi-Fi power save, a NAT timeout
     * or a server restart stays half-open, the connection state stays `Connected` and the app receives
     * nothing — indefinitely, with no reconnect. A finite timeout turns that silence into a failure the
     * reconnect loop can act on; 45 s is three heartbeats of margin and stays inside the 60 s idle timeout
     * iOS gets from its URLSession request timeout.
     */
    private val sseHttpClient: OkHttpClient = okHttpClient.newBuilder()
        .readTimeout(SSE_READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .build()

    /** Build an authenticated SSE EventSource (endpoint supplied by the caller). */
    fun newEventSource(request: Request, listener: EventSourceListener): EventSource =
        EventSources.createFactory(sseHttpClient).newEventSource(request, listener)

    /**
     * A frame received on this client's live SSE socket is direct proof that the server is reachable.
     * Without this, later API failures could mark the app offline while that socket kept delivering.
     */
    fun recordReachable() {
        reachability?.recordSuccess(reachabilitySession)
    }

    private val retrofit: Retrofit = Retrofit.Builder()
        .baseUrl(config.normalizedBaseUrl + "/")
        .client(okHttpClient)
        .addConverterFactory(ScalarsConverterFactory.create())
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
        .build()

    val currentUser: CurrentUserApi by lazy { retrofit.create(CurrentUserApi::class.java) }
    val libraries: LibrariesApi by lazy { retrofit.create(LibrariesApi::class.java) }
    val series: SeriesApi by lazy { retrofit.create(SeriesApi::class.java) }
    val books: BooksApi by lazy { retrofit.create(BooksApi::class.java) }

    val apiKeys: APIKeysApi by lazy { retrofit.create(APIKeysApi::class.java) }

    val duplicatePages: DuplicatePagesApi by lazy { retrofit.create(DuplicatePagesApi::class.java) }
    val collections: CollectionsApi by lazy { retrofit.create(CollectionsApi::class.java) }
    val readlists: ReadlistsApi by lazy { retrofit.create(ReadlistsApi::class.java) }
    val referential: ReferentialMetadataApi by lazy { retrofit.create(ReferentialMetadataApi::class.java) }
    val announcements: AnnouncementsApi by lazy { retrofit.create(AnnouncementsApi::class.java) }
    val userSession: UserSessionApi by lazy { retrofit.create(UserSessionApi::class.java) }

    /** kmrs smart-lists (handwritten interface, not covered by the openapi spec; 404 on stock servers). */
    val smartLists: SmartListsApi by lazy { retrofit.create(SmartListsApi::class.java) }

    /** server/info capability probing + logout (handwritten interface). */
    val serverApi: ServerApi by lazy { retrofit.create(ServerApi::class.java) }

    /** metadata PATCH that has to be able to send explicit JSON nulls (handwritten interface). */
    val metadata: MetadataApi by lazy { retrofit.create(MetadataApi::class.java) }

    companion object {
        /** Default network timeout (seconds), adjustable on the settings page (AppSettingsStore.networkTimeoutSeconds). */
        const val DEFAULT_TIMEOUT_SECONDS = 30

        /** Identifying UA for every Komga request; shares the update client's name (see UpdateRepository). */
        const val USER_AGENT = "KMReader-Android"

        /** Read timeout of the SSE connection: see [sseHttpClient]. */
        const val SSE_READ_TIMEOUT_SECONDS = 45L

        /** Response header Komga uses for the session token (see [SessionTokenStore]). */
        const val SESSION_TOKEN_HEADER = "X-Auth-Token"
    }
}
