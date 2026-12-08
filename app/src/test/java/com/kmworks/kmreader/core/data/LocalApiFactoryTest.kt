package com.kmworks.kmreader.core.data

import com.kmworks.kmreader.core.network.ApiClients
import com.kmworks.kmreader.core.network.ServerConfig
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * Retrofit services capture the OkHttpClient that created them. The cache must therefore follow
 * the whole session, not just its URL: another account at the same host is a different session.
 */
class LocalApiFactoryTest {

    private interface TestApi

    @Test
    fun `one session reuses its service`() {
        val clients = clients("https://reuse.example.com")

        val first = LocalApiFactory.create(clients, TestApi::class.java)
        val second = LocalApiFactory.create(clients, TestApi::class.java)

        assertSame(first, second)
    }

    @Test
    fun `switching accounts at the same url rebuilds the service`() {
        val accountA = clients("https://accounts.example.com", username = "alice")
        val accountB = clients("https://accounts.example.com", username = "bob")

        val first = LocalApiFactory.create(accountA, TestApi::class.java)
        val second = LocalApiFactory.create(accountB, TestApi::class.java)

        assertNotSame(first, second)
    }

    @Test
    fun `changing credentials at the same url rebuilds the service`() {
        val oldCredentials = clients("https://credentials.example.com", password = "old")
        val newCredentials = clients("https://credentials.example.com", password = "new")

        val first = LocalApiFactory.create(oldCredentials, TestApi::class.java)
        val second = LocalApiFactory.create(newCredentials, TestApi::class.java)

        assertNotSame(first, second)
    }

    private fun clients(
        url: String,
        username: String = "reader",
        password: String = "secret",
    ) = ApiClients(
        ServerConfig(
            baseUrl = url,
            username = username,
            password = password,
        ),
    )
}
