package com.kmworks.kmreader.core.epub

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Contract for the injected dark-mode light-background repin (the "pin the page background, not
 * the text" half of the EPUB dark theme). The page JS only runs inside the WebView, so these tests
 * pin the shape of the script returned by [EpubJs.injectScript]: one computed-style pass, a
 * dedicated background helper, thresholds shared with the image classifier, and no inversion of
 * the container (its text is already light — inverting would produce dark-on-dark).
 */
class EpubDarkBackgroundRewriteTest {

    private val darkScript = EpubJs.injectScript(
        EpubThemeConfig(background = "#000000", foreground = "#E0E0E0", darkTheme = true),
    )

    @Test
    fun `all dark rewrites go through the single computed-style pass`() {
        assertTrue(darkScript.contains("function applyDarkRewrites(c)"))
        assertTrue(darkScript.contains("rewriteDarkTextColor(el, cs, c)"))
        assertTrue(darkScript.contains("rewriteDarkBackgroundColor(el, cs, c)"))
        // One definition + four entry points (repaginate, scrolled finish, stylesReady,
        // applyTheme): a caller that bypasses the wrapper would break this count.
        assertEquals(5, Regex("applyDarkRewrites\\(").findAll(darkScript).count())
        assertFalse(darkScript.contains("rewriteDarkText(S.c)"))
    }

    @Test
    fun `background helper repins only declared neutral light backgrounds`() {
        val body = functionBody("rewriteDarkBackgroundColor")
        assertTrue(body.contains("cs.backgroundColor"))
        assertTrue(body.contains("if (a < 0.9) return"))
        assertTrue(body.contains("mx - mn > ${EpubJs.DARK_BG_SATURATION_THRESHOLD}"))
        assertTrue(body.contains("luma <= ${EpubJs.DARK_BG_LUMA_THRESHOLD}"))
        assertTrue(body.contains("el.style.setProperty('background-color', c.bg, 'important')"))
        // Text colour belongs to the other helper; this one only touches background-color.
        assertFalse(body.contains("setProperty('color'"))
    }

    @Test
    fun `no container inversion and coloured chips keep their colour`() {
        val body = functionBody("rewriteDarkBackgroundColor")
        assertFalse(body.contains("filter:invert"))
        assertTrue(darkScript.contains("if (mx - mn > ${EpubJs.DARK_BG_SATURATION_THRESHOLD}) colored++"))
        assertTrue(
            darkScript.contains("img.km-mono-img,img.km-inline-img{filter:invert(1) hue-rotate(180deg)}"),
        )
    }

    @Test
    fun `theme config reaches the page script`() {
        assertTrue(darkScript.contains("bg:'#000000'"))
        assertTrue(darkScript.contains("fg:'#E0E0E0'"))
        assertTrue(darkScript.contains("darkTheme:true"))
        val light = EpubJs.injectScript(
            EpubThemeConfig(background = "#FFFFFF", foreground = "#000000", darkTheme = false),
        )
        assertTrue(light.contains("bg:'#FFFFFF'"))
        assertTrue(light.contains("darkTheme:false"))
    }

    /** Extract a JS function declaration by brace matching, so the assertions inspect real code. */
    private fun functionBody(name: String): String {
        val start = darkScript.indexOf("function $name(")
        assertTrue("missing function $name", start >= 0)
        val open = darkScript.indexOf('{', start)
        var depth = 0
        for (i in open until darkScript.length) {
            when (darkScript[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return darkScript.substring(start, i + 1)
                }
            }
        }
        error("unterminated function $name")
    }
}
