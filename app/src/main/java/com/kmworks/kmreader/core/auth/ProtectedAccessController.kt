package com.kmworks.kmreader.core.auth

import android.content.Context
import com.kmworks.kmreader.R
import com.kmworks.kmreader.core.local.session.ActiveSession
import com.kmworks.kmreader.core.network.ServerConfigStore
import com.kmworks.kmreader.core.network.SessionManager
import com.kmworks.kmreader.core.network.SessionTokenStore
import com.kmworks.kmreader.core.settings.AppSettingsStore
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Whether the current instance may render, as decided by [ProtectedAccessController]
 * (mirrors the iOS ProtectedAccessGate states one-to-one).
 */
sealed interface ProtectedAccessGate {
    /** Deciding, or authenticating, before the instance may render. */
    data class Checking(val instanceKey: String?) : ProtectedAccessGate

    data class Unlocked(val instanceKey: String) : ProtectedAccessGate

    /**
     * A protected server left in the background; it stays mounted under the cover.
     * [promptsOnReturn] asks for authentication once on the next return.
     */
    data class Locked(val instanceKey: String, val promptsOnReturn: Boolean) : ProtectedAccessGate

    data class Unlocking(val instanceKey: String) : ProtectedAccessGate

    /** Leaving for another instance; the instance key is unstable until it ends. */
    data object Switching : ProtectedAccessGate
}

/** Pure gate predicate, usable from composition with a collected gate value. */
fun ProtectedAccessGate.canRender(instanceKey: String): Boolean = when (this) {
    is ProtectedAccessGate.Unlocked -> this.instanceKey == instanceKey
    is ProtectedAccessGate.Locked -> this.instanceKey == instanceKey
    is ProtectedAccessGate.Unlocking -> this.instanceKey == instanceKey
    is ProtectedAccessGate.Checking, ProtectedAccessGate.Switching -> false
}

/** True when a cover must hide the mounted instance (locked / unlocking / switching). */
val ProtectedAccessGate.isCoverPresented: Boolean
    get() = when (this) {
        is ProtectedAccessGate.Locked, is ProtectedAccessGate.Unlocking, ProtectedAccessGate.Switching -> true
        is ProtectedAccessGate.Checking, is ProtectedAccessGate.Unlocked -> false
    }

/**
 * The instance identity the gate speaks in. On My Device is the empty key and never protected
 * (mirrors iOS, where the local instance id is empty and unlocks immediately); a Komga session is
 * named by its cache namespace, which is stable across endpoint failovers of the same instance.
 */
val ActiveSession.protectedGateKey: String?
    get() = when (this) {
        is ActiveSession.Komga -> config.cacheNamespace
        is ActiveSession.Local -> ""
        ActiveSession.SignedOut -> null
    }

/**
 * Single owner of the protected-server access gate (Android counterpart of the iOS
 * ProtectedAccessController). It decides whether the current instance may render, runs device
 * authentication, and locks protected servers when the app is backgrounded and leaves them for a
 * safe instance. Work runs in jobs owned here, so view updates never cancel it.
 */
@Singleton
class ProtectedAccessController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val configStore: ServerConfigStore,
    private val appSettings: AppSettingsStore,
    private val deviceAuth: DeviceAuthenticator,
    private val sessionTokens: SessionTokenStore,
    private val sessionManager: SessionManager,
    private val scope: CoroutineScope,
) {
    private val _gate = MutableStateFlow<ProtectedAccessGate>(ProtectedAccessGate.Checking(null))
    val gate: StateFlow<ProtectedAccessGate> = _gate.asStateFlow()

    /**
     * Synchronous copy of the active instance's protection flag (the role the iOS `Current.protected`
     * plays). Re-read from the instance rows on every activation, so an edit made in the server
     * editor is picked up even though the instance key itself does not change.
     */
    private val currentProtected = MutableStateFlow(false)

    private var evaluation: Job? = null

    // Eagerly cached settings: the background/foreground trips must act synchronously, because a
    // DataStore read suspended here would race the very return trip it is supposed to guard.
    private val lockInBackground = appSettings.lockProtectedServersInBackground
        .stateIn(scope, SharingStarted.Eagerly, false)
    private val leaveAutomatically = appSettings.leaveProtectedServerAutomatically
        .stateIn(scope, SharingStarted.Eagerly, false)

    /** True while the current instance is rendered and protected (the flag the cover/FLAG_SECURE read). */
    val isProtectedServerActive: StateFlow<Boolean> = currentProtected

    init {
        // Cold launch, login, switch and logout all arrive here; the target's protection is
        // evaluated once its session is stable. The iOS hook is instanceDidChange(to:).
        scope.launch {
            configStore.activeSession.distinctUntilChanged().collect { session ->
                instanceDidChange(session)
            }
        }
    }

    fun canRender(instanceKey: String): Boolean = _gate.value.canRender(instanceKey)

    /** True when a cover must hide the mounted instance (locked / unlocking / switching). */
    val isCoverPresented: Boolean get() = _gate.value.isCoverPresented

    /**
     * True while the app switcher snapshot must not show the current server
     * (iOS masksAppSwitcherSnapshot): drives FLAG_SECURE on the activity window.
     */
    val maskSnapshots: StateFlow<Boolean> = combine(
        gate,
        currentProtected,
        appSettings.lockProtectedServersInBackground,
    ) { state, protected, lock ->
        lock && protected && state is ProtectedAccessGate.Unlocked
    }.stateIn(scope, SharingStarted.Eagerly, false)

    private fun instanceDidChange(session: ActiveSession) {
        if (_gate.value == ProtectedAccessGate.Switching) return
        val key = session.protectedGateKey
        if (key == null) {
            cancelEvaluation()
            currentProtected.value = false
            _gate.value = ProtectedAccessGate.Checking(null)
            return
        }
        if (canRender(key) || _gate.value == ProtectedAccessGate.Checking(key)) return

        cancelEvaluation()
        _gate.value = ProtectedAccessGate.Checking(key)
        evaluation = scope.launch {
            unlock(session, allowsLeaving = true)
        }
    }

    /** Resolves the gate for [session]. The job ends with the gate unlocked, left, or logged out. */
    private suspend fun unlock(session: ActiveSession, allowsLeaving: Boolean): Boolean {
        val key = session.protectedGateKey ?: return false
        if (!isCurrent(key)) return false
        // On My Device is never protected.
        if (session !is ActiveSession.Komga) {
            currentProtected.value = false
            _gate.value = ProtectedAccessGate.Unlocked(key)
            return true
        }

        val protected = isProtected(session)
        if (!isCurrent(key)) return false
        currentProtected.value = protected

        if (protected) {
            // A cold launch (or a switch arriving without fresh authentication) leaves the
            // protected server instead of prompting for it, exactly like iOS.
            if (allowsLeaving && lockInBackground.value && !deviceAuth.hasProtectedAccess) {
                beginLeave()
                return false
            }
            val authenticated = deviceAuth.authenticate(
                context.getString(R.string.protected_auth_unlock_reason),
            )
            if (!isCurrent(key)) return false
            if (!authenticated) {
                logout()
                return false
            }
        }
        _gate.value = ProtectedAccessGate.Unlocked(key)
        return true
    }

    /** The app came back to the foreground (wired next to RootViewModel.onForeground in AppRoot). */
    fun onForeground() {
        when (val state = _gate.value) {
            is ProtectedAccessGate.Locked -> {
                if (leaveAutomatically.value) {
                    leaveLockedServer()
                } else if (state.promptsOnReturn) {
                    // Prompt once: the system authentication UI itself reactivates the app.
                    unlockLockedServer()
                }
                return
            }
            // An evaluation cancelled by backgrounding starts over like a cold launch.
            is ProtectedAccessGate.Checking -> {
                if (state.instanceKey == null) {
                    scope.launch { instanceDidChange(configStore.activeSession.first()) }
                }
                return
            }
            else -> Unit
        }

        scope.launch {
            val session = configStore.activeSession.first()
            val key = session.protectedGateKey ?: return@launch
            if (_gate.value != ProtectedAccessGate.Unlocked(key)) return@launch
            // Protection can change in the server editor without changing the instance key, and the
            // 5-minute authentication window can expire while the app sits open (iOS requiresReauthentication).
            val protected = session is ActiveSession.Komga && isProtected(session)
            currentProtected.value = protected
            if (protected && !deviceAuth.hasProtectedAccess) {
                cancelEvaluation()
                _gate.value = ProtectedAccessGate.Checking(key)
                evaluation = scope.launch { unlock(session, allowsLeaving = false) }
            }
        }
    }

    /** The app went to the background (iOS sceneDidEnterBackground). */
    fun onBackground() {
        if (!lockInBackground.value) return

        deviceAuth.clearProtectedAccess()
        scope.launch { appSettings.setShowProtectedServers(false) }

        when (val state = _gate.value) {
            is ProtectedAccessGate.Unlocked -> if (currentProtected.value) {
                // The reader stays open: readers save their own progress on backgrounding.
                _gate.value = ProtectedAccessGate.Locked(state.instanceKey, promptsOnReturn = true)
            }
            is ProtectedAccessGate.Locked, is ProtectedAccessGate.Unlocking -> {
                cancelEvaluation()
                val key = when (state) {
                    is ProtectedAccessGate.Locked -> state.instanceKey
                    is ProtectedAccessGate.Unlocking -> state.instanceKey
                    else -> return
                }
                _gate.value = ProtectedAccessGate.Locked(key, promptsOnReturn = true)
            }
            is ProtectedAccessGate.Checking -> {
                cancelEvaluation()
                _gate.value = ProtectedAccessGate.Checking(null)
            }
            else -> Unit
        }
    }

    /** User tapped "Unlock" on the cover (or the return trip prompts once). */
    fun unlockLockedServer() {
        val state = _gate.value as? ProtectedAccessGate.Locked ?: return
        _gate.value = ProtectedAccessGate.Unlocking(state.instanceKey)
        evaluation = scope.launch {
            val authenticated = deviceAuth.authenticate(
                context.getString(R.string.protected_auth_unlock_reason),
            )
            if (!isCurrent(state.instanceKey) ||
                _gate.value != ProtectedAccessGate.Unlocking(state.instanceKey)
            ) {
                return@launch
            }
            if (!authenticated) {
                _gate.value = ProtectedAccessGate.Locked(state.instanceKey, promptsOnReturn = false)
                return@launch
            }
            _gate.value = ProtectedAccessGate.Unlocked(state.instanceKey)
        }
    }

    /** User tapped "Leave" on the cover, or automatic leaving is configured. */
    fun leaveLockedServer() {
        if (_gate.value !is ProtectedAccessGate.Locked) return
        beginLeave()
    }

    private fun beginLeave() {
        _gate.value = ProtectedAccessGate.Switching
        evaluation = scope.launch {
            // Automatic leaving switches to the chosen non-protected server, or to On My Device;
            // any failure lands in the local library, and logs out only when that fails too
            // (iOS InstanceLifecycleCoordinator.leaveProtectedServer).
            runCatching {
                if (leaveAutomatically.value) {
                    val targetId = appSettings.protectedServerLeaveInstanceId.first()
                    val target = configStore.instances.first().firstOrNull {
                        it.id == targetId && targetId.isNotBlank() && !it.protected
                    }
                    if (target != null) {
                        configStore.save(target.toConfig())
                        configStore.touchInstance(target.toConfig())
                    } else {
                        configStore.activateLocal()
                    }
                } else {
                    logout()
                }
            }.onFailure { logout() }
            deviceAuth.clearProtectedAccess()
            currentProtected.value = false
            _gate.value = ProtectedAccessGate.Checking(null)
            // The session collector ignores emissions while Switching; drive the new stable
            // session ourselves (a no-op key change still needs its gate resolved).
            instanceDidChange(configStore.activeSession.first())
        }
    }

    /** Explicit logout (RootViewModel.logout): hide protected servers and revoke cached access. */
    fun onExplicitLogout() {
        deviceAuth.clearProtectedAccess()
        scope.launch { appSettings.setShowProtectedServers(false) }
    }

    /** Re-read the active instance's flag after the server editor changed it (key stays the same). */
    fun refreshProtectionFlag() {
        scope.launch {
            val session = configStore.activeSession.first() as? ActiveSession.Komga ?: run {
                currentProtected.value = false
                return@launch
            }
            currentProtected.value = isProtected(session)
        }
    }

    private suspend fun isProtected(session: ActiveSession.Komga): Boolean {
        val config = session.config
        return configStore.instances.first().any {
            it.protected && it.username == config.username && it.containsUrl(config.normalizedBaseUrl)
        }
    }

    private suspend fun isCurrent(key: String): Boolean =
        currentCoroutineContext().isActive && configStore.activeSession.first().protectedGateKey == key

    private fun cancelEvaluation() {
        evaluation?.cancel()
        evaluation = null
    }

    /**
     * Logout on authentication failure (mirrors the iOS logout(clearCurrent: true)): the saved
     * instance rows stay, but the active session, its token and the protected-server visibility
     * are cleared. SSE stops on its own when the client flow goes null.
     */
    private fun logout() {
        val clients = sessionManager.clients.value
        val identity = clients?.config?.sessionIdentity.orEmpty()
        sessionTokens.setActive("")
        scope.launch(Dispatchers.IO) {
            runCatching { clients?.serverApi?.logout()?.execute() }
        }
        scope.launch {
            if (identity.isNotEmpty()) sessionTokens.clear(identity)
            appSettings.setShowProtectedServers(false)
            deviceAuth.clearProtectedAccess()
            configStore.clearActiveSession()
        }
    }
}
