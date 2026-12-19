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
        val sb = StringBuilder(t.length)
        var previous: Char? = null
        for (ch in t) {
            val prev = previous
            if (ch == '’' && prev != null && prev.code < 128 && (prev.isLetterOrDigit())) {
                sb.append(ch) // English apostrophe, not a vertical quote
            } else {
                val mapped = halfwidthPunctuation[ch]
                    ?: emojiCapableMarks[ch.toString()]?.singleOrNull()
                    ?: verticalPresentationForms[ch]
                    ?: ch
                sb.append(mapped)
            }
            previous = ch
        }
        var result = sb.toString()
        for ((pair, oneCell) in oneCellPairs) result = result.replace(pair, oneCell)
        return result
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
     * Largest font size (px) whose columns fit a bubble of [widthPx]x[heightPx]. Columns advance at
     * 1.5em like iOS; the estimate is conservative and the draw pass may scale down further.
     */
    fun fittedFontSize(text: String, widthPx: Float, heightPx: Float): Float {
        if (widthPx <= 0f || heightPx <= 0f || text.isEmpty()) return 12f
        var size = minOf(17f, maxOf(12f, widthPx * 0.55f))
        repeat(5) {
            if (fits(text, size, widthPx, heightPx)) return size
            val next = maxOf(8f, size * 0.85f)
            if (next == size) return size
            size = next
        }
        return size
    }

    private fun fits(text: String, size: Float, widthPx: Float, heightPx: Float): Boolean {
        val maxPerColumn = maxOf(1, (heightPx / size).toInt())
        val columnCount = columns(text, maxPerColumn).size
        val columnAdvance = size * 1.5f
        return columnCount * columnAdvance <= widthPx
    }
}
