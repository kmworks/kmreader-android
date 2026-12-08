package com.kmworks.kmreader.core.data

import com.kmworks.kmreader.core.network.ApiClients
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.converter.scalars.ScalarsConverterFactory

/**
 * Shared factory for generated/handwritten API services outside ApiClients (core/network is read-only).
 * Reuses services within one session, but never across ApiClients instances: a rebuilt client can carry
 * different credentials at the same URL, and a cached Retrofit service keeps its original OkHttpClient.
 */
internal object LocalApiFactory {

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        isLenient = true
    }

    private val lock = Any()
    private var owner: ApiClients? = null
    private val services = mutableMapOf<Class<*>, Any>()

    @Suppress("UNCHECKED_CAST")
    fun <T : Any> create(clients: ApiClients, service: Class<T>): T = synchronized(lock) {
        // Identity is deliberate: SessionManager deduplicates its inputs by value, so a new ApiClients
        // means a real configuration/timeout change even when the base URL stayed the same.
        if (owner !== clients) {
            services.clear()
            owner = clients
        }
        services.getOrPut(service) {
            Retrofit.Builder()
                .baseUrl(clients.baseUrl + "/")
                .client(clients.okHttpClient)
                .addConverterFactory(ScalarsConverterFactory.create())
                .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
                .build()
                .create(service)
        } as T
    }
}
