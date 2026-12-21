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
        '，' to '︐', ',' to '︐', '。' to '︒', '.' to '︒', '、' to '︑',
        '：' to '︓', ':' to '︓', '；' to '︔', ';' to '︔',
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
    fun normalize(text: String): String = normalizePrepared(prepareForBreak(text))

    /** Map glyphs after [prepareForBreak] has resolved context-sensitive punctuation exactly once. */
    private fun normalizePrepared(t: String): String {
        val sb = StringBuilder(t.length)
        for (ch in t) {
            if (ch == '’') {
                sb.append(ch) // prepareForBreak preserved this apostrophe inside an ASCII word
            } else {
                val mapped = emojiCapableMarks[ch.toString()]?.singleOrNull()
                    ?: verticalPresentationForms[ch]
                    ?: verticalSymbols[ch]
                    ?: ch
                sb.append(mapped)
            }
        }
        return sb.toString()
    }

    /** One drawable grapheme and its zero-based position in right-to-left reading order. */
    data class Glyph(val text: String, val column: Int, val row: Int)

    /** Kinsoku-aware positions shared by measurement and drawing. */
    data class Breaks(val glyphs: List<Glyph>, val columns: Int, val usedRows: Int)

    private data class Cluster(val units: List<String>)

    /** Glyphs that must never open a column (行頭禁則), including vertical forms. */
    private const val NO_COLUMN_START =
        "、。，．！？：；％‰℃" +
            ",.:;!?" +
            "︑︒︐︖︓︔︕" +
            "）｝］〕〗〙〛︶︸︺" +
            ")]}>" +
            "」』】》〉﹂﹄︼︾﹀" +
            "…‥・ー〜ゝゞヽヾ々—―︙︱" +
            "⁉⁈‼⁇" +
            "ぁぃぅぇぉっゃゅょゎゕゖァィゥェォッャュョヮヵヶ"

    /** Glyphs that must never close a column (行末禁則), including vertical forms. */
    private const val NO_COLUMN_END =
        "（｛［〔〖〘〚︵︷︹" +
            "([{<" +
            "「『【《〈﹁﹃︻︽︿"

    /**
     * Apply only width normalization and one-cell punctuation before clustering. Full-width minus
     * must remain distinguishable from the long-vowel mark until word grouping has finished.
     */
    private fun prepareForBreak(text: String): String {
        var prepared = text
        for ((token, full) in halfwidthTokens) prepared = prepared.replace(token, full)
        val fullWidth = StringBuilder(prepared.length)
        var previous: Char? = null
        for (ch in prepared) {
            // Decide the English apostrophe while surrounding context is still available. Once this
            // function returns, a remaining ’ is always inside an ASCII word and must stay upright.
            if (ch == '’' && (previous == null || previous.code >= 128 || !previous.isLetterOrDigit())) {
                fullWidth.append(verticalPresentationForms.getValue(ch))
            } else {
                fullWidth.append(halfwidthPunctuation[ch] ?: ch)
            }
            previous = ch
        }
        prepared = fullWidth.toString()
        for ((pair, oneCell) in oneCellPairs) prepared = prepared.replace(pair, oneCell)
        return prepared
    }

    /**
     * Break original text into columns without splitting Latin terms, numbers, or combining clusters.
     * Closing punctuation hangs from the previous glyph and opening brackets travel with the next one.
     * Clustering is independent of [maxRows], so reducing the font cannot create a new overflow.
     */
    fun breakText(text: String, maxRows: Int): Breaks {
        val rows = maxRows.coerceAtLeast(1)
        val glyphs = ArrayList<Glyph>(text.length)
        var column = 0
        var row = 0
        var usedRows = 0
        for (cluster in buildClusters(prepareForBreak(text))) {
            if (cluster == null) {
                column++
                row = 0
                continue
            }
            val start = skipLeadingSpaces(cluster)
            if (start >= cluster.units.size) {
                if (row > 0 && row < rows) {
                    row++
                    if (row > usedRows) usedRows = row
                }
                continue
            }
            if (row > 0 && row + cluster.units.size - start > rows) {
                column++
                row = 0
            }
            for (index in start until cluster.units.size) {
                glyphs.add(Glyph(normalizePrepared(cluster.units[index]), column, row))
                row++
            }
            if (row > usedRows) usedRows = row
        }
        return Breaks(glyphs = glyphs, columns = column + 1, usedRows = usedRows)
    }

    private fun skipLeadingSpaces(cluster: Cluster): Int {
        var start = 0
        while (start < cluster.units.size && cluster.units[start].isBlank()) start++
        return start
    }

    /** Null entries represent hard newlines and therefore intentional new columns. */
    private fun buildClusters(text: String): List<Cluster?> {
        val tokens = holdOpeners(mergeNoStart(tokenize(text)))
        val clusters = ArrayList<Cluster?>(tokens.size)
        for (token in tokens) {
            if (token == null) clusters.add(null)
            else if (token.isNotEmpty()) clusters.add(Cluster(unitsOf(token)))
        }
        return clusters
    }

    private fun tokenize(text: String): List<String?> {
        val tokens = ArrayList<String?>(text.length)
        var index = 0
        while (index < text.length) {
            val codePoint = text.codePointAt(index)
            val length = Character.charCount(codePoint)
            if (isGraphemeExtend(codePoint)) {
                val mark = text.substring(index, index + length)
                if (tokens.isNotEmpty() && tokens.last() != null) {
                    tokens[tokens.lastIndex] = tokens.last() + mark
                } else {
                    tokens.add(mark)
                }
                index += length
                continue
            }
            if (text[index] == '\n') {
                tokens.add(null)
                index += length
                continue
            }
            if (text[index].isWhitespace()) {
                val start = index
                while (index < text.length && text[index].isWhitespace() && text[index] != '\n') {
                    index += Character.charCount(text.codePointAt(index))
                }
                if (index > start) tokens.add(" ")
                continue
            }
            if (isWordCodePoint(codePoint) || isSignedNumberStart(text, index, codePoint)) {
                index = addWord(text, index, tokens)
            } else {
                tokens.add(text.substring(index, index + length))
                index += length
            }
        }
        return tokens
    }

    /** Collect a Latin/number term with internal separators and trailing percent/plus/hash marks. */
    private fun addWord(text: String, from: Int, tokens: MutableList<String?>): Int {
        val units = ArrayList<String>()
        var cursor = from
        while (cursor < text.length) {
            val current = text.codePointAt(cursor)
            val currentLength = Character.charCount(current)
            val nextStart = cursor + currentLength
            val nextCodePoint = if (nextStart < text.length) text.codePointAt(nextStart) else -1
            if (isWordContinuation(current) ||
                (isWordConnector(current) && isWordCodePoint(nextCodePoint)) ||
                isWordSuffix(current)
            ) {
                units.add(text.substring(cursor, nextStart))
                cursor = nextStart
            } else {
                break
            }
        }
        if (units.isNotEmpty()) tokens.add(units.joinToString(""))
        return cursor
    }

    /** Attach closing punctuation to the previous visible token, dropping intervening spaces. */
    private fun mergeNoStart(tokens: List<String?>): List<String?> {
        val merged = ArrayList<String?>(tokens.size)
        val suffix = StringBuilder()
        var anchor = -1
        fun flush() {
            if (anchor >= 0) {
                merged[anchor] = merged[anchor] + suffix.toString()
                suffix.setLength(0)
                anchor = -1
            }
        }
        for (token in tokens) {
            if (token == null) {
                flush()
                merged.add(null)
                continue
            }
            if (token.isBlank()) {
                merged.add(token)
                continue
            }
            if (token.first() in NO_COLUMN_START) {
                if (anchor < 0) {
                    var target = merged.lastIndex
                    while (target >= 0 && merged[target]?.isBlank() == true) target--
                    if (target < 0 || merged[target] == null) {
                        merged.add(token)
                        continue
                    }
                    while (merged.lastIndex > target) merged.removeAt(merged.lastIndex)
                    anchor = target
                } else {
                    while (merged.lastIndex > anchor && merged.last()?.isBlank() == true) {
                        merged.removeAt(merged.lastIndex)
                    }
                }
                suffix.append(token)
                continue
            }
            flush()
            merged.add(token)
        }
        flush()
        return merged
    }

    /** Hold opening brackets until the following visible token so they never end a column alone. */
    private fun holdOpeners(tokens: List<String?>): List<String?> {
        val held = ArrayList<String?>(tokens.size)
        val pending = StringBuilder()
        fun flushPending() {
            if (pending.isNotEmpty()) {
                held.add(pending.toString())
                pending.setLength(0)
            }
        }
        for (token in tokens) {
            if (token == null) {
                flushPending()
                held.add(null)
                continue
            }
            if (token.isBlank()) {
                if (pending.isEmpty()) held.add(token)
                continue
            }
            val bodyEnd = openerSuffixStart(token)
            val body = token.substring(0, bodyEnd)
            val openers = token.substring(bodyEnd)
            if (body.isNotEmpty()) {
                held.add(pending.toString() + body)
                pending.setLength(0)
            }
            pending.append(openers)
        }
        flushPending()
        return held
    }

    private fun openerSuffixStart(token: String): Int {
        var index = token.length
        while (index > 0 && token[index - 1] in NO_COLUMN_END) index--
        return index
    }

    /** Split a token into code points with combining marks and variation selectors attached. */
    private fun unitsOf(token: String): List<String> {
        val starts = ArrayList<Int>(token.length)
        var index = 0
        while (index < token.length) {
            val codePoint = token.codePointAt(index)
            if (starts.isEmpty() || !isGraphemeExtend(codePoint)) starts.add(index)
            index += Character.charCount(codePoint)
        }
        return starts.indices.map { position ->
            val end = if (position + 1 < starts.size) starts[position + 1] else token.length
            token.substring(starts[position], end)
        }
    }

    private fun isWordCodePoint(codePoint: Int): Boolean {
        if (codePoint < 0 || codePoint >= 0x10000) return false
        val ch = codePoint.toChar()
        if (ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' ||
            ch in 'Ａ'..'Ｚ' || ch in 'ａ'..'ｚ' || ch in '０'..'９'
        ) return true
        return (ch in '\u00C0'..'\u024F' || ch in '\u1E00'..'\u1EFF') && ch.isLetter()
    }

    private fun isGraphemeExtend(codePoint: Int): Boolean = when (codePoint) {
        in 0x0300..0x036F, in 0x0483..0x0489, in 0x0591..0x05C7,
        in 0x0610..0x061A, in 0x064B..0x065F, 0x0670, in 0x06D6..0x06ED,
        in 0x1AB0..0x1AFF, in 0x1DC0..0x1DFF, in 0x20D0..0x20FF,
        in 0x3099..0x309A, in 0xFE00..0xFE0F, in 0xFE20..0xFE2F,
        in 0xE0100..0xE01EF -> true
        else -> false
    }

    private fun isWordContinuation(codePoint: Int): Boolean =
        isWordCodePoint(codePoint) || isGraphemeExtend(codePoint)

    private fun isWordPrefix(codePoint: Int): Boolean =
        codePoint < 0x10000 && codePoint >= 0 && codePoint.toChar() in "-－−"

    private fun isSignedNumberStart(text: String, index: Int, sign: Int): Boolean {
        if (!isWordPrefix(sign)) return false
        val next = index + Character.charCount(sign)
        return next < text.length && isWordCodePoint(text.codePointAt(next))
    }

    private fun isWordConnector(codePoint: Int): Boolean {
        if (codePoint < 0 || codePoint >= 0x10000) return false
        return when (codePoint.toChar()) {
            '.', ',', ':', ';', '-', '/', '_', '%', '&', '+', '#', '@', '\'', '’',
            '．', '，', '：', '；', '︐', '︒', '︓', '︔', '︱', '－', '／', '＿', '％',
            '＋', '−' -> true
            else -> false
        }
    }

    private fun isWordSuffix(codePoint: Int): Boolean {
        if (codePoint < 0 || codePoint >= 0x10000) return false
        return codePoint.toChar() in "%％‰℃°+＋#＃&＆"
    }

    /** Compatibility view of [breakText] for pure layout tests and callers that need whole columns. */
    fun columns(text: String, maxPerColumn: Int): List<String> {
        if (text.isEmpty() || maxPerColumn <= 0) return listOf(text)
        val breaks = breakText(text, maxPerColumn)
        return (0 until breaks.columns).map { column ->
            breaks.glyphs.filter { it.column == column }.sortedBy { it.row }.joinToString("") { it.text }
        }
    }

    /** Uniform final scale used when even the minimum readable font overflows the bubble. */
    fun containmentScale(width: Float, height: Float, contentWidth: Float, contentHeight: Float): Float {
        if (contentWidth <= 0f || contentHeight <= 0f) return 1f
        return minOf(1f, width / contentWidth, height / contentHeight).coerceAtLeast(0f)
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
