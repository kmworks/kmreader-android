package com.kmworks.kmreader.core.data

import com.kmworks.kmreader.core.logging.AppLog
import com.kmworks.kmreader.core.network.awaitRawResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import retrofit2.Call

/**
 * Execute a Retrofit [Call] on IO and report whether the server accepted it.
 * For action endpoints whose success carries no body (DELETE/POST returning 204 or an empty body),
 * where [awaitBody] cannot distinguish "no content" from "failed".
 */
internal suspend fun Call<*>.awaitSuccess(): Boolean =
    awaitRemoteWrite() is RemoteWriteResult.Accepted

/**
 * Same bodyless call, but keeps *why* it failed. Progress writes are queued locally, and a permanent
 * rejection (409, a bad locator) must not be retried forever while a dropped connection must be.
 */
internal suspend fun Call<*>.awaitRemoteWrite(): RemoteWriteResult = withContext(Dispatchers.IO) {
    try {
        val response = execute()
        if (response.isSuccessful) {
            RemoteWriteResult.Accepted
        } else {
            AppLog.w("API", "HTTP ${response.code()} ${request().method} ${request().url}")
            RemoteWriteResult.Rejected(response.code())
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AppLog.e("API", "${request().method} ${request().url}", e)
        RemoteWriteResult.Unavailable
    }
}

/**
 * Bodyless-action counterpart of [awaitBodyOrThrow]. Batch operations need the actual HTTP/network
 * failure so their outcome can retain the failed id and surface the first error; a Boolean would
 * collapse every cause into the same retry state.
 */
internal suspend fun Call<*>.awaitSuccessOrThrow() {
    val response = try {
        // Unlike blocking execute(), this bridge cancels the actual Retrofit Call when the batch is cancelled.
        awaitRawResponse()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AppLog.e("API", "${request().method} ${request().url}", e)
        throw e
    }
    if (!response.isSuccessful) {
        AppLog.w("API", "HTTP ${response.code()} ${request().method} ${request().url}")
        throw retrofit2.HttpException(response)
    }
}

/** Execute a Retrofit [Call] cooperatively and return the body, or null on HTTP/decode/network error. */
internal suspend fun <T> Call<T>.awaitBody(): T? {
    return try {
        val response = awaitRawResponse()
        if (response.isSuccessful) {
            response.body()
        } else {
            AppLog.w("API", "HTTP ${response.code()} ${request().method} ${request().url}")
            null
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // Decode errors (server omits a field the generated DTO marks required)
        // and network errors both degrade to null, never crash the caller.
        AppLog.e("API", "${request().method} ${request().url}", e)
        null
    }
}

/**
 * Execute a Retrofit [Call] cooperatively and return the body, but RETHROW network/decode failures and
 * throw [retrofit2.HttpException] on non-2xx. For read paths whose caller keeps cached content
 * and must distinguish "server answered empty" from "server unreachable" — [awaitBody] cannot,
 * and treating a failure as an empty page would blank the screen and overwrite the cache.
 */
internal suspend fun <T> Call<T>.awaitBodyOrThrow(): T? {
    val response = try {
        awaitRawResponse()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AppLog.e("API", "${request().method} ${request().url}", e)
        throw e
    }
    return if (response.isSuccessful) {
        response.body()
    } else {
        AppLog.w("API", "HTTP ${response.code()} ${request().method} ${request().url}")
        throw retrofit2.HttpException(response)
    }
}

/**
 * Execute a Retrofit [Call] on IO keeping the failure: `success(null)` means the server answered
 * without a body (a missing neighbour), `failure` means the lookup itself failed (offline).
 */
internal suspend fun <T> Call<T>.awaitBodyResult(): Result<T?> = withContext(Dispatchers.IO) {
    try {
        val response = execute()
        if (response.isSuccessful) {
            Result.success(response.body())
        } else {
            AppLog.w("API", "HTTP ${response.code()} ${request().method} ${request().url}")
            Result.success(null)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AppLog.e("API", "${request().method} ${request().url}", e)
        Result.failure(e)
    }
}
