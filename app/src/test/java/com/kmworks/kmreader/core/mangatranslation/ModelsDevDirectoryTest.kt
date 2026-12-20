package com.kmworks.kmreader.core.mangatranslation

import com.kmworks.kmreader.core.mangatranslation.network.ModelsDevDirectory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ModelsDevDirectoryTest {
    private val directory = """
        {
          "moonshot": {
            "api": "https://api.moonshot.cn/v1",
            "models": {
              "kimi-k3": {
                "reasoning": true,
                "reasoning_options": [
                  {"type": "effort", "values": ["low", "high", "max"]}
                ]
              }
            }
          },
          "openai": {
            "api": "https://api.openai.com/v1",
            "models": {
              "shared-model": {"reasoning": true},
              "plain": {"reasoning": false}
            }
          },
          "mirror": {
            "api": "https://mirror.example/v1",
            "models": {
              "shared-model": {"reasoning": false}
            }
          }
        }
    """.trimIndent()

    @Test
    fun `reads reasoning and named efforts for the exact api host`() {
        val capability = ModelsDevDirectory.parse(
            directory, "https://api.moonshot.cn/v1/responses", "kimi-k3",
        )
        assertEquals(true, capability?.reasoning)
        assertEquals(listOf("low", "high", "max"), capability?.efforts)
    }

    @Test
    fun `exact host wins over duplicate model ids and ambiguous fallback returns null`() {
        assertEquals(
            false,
            ModelsDevDirectory.parse(directory, "https://mirror.example/v1", "shared-model")?.reasoning,
        )
        assertNull(ModelsDevDirectory.parse(directory, "https://unknown.example/v1", "shared-model"))
        assertEquals(
            false,
            ModelsDevDirectory.parse(directory, "https://unknown.example/v1", "plain")?.reasoning,
        )
    }
}
