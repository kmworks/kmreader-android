package com.kmworks.kmreader

import android.app.Application
import android.content.Context
import androidx.work.Configuration
import androidx.work.WorkManager
import com.kmworks.kmreader.core.data.ImageLoaderEntryPoint
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.HiltAndroidApp
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

@HiltAndroidApp
class KMReaderApp : Application(), Configuration.Provider {

    // Both DownloadWorker and LocalImportWorker are plain CoroutineWorkers that resolve their
    // dependencies through a Hilt entry point, so the default configuration (no custom factory) is enough.
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().build()

    override fun attachBaseContext(base: Context?) {
        super.attachBaseContext(base)
        // Initialize WorkManager before any ContentProvider runs: LogInitProvider builds Hilt
        // singletons during its onCreate (which runs before Application.onCreate), and their
        // dependency graph reaches WorkManager.getInstance (e.g. DownloadRepository.downloads).
        // Without this, that startup-order gap threw "WorkManager is not initialized properly" and
        // the SSE log hook was never installed. The androidx.startup initializer skips an
        // already-initialized instance, so this does not double-initialize.
        WorkManager.initialize(this, workManagerConfiguration)
    }

    override fun onCreate() {
        super.onCreate()
        // Start the browse-options snapshot at application startup: a page opening right after a cold
        // start must read its saved sort/conditions synchronously for the very first frame.
        EntryPointAccessors.fromApplication(this, ImageLoaderEntryPoint::class.java).browseOptionsStore()
        // The removed native PDF reader used to keep whole-book copies under filesDir/pdf. Nothing
        // reads that directory any more (downloaded PDFs live in the download store, which the
        // Offline screen owns), so drop it once at startup instead of leaving the space behind.
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            runCatching { File(filesDir, "pdf").deleteRecursively() }
        }
    }
}
