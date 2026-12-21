package com.kmworks.kmreader.core.mangatranslation.inference

import java.io.File
import java.security.MessageDigest

/** Why a downloaded model failed integrity verification; callers map it to a localized message. */
enum class ModelIntegrityError { SIZE_MISMATCH, CHECKSUM_MISMATCH }

/** Pure helpers for model download integrity, kept free of Android APIs so JVM tests can cover them. */
object ModelIntegrity {

    /** Lowercase hex sha256 of a byte array. */
    fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    /** Stream a model artifact through the digest instead of allocating a model-sized byte array. */
    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun verify(bytes: ByteArray, expectedSha256: String, expectedBytes: Long): ModelIntegrityError? {
        if (bytes.size.toLong() != expectedBytes) return ModelIntegrityError.SIZE_MISMATCH
        if (!sha256(bytes).equals(expectedSha256, ignoreCase = true)) {
            return ModelIntegrityError.CHECKSUM_MISMATCH
        }
        return null
    }

    /** Verify exact size first, then stream the full digest before a model can be marked ready. */
    fun verify(file: File, expectedSha256: String, expectedBytes: Long): ModelIntegrityError? {
        if (!file.isFile || file.length() != expectedBytes) return ModelIntegrityError.SIZE_MISMATCH
        if (!sha256(file).equals(expectedSha256, ignoreCase = true)) {
            return ModelIntegrityError.CHECKSUM_MISMATCH
        }
        return null
    }
}
