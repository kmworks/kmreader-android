package com.kmworks.kmreader.core.network

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response

/**
 * Applies one address's custom headers and protects Komga credentials on every network request.
 *
 * This must be a network interceptor: application interceptors run once around the whole call, so
 * their headers would otherwise be copied into redirect follow-ups. Same-origin requests (and the
 * allowed HTTP to HTTPS upgrade) retain scoped headers. Any other origin keeps only standard safe
 * fields, which also strips custom secrets, session tokens, API keys, cookies, and old credentials
 * when an endpoint switch happens while a redirect is in flight.
 */
internal class CustomHeadersInterceptor(
    baseUrl: String,
    headers: List<CustomHttpHeader>,
) : Interceptor {
    private val origin = baseUrl.toHttpUrlOrNull()
    private val headers = CustomHttpHeader.normalized(headers)

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val builder = request.newBuilder()
        if (HttpOrigin.allowsScopedHeaders(origin, request.url)) {
            // Remove first so a retry cannot accumulate duplicate values; normalization rejects
            // app-owned authentication and protocol fields before they reach this point.
            headers.forEach { builder.removeHeader(it.name) }
            headers.forEach { builder.header(it.name, it.value) }
        } else {
            // Allowlisting also removes old secrets that are not present in the current endpoint's
            // configuration, including X-Auth-Token and X-API-Key on cross-origin redirects.
            request.headers.names().forEach { name ->
                if (name.lowercase() !in CROSS_ORIGIN_SAFE_HEADER_NAMES) builder.removeHeader(name)
            }
        }
        return chain.proceed(builder.build())
    }

    private companion object {
        /** Standard request fields that are safe to forward across origins (iOS redirect delegate). */
        val CROSS_ORIGIN_SAFE_HEADER_NAMES: Set<String> = setOf(
            "accept",
            "accept-encoding",
            "accept-language",
            "cache-control",
            "content-length",
            "content-type",
            "if-modified-since",
            "if-none-match",
            "if-range",
            "last-event-id",
            "pragma",
            "range",
            "user-agent",
        )
    }
}
