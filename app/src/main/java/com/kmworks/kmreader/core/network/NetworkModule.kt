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
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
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
    configStore: ServerConfigStore,
    appSettings: AppSettingsStore,
    reachability: ServerReachability,
    sessionTokens: SessionTokenStore,
    scope: CoroutineScope,
) {

    /**
     * The active instance, including On My Device. Consumers that only need to know who owns local
     * state must read this instead of inferring a session from [clients].
     */
    val activeSession: StateFlow<ActiveSession> = configStore.activeSession
        .distinctUntilChanged()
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
