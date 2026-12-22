package com.kmworks.kmreader.core.auth

import android.content.Context
import android.widget.Toast
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.kmworks.kmreader.R
import dagger.hilt.android.qualifiers.ApplicationContext
import java.lang.ref.WeakReference
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/** The device-authentication contract the protected-server gate depends on (faked in JVM tests). */
interface DeviceAuthenticator {
    /** True while a recent successful authentication still covers protected access. */
    val hasProtectedAccess: Boolean

    /** Whether this device can authenticate its owner at all (biometric or lock-screen credential). */
    fun canAuthenticate(): Boolean

    /**
     * Authenticate the device owner, showing the system prompt over the current foreground activity.
     * Returns false when the user cancels, authentication is unavailable, or no activity is attached.
     */
    suspend fun authenticate(reason: String): Boolean

    /** Revoke the cached access (backgrounding with background-lock on, logout). */
    fun clearProtectedAccess()
}

/**
 * Time-boxed memory of a successful device authentication (mirrors the iOS
 * `LocalDeviceAuthenticationService.protectedAccessCacheDuration` of 5 minutes): repeated gates
 * inside the window do not re-prompt, and an expired window requires the system prompt again.
 */
class ProtectedAccessCache(
    private val durationMs: Long = DEFAULT_DURATION_MS,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    @Volatile
    private var expiresAt: Long = 0L

    val hasAccess: Boolean get() = expiresAt > clock()

    fun grant() {
        expiresAt = clock() + durationMs
    }

    fun clear() {
        expiresAt = 0L
    }

    companion object {
        const val DEFAULT_DURATION_MS = 5 * 60 * 1000L
    }
}

/**
 * Android counterpart of the iOS `LocalDeviceAuthenticationService`: BiometricPrompt with the
 * lock-screen credential as an allowed fallback, plus the 5-minute protected-access cache.
 *
 * The prompt needs a FragmentActivity, which a singleton does not own: MainActivity attaches itself
 * while resumed. Without an attached activity there is no way to show the system UI, so
 * authentication answers false rather than silently granting access (fail closed).
 */
@Singleton
class DeviceAuthenticationService @Inject constructor(
    @ApplicationContext private val context: Context,
) : DeviceAuthenticator {

    private val cache = ProtectedAccessCache()

    private val hostActivity = MutableStateFlow<WeakReference<FragmentActivity>?>(null)

    /** Set by MainActivity while resumed; the prompt is shown on top of this activity. */
    fun attach(activity: FragmentActivity) {
        hostActivity.value = WeakReference(activity)
    }

    fun detach(activity: FragmentActivity) {
        if (hostActivity.value?.get() === activity) hostActivity.value = null
    }

    /**
     * The foreground activity, waiting briefly for the first attach on a cold launch: the gate is
     * created with the activity's view models, before onResume, and failing the prompt there would
     * log the user out of a protected server on every cold start.
     */
    private suspend fun awaitHost(): FragmentActivity? {
        hostActivity.value?.get()?.let { return it }
        return withTimeoutOrNull(HOST_TIMEOUT_MS) {
            hostActivity.mapNotNull { it?.get() }.first()
        }
    }

    override val hasProtectedAccess: Boolean get() = cache.hasAccess

    override fun canAuthenticate(): Boolean =
        BiometricManager.from(context).canAuthenticate(AUTHENTICATORS) == BiometricManager.BIOMETRIC_SUCCESS

    override suspend fun authenticate(reason: String): Boolean {
        if (hasProtectedAccess) return true
        val activity = awaitHost() ?: return false
        val authenticated = showPrompt(activity, reason)
        if (authenticated) cache.grant()
        return authenticated
    }

    override fun clearProtectedAccess() {
        cache.clear()
    }

    private suspend fun showPrompt(activity: FragmentActivity, reason: String): Boolean =
        suspendCancellableCoroutine { continuation ->
            val promptInfo = BiometricPrompt.PromptInfo.Builder()
                .setTitle(context.getString(R.string.protected_auth_prompt_title))
                .setSubtitle(reason)
                .setAllowedAuthenticators(AUTHENTICATORS)
                .setConfirmationRequired(false)
                .build()
            val prompt = BiometricPrompt(
                activity,
                ContextCompat.getMainExecutor(context),
                object : BiometricPrompt.AuthenticationCallback() {
                    private fun resume(result: Boolean) {
                        if (continuation.isActive) continuation.resumeWith(Result.success(result))
                    }

                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        resume(true)
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                        when (errorCode) {
                            // A deliberate dismissal is not an error worth surfacing (mirrors the
                            // iOS treatment of userCancel/appCancel/systemCancel).
                            BiometricPrompt.ERROR_USER_CANCELED,
                            BiometricPrompt.ERROR_NEGATIVE_BUTTON,
                            BiometricPrompt.ERROR_CANCELED,
                            -> Unit
                            BiometricPrompt.ERROR_LOCKOUT,
                            BiometricPrompt.ERROR_LOCKOUT_PERMANENT,
                            BiometricPrompt.ERROR_NO_BIOMETRICS,
                            BiometricPrompt.ERROR_NO_DEVICE_CREDENTIAL,
                            BiometricPrompt.ERROR_HW_NOT_PRESENT,
                            BiometricPrompt.ERROR_HW_UNAVAILABLE,
                            -> Toast.makeText(
                                context,
                                R.string.protected_auth_unavailable,
                                Toast.LENGTH_SHORT,
                            ).show()
                            else -> Toast.makeText(
                                context,
                                R.string.protected_auth_failed,
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                        resume(false)
                    }

                    // onAuthenticationFailed is one rejected attempt inside the still-open prompt:
                    // the system UI already explains it, and the user may retry right there.
                },
            )
            continuation.invokeOnCancellation { prompt.cancelAuthentication() }
            activity.runOnUiThread {
                if (continuation.isActive) {
                    runCatching { prompt.authenticate(promptInfo) }
                        .onFailure { if (continuation.isActive) continuation.resumeWith(Result.success(false)) }
                }
            }
        }

    private companion object {
        // Mirrors iOS .deviceOwnerAuthentication: any class-2 biometric OR the lock-screen PIN /
        // pattern / password. A negative button must NOT be set with DEVICE_CREDENTIAL allowed.
        const val AUTHENTICATORS = BiometricManager.Authenticators.BIOMETRIC_WEAK or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL

        /** How long authentication waits for the foreground activity before failing closed. */
        const val HOST_TIMEOUT_MS = 10_000L
    }
}
