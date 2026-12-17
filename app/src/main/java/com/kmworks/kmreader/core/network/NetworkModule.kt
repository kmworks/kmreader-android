package com.kmworks.kmreader.core.network

import android.content.Context
import coil3.ImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.kmworks.kmreader.core.local.session.ActiveSession
import com.kmworks.kmreader.core.local.session.InstanceCapabilities
import com.kmworks.kmreader.core.settings.AppSettingsStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {

    @Provides
    @Singleton
    fun provideServerConfigStore(@ApplicationContext context: Context): ServerConfigStore =
        ServerConfigStore(context)

    @Provides
    @Singleton
    fun provideApplicationScope(): CoroutineScope =
        CoroutineScope(SupervisorJob() + Dispatchers.Default)
}

/** Current instance session: ApiClients is rebuilt when the configuration changes; image caches live in [com.kmworks.kmreader.core.data.ImageCacheStore]. */
@Singleton
class SessionManager @Inject constructor(
    @ApplicationContext context: Context,
    private val configStore: ServerConfigStore,
    appSettings: AppSettingsStore,
    reachability: ServerReachability,
    sessionTokens: SessionTokenStore,
    scope: CoroutineScope,
) {

    /**
     * The persisted active session, emitted only once its configuration has been read from disk.
     * Unlike [activeSession], a `SignedOut` emission here is a real signed-out state rather than
     * the startup placeholder, so screens can tell "still loading" from "no instance".
     */
    val persistedSession: Flow<ActiveSession> = configStore.activeSession.distinctUntilChanged()

    /**
     * The active instance, including On My Device. Consumers that only need to know who owns local
     * state must read this instead of inferring a session from [clients].
     */
    val activeSession: StateFlow<ActiveSession> = persistedSession
        .stateIn(scope, SharingStarted.Eagerly, ActiveSession.SignedOut)

    /** Capability switchboard for the active instance; recomputed only when the instance changes. */
    val capabilities: StateFlow<InstanceCapabilities> = activeSession
        .map(InstanceCapabilities::of)
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, InstanceCapabilities.of(ActiveSession.SignedOut))

    /**
     * Clients are rebuilt in step when the timeout setting (AppSettingsStore.networkTimeoutSeconds) changes.
     *
     * Both inputs are deduplicated by value: the underlying DataStore flows re-emit on *every* write to their
     * file (a theme toggle, an instance's `lastUsedAt`, an unrelated preference), and each re-emission used to
     * produce a new [ApiClients]. Nothing downstream can tell that apart from a real instance switch — the image
     * loaders were rebuilt and, worse, the SSE connection was torn down and re-dialed on every settings write,
     * which is why the stream never stayed up long enough to deliver anything.
     *
     * Local Mode is deliberately not a fake Komga configuration: it produces no client at all, clears the
     * host-scoped token, and therefore cannot accidentally reach the server that is still saved for later.
     */
    val clients: StateFlow<ApiClients?> = combine(
        configStore.activeSession.distinctUntilChanged(),
        appSettings.networkTimeoutSeconds.distinctUntilChanged(),
    ) { session, timeoutSeconds ->
        val active = (session as? ActiveSession.Komga)?.config
        // Session tokens are host scoped: bind the store to the session that is signing in. A token
        // captured by a late response from an address the app already left is dropped (putNow).
        sessionTokens.setActive(active?.sessionIdentity.orEmpty())
        // No server owns the app (On My Device / signed out): the saved server's last outage is not
        // this session's state, and its retired client's late failures must not leak in. activate()
        // clears `offline` and bumps the generation, so both of those are already handled.
        if (active == null) reachability.activate()
        active?.let { ApiClients(it, timeoutSeconds, reachability, sessionTokens) }
    }.stateIn(scope, SharingStarted.Eagerly, null)

    /**
     * Whether [session] is still the active generation. ApiClients identity is intentional: inputs
     * above are deduplicated by value, so every replacement represents a real session/configuration
     * change. Blocking Retrofit calls cannot always be cancelled; this rejects their late results.
     */
    fun isCurrent(session: ApiClients): Boolean = clients.value === session

    /**
     * The active instance as *content* must be read from it, as opposed to [activeSession], which is the
     * instance the UI must draw.
     *
     * They are separate flows for a reason, and they do not flip together: [activeSession] changes the
     * moment DataStore publishes the new configuration, while [clients] is rebuilt from that same write a
     * moment later — and leaving On My Device starts from no client at all. Every repository reads
     * `clients.value` when it is called and answers with *nothing* (empty list, null body) while that client
     * is missing, so a collector that reacts to the session and queries right away can publish the previous
     * instance's content or an empty screen and never be corrected, because nothing re-emits once the client
     * finally exists. The dashboard did exactly that on On My Device → server, until a pull-to-refresh.
     *
     * This flow publishes a server session only once its client exists, so "collect, then query" is safe.
     * Local Mode needs no client and is published at once; signed out is published as itself so a screen can
     * clear. Distinct by value: a client rebuilt for a settings change (the network timeout) keeps the same
     * session and is not a switch.
     */
    val contentSession: Flow<ActiveSession> = combine(
        activeSession,
        clients,
    ) { session, client ->
        when (session) {
            is ActiveSession.Local -> session
            // The client must belong to this exact configuration, not merely be non-null:
            // activeSession and clients subscribe to DataStore independently, so during an
            // instance switch the session can already be B while clients still holds A.
            is ActiveSession.Komga -> session.takeIf { client?.config == session.config }
            ActiveSession.SignedOut -> session
        }
    }.filterNotNull().distinctUntilChanged()

    /**
     * Waits until the active instance can serve content for a book of the given origin, returning
     * whether it is the matching kind ([forLocalBook] selects On My Device over a Komga server).
     *
     * Unlike waiting on [contentSession] alone this terminates when the persisted session is signed
     * out or belongs to the other instance kind: a reader restored for a local book while the app
     * switched to a server (or vice versa) used to stay in Loading forever. The startup `SignedOut`
     * placeholder of [contentSession] is ignored until [persistedSession] has read the stored
     * configuration, so a cold start into a saved server session still waits for its client.
     */
    suspend fun awaitContentSession(forLocalBook: Boolean): Boolean = combine(
        contentSession,
        persistedSession,
    ) { content, persisted ->
        when {
            !persisted.isSignedIn -> false
            (persisted is ActiveSession.Local) != forLocalBook -> false
            // Both flows subscribe to the same DataStore independently and may briefly disagree
            // while an instance switch is in progress: require the served content to be the
            // persisted instance before treating it as ready.
            content == persisted -> true
            else -> null
        }
    }.filterNotNull().first()

    /**
     * Dedicated loader for third-party covers (komf identify results, tracker remote covers): carries no
     * Komga credentials.
     * Some CDNs block okhttp's default UA (`okhttp/x.y.z`), so a regular UA is set explicitly here.
     */
    val externalImageLoader: ImageLoader =
        ImageLoader.Builder(context)
            .components {
                add(
                    OkHttpNetworkFetcherFactory(
                        callFactory = okhttp3.OkHttpClient.Builder()
                            .addInterceptor { chain ->
                                chain.proceed(
                                    chain.request().newBuilder()
                                        .header("User-Agent", "KMReader/1.0 (Android)")
                                        .build(),
                                )
                            }
                            .build(),
                    ),
                )
            }
            .build()
}
