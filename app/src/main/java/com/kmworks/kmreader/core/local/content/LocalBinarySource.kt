package com.kmworks.kmreader.core.local.content

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.kmworks.kmreader.core.local.LocalIds
import com.kmworks.kmreader.core.local.db.LocalBookFileEntity
import com.kmworks.kmreader.core.local.db.LocalSourceKind
import com.kmworks.kmreader.core.local.storage.LocalStorageLayout
import com.kmworks.kmreader.core.logging.AppLog
import com.kmworks.kmreader.core.pdf.PdfDocumentHolder
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The bytes of one local book, wherever they live.
 *
 * A managed book is a private file the app copied in; a linked book is a document the user kept in
 * place (SAF). Everything above this interface — archive pages, PDF rendering, EPUB resources —
 * therefore asks for a source, not for a `File`, and the difference between the two never leaks
 * into a reader.
 *
 * Linked documents are read in place when the provider allows it. A provider that can only hand out
 * a pipe (a cloud file that is not downloaded, a proxy provider) still has to be readable: then —
 * and only then — a full copy is materialized under the rebuildable derived directory, keyed by
 * [identity]. That copy is never an original: it can be deleted at any time and the book stays.
 */
interface LocalBinarySource {
    val bookId: String
    val displayName: String
    val sizeBytes: Long

    /**
     * Identity of the bytes: the file path/size/mtime for a managed book, the document URI plus the
     * same triple for a linked one. Derived artifacts (pages, covers, materialized copies) are keyed
     * by it, so replacing a file at the same path invalidates them instead of serving stale content.
     */
    val identity: String

    /** Fresh stream over the whole file; null when the source cannot be opened right now. */
    fun openStream(): InputStream?

    /**
     * A real file for APIs that need random access (`ZipFile`, `PdfRenderer`).
     *
     * A managed book answers with its own file; a linked document materializes a derived copy when
     * the provider cannot be opened directly, and returns that copy on every later call.
     */
    suspend fun randomAccessFile(): File?

    /** `PdfRenderer` handle, preferring the provider's own descriptor over a materialized copy. */
    suspend fun openPdf(): PdfDocumentHolder?
}

/** A private file the importer copied into the managed tree. */
private class ManagedLocalSource(
    private val file: File,
    override val bookId: String,
    override val displayName: String,
    private val recordedModifiedMs: Long,
) : LocalBinarySource {

    override val sizeBytes: Long get() = file.length()

    override val identity: String
        get() = "managed:${file.path}:${file.length()}:${file.lastModified().takeIf { it > 0 } ?: recordedModifiedMs}"

    override fun openStream(): InputStream? = runCatching { FileInputStream(file) }.getOrNull()

    override suspend fun randomAccessFile(): File? = file.takeIf { it.isFile && it.length() > 0 }

    override suspend fun openPdf(): PdfDocumentHolder? = withContext(Dispatchers.IO) {
        runCatching { PdfDocumentHolder(file) }.getOrNull()
    }
}

/**
 * A document read in place through SAF.
 *
 * The persisted tree grant is what makes this work after a restart; when it is gone (permission
 * revoked, folder removed) every call returns null and the catalog keeps its rows, so a revoked
 * grant can never be mistaken for "the user deleted these books".
 */
private class LinkedLocalSource(
    private val context: Context,
    private val uri: Uri,
    private val layout: LocalStorageLayout,
    private val materializeMutex: Mutex,
    override val bookId: String,
    override val displayName: String,
    override val sizeBytes: Long,
    private val recordedModifiedMs: Long,
) : LocalBinarySource {

    override val identity: String
        get() = "linked:$uri:$sizeBytes:$recordedModifiedMs"

    override fun openStream(): InputStream? = runCatching {
        context.contentResolver.openInputStream(uri)
    }.getOrElse { error ->
        AppLog.w(TAG, "open $uri failed: ${error.message}")
        null
    }

    override suspend fun randomAccessFile(): File? = withContext(Dispatchers.IO) {
        materializeMutex.withLock {
            val directory = layout.materializedDirectory(bookId)
            val target = File(directory, LocalIds.shortHash(identity) + extensionOf(displayName))
            if (target.isFile && target.length() == sizeBytes && sizeBytes > 0) return@withLock target
            // A previous identity of the same book must not linger: the copy is rebuildable, so it
            // is simply replaced rather than kept alongside.
            directory.listFiles()?.forEach { stale -> if (stale.name != target.name) stale.delete() }
            directory.mkdirs()
            val part = File(directory, target.name + ".part")
            val copied = runCatching {
                val input = openStream() ?: return@withLock null
                input.use { source ->
                    part.outputStream().use { output -> source.copyTo(output) }
                }
                if (!part.renameTo(target)) {
                    part.copyTo(target, overwrite = true)
                    part.delete()
                }
                target.takeIf { it.isFile && it.length() > 0 }
            }.getOrElse { error ->
                AppLog.w(TAG, "materialize $uri failed: ${error.message}")
                part.delete()
                null
            }
            copied
        }
    }

    override suspend fun openPdf(): PdfDocumentHolder? = withContext(Dispatchers.IO) {
        val descriptor = runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")
        }.getOrNull()
        if (descriptor != null) {
            // A pipe descriptor makes PdfRenderer throw; the descriptor must be closed in that case
            // or the import leaks one FD per attempt.
            val holder = runCatching { PdfDocumentHolder.open(descriptor) }
                .getOrElse { error ->
                    runCatching { descriptor.close() }
                    AppLog.w(TAG, "pdf descriptor of $uri unusable: ${error.message}")
                    null
                }
            if (holder != null) return@withContext holder
        }
        randomAccessFile()?.let { file -> runCatching { PdfDocumentHolder(file) }.getOrNull() }
    }

    private fun extensionOf(name: String): String {
        val extension = name.substringAfterLast('.', "").lowercase()
        return if (extension.isEmpty() || extension.any { !it.isLetterOrDigit() }) "" else ".$extension"
    }

    private companion object {
        const val TAG = "LocalSource"
    }
}

/**
 * Maps a catalog file row to the source its kind implies.
 *
 * The resolver is the only place that knows a linked book is addressed by its document URI: the
 * rest of Local Mode keeps speaking the same rows whether a book was copied in or linked in place.
 */
@Singleton
class LocalSourceResolver @Inject constructor(
    @ApplicationContext private val context: Context,
    private val layout: LocalStorageLayout,
) {

    private val materializeMutexes = java.util.concurrent.ConcurrentHashMap<String, Mutex>()

    fun resolve(file: LocalBookFileEntity): LocalBinarySource? = when (file.sourceKind) {
        LocalSourceKind.MANAGED -> {
            val original = file.displayPath
                ?.let(layout::originalFileFromRelativePath)
                ?.takeIf { it.isFile && it.length() > 0 }
            original?.let {
                ManagedLocalSource(
                    file = it,
                    bookId = file.bookId,
                    displayName = file.displayName,
                    recordedModifiedMs = file.lastModifiedMs,
                )
            }
        }

        LocalSourceKind.LINKED -> {
            val uri = file.locationKey.takeIf { it.isNotBlank() }?.let(Uri::parse)
            uri?.let {
                LinkedLocalSource(
                    context = context,
                    uri = it,
                    layout = layout,
                    materializeMutex = materializeMutexes.getOrPut(file.bookId) { Mutex() },
                    bookId = file.bookId,
                    displayName = file.displayName,
                    sizeBytes = file.sizeBytes,
                    recordedModifiedMs = file.lastModifiedMs,
                )
            }
        }

        else -> null
    }
}
