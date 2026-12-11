package com.kmworks.kmreader.core.local.importer

import java.io.IOException

/**
 * How much room an import may take before it starts, and what a full disk means halfway through.
 *
 * A managed import copies the whole source into staging before it validates anything, so a device
 * with less free space than the file would fail *after* writing hundreds of megabytes — and then
 * WorkManager would retry the same hopeless copy. Checking first turns that into one clear failure,
 * and catching `ENOSPC` keeps a mid-copy full disk from being retried as a transient I/O error.
 */
object LocalStorageBudget {

    /** Derived artifacts (cover, first pages) and filesystem slack on top of the copied bytes. */
    private const val MIN_HEADROOM_BYTES = 16L * 1024 * 1024

    /** A provider that cannot report a size still needs a floor to start from. */
    private const val UNKNOWN_SOURCE_MIN_BYTES = 64L * 1024 * 1024

    /** Bytes the import of a source of [sourceSizeBytes] should have available. */
    fun requiredBytes(sourceSizeBytes: Long?): Long =
        sourceSizeBytes?.takeIf { it > 0 }
            ?.let { size -> size + maxOf(MIN_HEADROOM_BYTES, size / 10) }
            ?: UNKNOWN_SOURCE_MIN_BYTES

    fun hasRoom(sourceSizeBytes: Long?, availableBytes: Long): Boolean =
        availableBytes >= requiredBytes(sourceSizeBytes)

    /** True for `ENOSPC` anywhere in the cause chain, the only I/O error retrying cannot fix. */
    fun isOutOfSpace(error: Throwable): Boolean {
        var current: Throwable? = error
        while (current != null) {
            val message = current.message.orEmpty()
            if (current is IOException &&
                (message.contains("ENOSPC", ignoreCase = true) || message.contains("No space left", ignoreCase = true))
            ) {
                return true
            }
            current = current.cause
        }
        return false
    }
}
