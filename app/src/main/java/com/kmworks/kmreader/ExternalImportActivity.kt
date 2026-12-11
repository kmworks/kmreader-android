package com.kmworks.kmreader

import android.app.AlertDialog
import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.kmworks.kmreader.core.local.importer.LocalImportManager
import com.kmworks.kmreader.core.local.importer.LocalImportRequest
import com.kmworks.kmreader.core.local.session.ActiveSession
import com.kmworks.kmreader.core.network.SessionManager
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.launch

/**
 * "Open with KMReader" / share-sheet entry point: the file goes into On My Device.
 *
 * A book opened from another app is a local book, never an upload: KMReader has no write API, so the
 * only thing it can honestly do with the file is copy it into the managed shelf. That is surprising
 * while a server session is active — the user is looking at a remote library — so in that case the
 * import is confirmed first, and the dialog says exactly what happens (the server is not touched).
 *
 * The activity is a thin door: it collects the URIs, asks, queues, and finishes. Copying happens in
 * a WorkManager job ([LocalImportManager]), so it survives this activity and the process.
 */
@AndroidEntryPoint
class ExternalImportActivity : ComponentActivity() {

    @Inject
    lateinit var imports: LocalImportManager

    @Inject
    lateinit var sessionManager: SessionManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A re-created activity (rotation while the confirmation is up) asks again; a re-created
        // activity after the import was queued would ask a question that is already answered.
        if (savedInstanceState != null) {
            finish()
            return
        }
        handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        val uris = sharedUris(intent)
        if (uris.isEmpty()) {
            toast(R.string.local_import_open_failed)
            finish()
            return
        }
        // On My Device and signed-out sessions are already local, so the destination is not a
        // surprise there. A server session is: confirm before the file becomes a local book.
        if (sessionManager.activeSession.value is ActiveSession.Komga) {
            AlertDialog.Builder(this)
                .setTitle(R.string.local_import_confirm_title)
                .setMessage(R.string.local_import_confirm_body)
                .setPositiveButton(R.string.local_import_confirm_action) { _, _ -> enqueue(uris) }
                .setNegativeButton(R.string.common_cancel) { _, _ -> finish() }
                .setOnCancelListener { finish() }
                .show()
        } else {
            enqueue(uris)
        }
    }

    private fun enqueue(uris: List<Uri>) {
        lifecycleScope.launch {
            val result = runCatching { imports.enqueueAll(uris) }.getOrDefault(LocalImportRequest())
            toast(
                when {
                    result.queued > 0 -> R.string.local_import_queued
                    result.duplicates > 0 -> R.string.local_import_duplicate
                    else -> R.string.local_import_unsupported
                },
            )
            finish()
        }
    }

    private fun toast(message: Int) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    /** The documents of a share/open intent, in the order the sender listed them. */
    private fun sharedUris(intent: Intent?): List<Uri> {
        intent ?: return emptyList()
        val raw = when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(intent.streamUri())
            Intent.ACTION_SEND_MULTIPLE -> intent.streamUris()
            else -> listOfNotNull(intent.data)
        }
        // A sender that hands over something KMReader cannot open would only reach a failure toast;
        // schemes other than content/file are links, not books, and are dropped here.
        return raw
            .filter { it.scheme == ContentResolver.SCHEME_CONTENT || it.scheme == ContentResolver.SCHEME_FILE }
            .distinctBy { it.toString() }
    }

    @Suppress("DEPRECATION")
    private fun Intent.streamUri(): Uri? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            getParcelableExtra(Intent.EXTRA_STREAM)
        }

    @Suppress("DEPRECATION")
    private fun Intent.streamUris(): List<Uri> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
        } else {
            getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
        }
}
