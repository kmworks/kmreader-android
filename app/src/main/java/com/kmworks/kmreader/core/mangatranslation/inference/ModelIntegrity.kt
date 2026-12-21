package com.kmworks.kmreader.core.mangatranslation.inference

import java.security.MessageDigest

/** Why a downloaded model failed integrity verification; callers map it to a localized message. */
enum class ModelIntegrityError { SIZE_MISMATCH, CHECKSUM_MISMATCH }

/** Pure helpers for model download integrity, kept free of Android APIs so JVM tests can cover them. */
object ModelIntegrity {

    /** Lowercase hex sha256 of a byte array. */
    fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    /**
     * Verify a downloaded model before it is ever loaded. Returns null when valid, or the mismatch
     * kind. Both hash and size are checked: a truncated download can occasionally match a prefix but
     * never the full digest, and the size check fails fast.
     */
    fun verify(bytes: ByteArray, expectedSha256: String, expectedBytes: Long): ModelIntegrityError? {
        if (bytes.size.toLong() != expectedBytes) {
            return ModelIntegrityError.SIZE_MISMATCH
        }
        val actual = sha256(bytes)
        if (!actual.equals(expectedSha256, ignoreCase = true)) {
            return ModelIntegrityError.CHECKSUM_MISMATCH
        }
        return null
    }
}
