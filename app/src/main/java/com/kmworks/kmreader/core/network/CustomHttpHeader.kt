package com.kmworks.kmreader.core.network

import java.util.UUID
import kotlinx.serialization.Serializable

/**
 * One user-configured HTTP header for a single server address (mirrors iOS `CustomHTTPHeader`).
 *
 * Values are secrets, for example a Cloudflare Access service token. They are masked by the UI,
 * redacted here, and must stay out of logs and any future settings export.
 */
@Serializable
data class CustomHttpHeader(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val value: String = "",
) {
    val trimmedName: String get() = name.trim()

    val isReserved: Boolean get() = trimmedName.lowercase() in reservedNames

    /** RFC 9110 token characters; OkHttp rejects anything else as a malformed field name. */
    val hasValidName: Boolean
        get() = trimmedName.isNotEmpty() && trimmedName.all { it in TOKEN_CHARACTERS }

    /** Reject every control character so pasted input cannot fail or be mangled inside OkHttp. */
    val hasValidValue: Boolean
        get() = value.isNotBlank() && value.none { it.isISOControl() }

    val isUsable: Boolean get() = hasValidName && !isReserved && hasValidValue

    override fun toString(): String = "CustomHttpHeader(id=$id, name=$name, value=<redacted>)"

    companion object {
        /** Headers owned by KMReader, Komga authentication, or OkHttp itself. */
        val reservedNames: Set<String> = setOf(
            "accept",
            "authorization",
            "content-length",
            "content-type",
            "cookie",
            "host",
            "last-event-id",
            "user-agent",
            "x-api-key",
            "x-auth-token",
            "x-komga-email",
            "x-komga-password",
        )

        private const val TOKEN_CHARACTERS =
            "!#$%&'*+-.^_`|~0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz"

        /** Trimmed usable headers with case-insensitive duplicates removed; the first one wins. */
        fun normalized(headers: List<CustomHttpHeader>): List<CustomHttpHeader> {
            val seen = HashSet<String>()
            val result = ArrayList<CustomHttpHeader>(headers.size)
            for (header in headers) {
                if (!header.isUsable || !seen.add(header.trimmedName.lowercase())) continue
                result += header.copy(name = header.trimmedName, value = header.value.trim())
            }
            return result
        }
    }
}
