package com.kmworks.kmreader.core.network

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response

/**
 * Applies one address's custom headers on every network request, including redirect follow-ups.
 *
 * This must be a network interceptor: application interceptors run once around the whole call, so
 * headers they add would otherwise be copied by OkHttp into a cross-host redirect. Re-evaluating
 * every follow-up keeps same-host redirects working and strips the configured names on a new host.
 */
internal class CustomHeadersInterceptor(
    baseUrl: String,
    headers: List<CustomHttpHeader>,
) : Interceptor {
    private val host = baseUrl.toHttpUrlOrNull()?.host
    private val headers = CustomHttpHeader.normalized(headers)

    override fun intercept(chain: Interceptor.Chain): Response {
        if (headers.isEmpty()) return chain.proceed(chain.request())
        val request = chain.request()
        val builder = request.newBuilder()
        // Remove first so a redirect cannot carry a stale value, and a duplicate cannot accumulate.
        headers.forEach { builder.removeHeader(it.name) }
        if (request.url.host.equals(host, ignoreCase = true)) {
            // Normalization has already rejected app-owned auth and protocol fields.
            headers.forEach { builder.header(it.name, it.value) }
        }
        return chain.proceed(builder.build())
    }
}
