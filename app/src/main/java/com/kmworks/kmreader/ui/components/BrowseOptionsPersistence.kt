package com.kmworks.kmreader.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import com.kmworks.kmreader.core.data.ImageLoaderEntryPoint
import com.kmworks.kmreader.data.BrowseOptions
import com.kmworks.kmreader.data.BrowseOptionsScope
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.delay

/**
 * Restores and remembers one panel's sort and conditions (mirrors iOS `@AppStorage` browse options).
 *
 * Only the screens that own a standing catalogue choice call this. The search tab, dashboard section
 * details and the library page a metadata chip pushed stay transient on purpose: their conditions
 * describe a query or a jump, and must not become the next visit's default.
 *
 * [options] is the view model's panel state, [onOptionsChange] the same setter the panel itself uses,
 * so a restored value goes through the very same re-query path as a manual choice.
 */
@Composable
fun PersistentBrowseOptions(
    scope: BrowseOptionsScope,
    options: BrowseOptions,
    onOptionsChange: (BrowseOptions) -> Unit,
) {
    val context = LocalContext.current
    val store = remember(context) {
        EntryPointAccessors.fromApplication(
            context.applicationContext,
            ImageLoaderEntryPoint::class.java,
        ).browseOptionsStore()
    }
    // Long-lived collectors must read the current composition values, not the ones captured when
    // they were launched (the same rule as a pointer-input gesture).
    val latestOptions = rememberUpdatedState(options)
    /** Last value this screen wrote, so its own store emission never looks like an external change. */
    val written = remember(scope) { mutableStateOf<BrowseOptions?>(null) }
    /** Last value the store reported; an options change away from it is a user edit worth saving. */
    val restored = remember(scope) { mutableStateOf(options) }

    LaunchedEffect(scope, store) {
        // Warm snapshot seeds the first frame; the cold flow is the authority and also re-emits on a
        // server switch, so each instance gets its own options back.
        val warm = store.cached(scope)
        restored.value = warm
        if (warm != latestOptions.value) onOptionsChange(warm)
        store.options(scope).collect { saved ->
            restored.value = saved
            if (saved != written.value && saved != latestOptions.value) onOptionsChange(saved)
        }
    }

    if (options != restored.value) {
        LaunchedEffect(scope, store, options) {
            // A view model's load may still be publishing its own state while the restore lands; wait
            // for that brief race instead of writing a default back over the saved choice.
            delay(WRITE_SETTLE_MS)
            val current = latestOptions.value
            // Also require the value to still be the one that started this effect: a restore landing
            // during the settle window is not a user edit and must not be written back.
            if (current == options && current != restored.value) {
                written.value = current
                store.save(scope, current)
            }
        }
    }
}

private const val WRITE_SETTLE_MS = 150L
