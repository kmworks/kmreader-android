package com.kmworks.kmreader.core.local.storage

import android.content.Context
import android.os.StatFs
import com.kmworks.kmreader.core.local.session.LocalInstance
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Pure file-name rules for managed originals. Android's private directory accepts nearly any byte,
 * but the same catalog may later be shared, backed up or copied through a provider that does not:
 * keep one portable name so a restore never depends on a filename the current filesystem accepted.
 */
object LocalStorageNames {
    const val LOCAL_LIBRARY_DIR = "local-library"
    const val ORIGINALS_DIR = "originals"
    const val STAGING_DIR = "staging"
    const val DERIVED_DIR = "local-derived"

    private val illegal = charArrayOf('/', '\\', ':', '*', '?', '"', '<', '>', '|')
    private val reservedWindowsNames = setOf(
        "CON", "PRN", "AUX", "NUL",
        "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
        "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9",
    )

    /** Safe directory segment (library/book id). Never empty, never a path escape. */
    fun sanitizeSegment(value: String, fallback: String = "item"): String {
        val cleaned = buildString {
            value.forEach { ch ->
                when {
                    ch in illegal || ch.isISOControl() -> append('_')
                    else -> append(ch)
                }
            }
        }
            .trim(' ', '.')
            .take(96)
        return cleaned.ifBlank { fallback }
    }

    /**
     * Display name as a single portable filename. Preserve a short extension so the reader can
     * still see the format, but never let the name itself decide the parser.
     */
    fun sanitizeFileName(value: String, fallback: String = "book"): String {
        val leaf = value.substringAfterLast('/').substringAfterLast('\\')
        val dot = leaf.lastIndexOf('.')
        val rawStem = if (dot > 0) leaf.substring(0, dot) else leaf
        val rawExt = if (dot > 0) leaf.substring(dot + 1).take(16) else ""
        val stem = sanitizeStem(rawStem, fallback)
        val ext = rawExt
            .filter { it.isLetterOrDigit() }
            .lowercase()
        return if (ext.isNotEmpty()) "$stem.$ext" else stem
    }

    /** "title-2.cbz" for the second collision; keeps the extension at the end. */
    fun withConflictSuffix(fileName: String, index: Int): String {
        require(index > 1)
        val dot = fileName.lastIndexOf('.')
        return if (dot > 0) {
            "${fileName.substring(0, dot)}-$index${fileName.substring(dot)}"
        } else {
            "$fileName-$index"
        }
    }

    private fun sanitizeStem(stem: String, fallback: String): String {
        var cleaned = buildString {
            stem.forEach { ch ->
                when {
                    ch in illegal || ch.isISOControl() -> append('_')
                    else -> append(ch)
                }
            }
        }
            .trim(' ', '.')
            .take(100)
        if (cleaned.isEmpty()) cleaned = fallback
        if (cleaned.uppercase() in reservedWindowsNames) cleaned = "_$cleaned"
        return cleaned
    }
}

/**
 * The only owner of Local Mode paths. No caller may concatenate a path itself: managed originals,
 * derived content, staging and caches have different cleanup/backup rules, and mixing them is what
 * would let a cache wipe delete a user's book.
 */
@Singleton
class LocalStorageLayout @Inject constructor(
    @ApplicationContext context: Context,
) {
    val localLibraryRoot: File = File(context.filesDir, LocalStorageNames.LOCAL_LIBRARY_DIR)
    val originalsRoot: File = File(localLibraryRoot, LocalStorageNames.ORIGINALS_DIR)
    val stagingRoot: File = File(localLibraryRoot, LocalStorageNames.STAGING_DIR)

    /** Rebuildable content: never backed up, safe to delete, never owns an original. */
    val derivedRoot: File = File(context.noBackupFilesDir, LocalStorageNames.DERIVED_DIR)

    /** Coil cover/page cache for local content; excluded from both backup and catalog ownership. */
    val localCacheRoot: File = File(context.cacheDir, "local")

    fun managedBookDirectory(
        libraryId: String = LocalInstance.DEFAULT_LIBRARY_ID,
        bookId: String,
    ): File = File(
        File(originalsRoot, LocalStorageNames.sanitizeSegment(libraryId, "library")),
        LocalStorageNames.sanitizeSegment(bookId, "book"),
    )

    /**
     * Target for a managed original. One directory per book keeps the file identity independent of
     * its display name; a second name in the same directory is disambiguated rather than replacing
     * an existing file.
     */
    fun managedOriginalFile(
        bookId: String,
        displayName: String,
        libraryId: String = LocalInstance.DEFAULT_LIBRARY_ID,
    ): File {
        val directory = managedBookDirectory(libraryId, bookId)
        directory.mkdirs()
        val baseName = LocalStorageNames.sanitizeFileName(displayName)
        var candidate = File(directory, baseName)
        var suffix = 2
        while (candidate.exists() && suffix < 1_000) {
            candidate = File(directory, LocalStorageNames.withConflictSuffix(baseName, suffix))
            suffix++
        }
        requireContained(originalsRoot, candidate)
        return candidate
    }

    /** Free bytes on the volume that holds managed originals (the import pre-flight check). */
    fun availableBytes(): Long {
        originalsRoot.mkdirs()
        return runCatching { StatFs(originalsRoot.path).availableBytes }.getOrDefault(Long.MAX_VALUE)
    }

    fun newStagingToken(): String = UUID.randomUUID().toString()

    fun stagingDirectory(token: String): File {
        val directory = File(stagingRoot, LocalStorageNames.sanitizeSegment(token, "staging"))
        requireContained(stagingRoot, directory)
        return directory
    }

    fun createStagingDirectory(token: String): File =
        stagingDirectory(token).apply { mkdirs() }

    /**
     * Remove staging left by another process. The current process token is kept because its import
     * may still be finishing; every other directory is orphaned by definition.
     */
    fun clearStagingExcept(currentToken: String): Int {
        val keep = stagingDirectory(currentToken).name
        val children = stagingRoot.listFiles().orEmpty()
        var removed = 0
        for (child in children) {
            if (child.name == keep) continue
            if (child.deleteRecursively()) removed++
        }
        return removed
    }

    fun derivedBookDirectory(bookId: String): File {
        val directory = File(derivedRoot, LocalStorageNames.sanitizeSegment(bookId, "book"))
        requireContained(derivedRoot, directory)
        return directory
    }

    fun derivedDirectory(bookId: String, kind: String): File {
        val directory = File(derivedBookDirectory(bookId), LocalStorageNames.sanitizeSegment(kind, "content"))
        requireContained(derivedRoot, directory)
        return directory
    }

    /**
     * Read-through copy of a linked document whose provider cannot be opened for random access.
     * Rebuildable by definition: it lives under the derived root, so clearing derived content only
     * costs one re-read and never the user's file.
     */
    fun materializedDirectory(bookId: String): File = derivedDirectory(bookId, MATERIALIZED_DIR)

    fun isManagedOriginal(file: File): Boolean = isContained(originalsRoot, file)

    fun isDerived(file: File): Boolean = isContained(derivedRoot, file)

    fun relativeOriginalPath(file: File): String? {
        if (!isManagedOriginal(file)) return null
        return file.relativeTo(originalsRoot).invariantSeparatorsPath
    }

    /** Resolve a catalog `displayPath` back to a managed file, rejecting path escapes. */
    fun originalFileFromRelativePath(relativePath: String): File? {
        if (relativePath.isBlank()) return null
        val file = File(originalsRoot, relativePath)
        return file.takeIf { isManagedOriginal(it) }
    }

    private fun isContained(root: File, file: File): Boolean {
        val rootPath = runCatching { root.canonicalFile }.getOrElse { return false }
        val filePath = runCatching { file.canonicalFile }.getOrElse { return false }
        return filePath == rootPath || filePath.path.startsWith(rootPath.path + File.separator)
    }

    private fun requireContained(root: File, file: File) {
        require(isContained(root, file)) {
            "Local path escapes its storage root: ${file.path}"
        }
    }

    private companion object {
        /** Derived sub-directory holding read-through copies of non-seekable linked documents. */
        const val MATERIALIZED_DIR = "materialized"
    }
}
