package com.kmworks.kmreader.core.network

import okhttp3.HttpUrl

/** Origin boundary for server-scoped custom headers and Komga credentials (mirrors iOS `HTTPOrigin`). */
internal object HttpOrigin {
    /**
     * Allow the same scheme/host/effective port, plus an HTTP to HTTPS upgrade on the same host and
     * default ports. Downgrades and port changes never receive server-scoped secrets.
     */
    fun allowsScopedHeaders(origin: HttpUrl?, target: HttpUrl?): Boolean {
        if (origin == null || target == null || origin.host != target.host) return false
        if (origin.scheme == target.scheme) return origin.port == target.port
        return origin.scheme == "http" && target.scheme == "https" &&
            origin.port == 80 && target.port == 443
    }
}
