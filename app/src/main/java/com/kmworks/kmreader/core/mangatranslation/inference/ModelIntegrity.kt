package com.kmworks.kmreader.core.mangatranslation.inference

import java.security.MessageDigest

/** Pure helpers for model download integrity, kept free of Android APIs so JVM tests can cover them. */
object ModelIntegrity {

    /** Lowercase hex sha256 of a byte array. */
    fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    /**
     * Verify a downloaded model before it is ever loaded. Returns a readable error or null when valid.
     * Both hash and size are checked: a truncated download can occasionally match a prefix but never
     * the full digest, and the size check fails fast.
     */
    fun verify(bytes: ByteArray, expectedSha256: String, expectedBytes: Long): String? {
        if (bytes.size.toLong() != expectedBytes) {
            return "模型大小不匹配：期望 $expectedBytes 字节，实际 ${bytes.size} 字节"
        }
        val actual = sha256(bytes)
        if (!actual.equals(expectedSha256, ignoreCase = true)) {
            return "模型校验失败：sha256 不匹配"
        }
        return null
    }
}
