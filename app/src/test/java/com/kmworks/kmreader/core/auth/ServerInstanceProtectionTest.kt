package com.kmworks.kmreader.core.auth

import com.kmworks.kmreader.core.network.ServerConfig
import com.kmworks.kmreader.core.network.ServerInstance
import kotlinx.serialization.json.Json
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Persistence semantics of the per-instance protected flag. */
class ServerInstanceProtectionTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `rows written before the flag existed decode as unprotected`() {
        val decoded = json.decodeFromString<List<ServerInstance>>(
            """[{"baseUrl":"https://komga.example.com","username":"alice","password":"pw"}]""",
        ).first()
        assertFalse(decoded.protected)
    }

    @Test
    fun `the flag survives a json round trip`() {
        val original = ServerInstance(baseUrl = "https://komga.example.com", username = "alice", protected = true)
        val decoded = json.decodeFromString<ServerInstance>(json.encodeToString(ServerInstance.serializer(), original))
        assertTrue(decoded.protected)
    }

    @Test
    fun `re-login keeps the protection of the existing instance`() {
        val existing = ServerInstance(
            id = "id-1",
            baseUrl = "https://komga.example.com",
            username = "alice",
            protected = true,
        )
        val relogged = ServerInstance.fromConfig(
            ServerConfig(baseUrl = "https://komga.example.com", username = "alice", password = "new"),
            existingId = existing.id,
            protected = existing.protected,
        )
        assertTrue(relogged.protected)
    }
}
