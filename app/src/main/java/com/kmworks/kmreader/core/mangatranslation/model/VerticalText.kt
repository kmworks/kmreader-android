package com.kmworks.kmreader.core.mangatranslation.model

/**
 * Vertical (tategaki) text preparation for the reader overlay, a Kotlin port of the iOS
 * `MangaVerticalTextCompositor` normalization. CoreText does the vertical glyph substitution on iOS;
 * Android has no equivalent, so the overlay draws glyph-by-glyph and needs the same canonical text.
 *
 * All functions are pure and JVM-testable: they decide what characters to draw, never how.
 */
object VerticalText {

    /** Multi-char tokens replaced before the single-character maps (longest first). */
    private val halfwidthTokens = listOf(
        "..." to "…",
        "--" to "—",
    )

    private val halfwidthPunctuation = mapOf(
        '!' to '！',
        '?' to '？',
        '~' to '〜',
    )

    /**
     * Vertical presentation forms: dashes/ellipsis have no upright glyph in the default font, so they
     * are swapped for the Unicode vertical forms; curly quotes map to the corner-style vertical forms.
     */
    private val verticalPresentationForms = mapOf(
        '—' to '︱', // em dash
        '―' to '︱', // horizontal bar
        '–' to '︲', // en dash
        '…' to '︙', // horizontal ellipsis
        '‥' to '︰', // two dot leader
        '～' to '〜',
        '∼' to '〜',
        '˜' to '〜',
        '⁓' to '〜',
        '〰' to '〜',
        '“' to '﹃',
        '”' to '﹄',
        '‘' to '﹁',
        '’' to '﹂',
    )

    /**
     * Full vertical punctuation map (ported from jedzqer's VerticalTextSymbolConverter). iOS gets these
     * glyph substitutions for free from CoreText's vert/vrt2 features; Android has no such automatic
     * vertical shaping, so EVERY bracket/punctuation must be mapped by hand or it renders sideways /
     * mis-positioned in a vertical bubble. This covers 、。！？ brackets and CJK book/quote marks.
     */
    private val verticalSymbols = mapOf(
        '，' to '︐', '。' to '︒', '、' to '︑', '：' to '︓', '；' to '︔',
        '！' to '︕', '？' to '︖',
        '（' to '︵', '）' to '︶', '(' to '︵', ')' to '︶',
        '［' to '︹', '］' to '︺', '[' to '︹', ']' to '︺',
        '｛' to '︷', '｝' to '︸', '{' to '︷', '}' to '︸',
        '〈' to '︿', '〉' to '﹀', '<' to '︿', '>' to '﹀',
        '《' to '︽', '》' to '︾',
        '「' to '﹁', '」' to '﹂',
        '『' to '﹃', '』' to '﹄',
        '【' to '︻', '】' to '︼', '〔' to '︹', '〕' to '︺',
        'ー' to '︱', '－' to '︱',
    )

    /** Consecutive CJK !/? pairs collapse into their precomposed one-cell form (text presentation). */
    private val oneCellPairs = listOf(
        "！？" to "⁉︎",
        "？！" to "⁈",
        "！！" to "‼︎",
        "？？" to "⁇",
    )
    private val emojiCapableMarks = mapOf(
        "‼" to "‼︎",
        "⁉" to "⁉︎",
        "‼️" to "‼︎", // VS16 emoji-style -> VS15 text-style
        "⁉️" to "⁉︎",
    )

    /**
     * Normalize model output into the canonical vertical string: full-width punctuation, vertical
     * presentation forms and one-cell !/? pairs. An apostrophe inside an ASCII word is left alone.
     */
    fun normalize(text: String): String {
        var t = text
        for ((token, full) in halfwidthTokens) t = t.replace(token, full)
        // Half-width -> full-width first so the one-cell pairs below see full-width ！？.
        val fullWidth = StringBuilder(t.length)
        for (ch in t) fullWidth.append(halfwidthPunctuation[ch] ?: ch)
        t = fullWidth.toString()
        // Collapse ！！/！？/？？/？！ into one cell BEFORE single-char mapping, or ！ would already be ︕.
        for ((pair, oneCell) in oneCellPairs) t = t.replace(pair, oneCell)
        val sb = StringBuilder(t.length)
        var previous: Char? = null
        for (ch in t) {
            val prev = previous
            if (ch == '’' && prev != null && prev.code < 128 && prev.isLetterOrDigit()) {
                sb.append(ch) // English apostrophe, not a vertical quote
            } else {
                val mapped = emojiCapableMarks[ch.toString()]?.singleOrNull()
                    ?: verticalPresentationForms[ch]
                    ?: verticalSymbols[ch]
                    ?: ch
                sb.append(mapped)
            }
            previous = ch
        }
        return sb.toString()
    }

    /**
     * Split normalized text into vertical columns of at most [maxPerColumn] characters. Columns are
     * returned in reading order (right-to-left when drawn); a column break never splits a surrogate
     * pair, so emoji / CJK extension characters stay intact.
     */
    fun columns(text: String, maxPerColumn: Int): List<String> {
        if (text.isEmpty() || maxPerColumn <= 0) return listOf(text)
        val cols = mutableListOf<String>()
        var current = StringBuilder()
        var count = 0
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val charCount = Character.charCount(cp)
            current.append(text, i, i + charCount)
            count++
            i += charCount
            if (count >= maxPerColumn) {
                cols.add(current.toString())
                current = StringBuilder()
                count = 0
            }
        }
        if (current.isNotEmpty()) cols.add(current.toString())
        return cols
    }

    /**
     * Largest font size (px) whose columns fit a bubble of [widthPx]x[heightPx], by binary search
     * (jedzqer findAutoVerticalTextSize) instead of a width-fraction estimate. Columns advance at
     * 1.5em like iOS; on a tall bubble we then shrink toward a single column so vertical text reads
     * as one continuous column rather than many short ones.
     */
    fun fittedFontSize(text: String, widthPx: Float, heightPx: Float): Float {
        if (widthPx <= 0f || heightPx <= 0f || text.isEmpty()) return 12f
        var low = 8f
        var high = maxOf(widthPx, heightPx, 8f)
        if (!fits(text, low, widthPx, heightPx)) return low
        var best = low
        while (high - low > 0.5f) {
            val mid = (low + high) / 2f
            if (fits(text, mid, widthPx, heightPx)) {
                best = mid
                low = mid
            } else {
                high = mid
            }
        }
        // Prefer a single column on tall bubbles (jedzqer SINGLE_COLUMN_SIZE_RATIO), if it still fits.
        if (heightPx >= widthPx * 2.5f) {
            val single = (best * 0.65f).coerceAtLeast(16f)
            val perColumn = maxOf(1, (heightPx / single).toInt())
            if (single < best && columns(text, perColumn).size == 1) return single
        }
        return best
    }

    private fun fits(text: String, size: Float, widthPx: Float, heightPx: Float): Boolean {
        val maxPerColumn = maxOf(1, (heightPx / size).toInt())
        val columnCount = columns(text, maxPerColumn).size
        val columnAdvance = size * 1.5f
        return columnCount * columnAdvance <= widthPx
    }
}
