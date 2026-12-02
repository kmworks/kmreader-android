package com.kmworks.kmreader.core.epub

import java.nio.charset.StandardCharsets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** XHTML extraction, chapter ordering inputs and memoization of the cached EPUB search service. */
class EpubSearchServiceTest {
    private val chapter = EpubChapter(index = 3, href = "OEBPS/ch3.xhtml", title = "Chapter Three")

    @Test
    fun `search extracts visible body text across inline elements`() {
        val service = EpubSearchService { _ ->
            """<html><head><title>needle</title></head><body><p>Hello <strong>needle</strong> world</p></body></html>"""
                .toByteArray()
        }

        val result = service.search(chapter, "NEEDLE").single()
        assertEquals(3, result.chapterIndex)
        assertEquals("Chapter Three", result.chapterTitle)
        assertEquals("needle", result.match)
        assertEquals("Hello ", result.before)
        assertEquals(" world", result.after)
    }

    @Test
    fun `non-content elements are excluded`() {
        val service = EpubSearchService { _ ->
            """<html><body><script>needle</script><style>needle</style><template>needle</template><ruby>base<rt>needle</rt></ruby><p hidden>needle</p><p>needle</p></body></html>"""
                .toByteArray()
        }

        assertEquals(1, service.search(chapter, "needle").size)
    }

    @Test
    fun `extracted chapter text is reused by later queries`() {
        var reads = 0
        val service = EpubSearchService { _ ->
            reads += 1
            "<html><body>alpha beta gamma</body></html>".toByteArray()
        }

        assertEquals(1, service.search(chapter, "alpha").size)
        assertEquals(1, service.search(chapter, "beta").size)
        assertEquals(1, reads)
    }

    @Test
    fun `UTF16 chapter bytes are decoded`() {
        val data = "hello 世界".toByteArray(StandardCharsets.UTF_16)
        assertEquals("hello 世界", decodeEpubSearchText(data))
    }

    @Test
    fun `search failure is visible to the caller`() {
        val service = EpubSearchService { _ -> null }
        val error = runCatching { service.search(chapter, "needle") }.exceptionOrNull()
        assertTrue(error is java.io.IOException)
    }
}
