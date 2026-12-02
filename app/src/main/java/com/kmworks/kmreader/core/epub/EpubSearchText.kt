package com.kmworks.kmreader.core.epub

import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json

/** A renderer-independent text target, equivalent to iOS `EpubTextLocation`. */
data class EpubTextLocation(
    val quote: String,
    val prefix: String,
    val suffix: String,
    val offset: Int,
)

/** One literal match in reading order, with a display snippet and a stable text target. */
data class EpubSearchResult(
    val chapterIndex: Int,
    val chapterTitle: String,
    val location: EpubTextLocation,
    val before: String,
    val match: String,
    val after: String,
) {
    val id: String get() = "$chapterIndex:${location.offset}"
}

/**
 * Full case-fold exceptions to lowercase, shared with the JavaScript DOM resolver.
 * Ported from Unicode 17.0.0 in the iOS implementation; keeping one table prevents the search
 * index and the live document from disagreeing about locators such as German sharp s or final sigma.
 */
internal object EpubSearchCaseFolding {
    const val MAPPING_JSON = """
{
  "µ": "μ", "ß": "ss", "ŉ": "ʼn", "ſ": "s", "ǰ": "ǰ", "ͅ": "ι",
  "ΐ": "ΐ", "ΰ": "ΰ", "ς": "σ", "ϐ": "β", "ϑ": "θ", "ϕ": "φ",
  "ϖ": "π", "ϰ": "κ", "ϱ": "ρ", "ϵ": "ε", "և": "եւ", "Ꭰ": "Ꭰ",
  "Ꭱ": "Ꭱ", "Ꭲ": "Ꭲ", "Ꭳ": "Ꭳ", "Ꭴ": "Ꭴ", "Ꭵ": "Ꭵ", "Ꭶ": "Ꭶ",
  "Ꭷ": "Ꭷ", "Ꭸ": "Ꭸ", "Ꭹ": "Ꭹ", "Ꭺ": "Ꭺ", "Ꭻ": "Ꭻ", "Ꭼ": "Ꭼ",
  "Ꭽ": "Ꭽ", "Ꭾ": "Ꭾ", "Ꭿ": "Ꭿ", "Ꮀ": "Ꮀ", "Ꮁ": "Ꮁ", "Ꮂ": "Ꮂ",
  "Ꮃ": "Ꮃ", "Ꮄ": "Ꮄ", "Ꮅ": "Ꮅ", "Ꮆ": "Ꮆ", "Ꮇ": "Ꮇ", "Ꮈ": "Ꮈ",
  "Ꮉ": "Ꮉ", "Ꮊ": "Ꮊ", "Ꮋ": "Ꮋ", "Ꮌ": "Ꮌ", "Ꮍ": "Ꮍ", "Ꮎ": "Ꮎ",
  "Ꮏ": "Ꮏ", "Ꮐ": "Ꮐ", "Ꮑ": "Ꮑ", "Ꮒ": "Ꮒ", "Ꮓ": "Ꮓ", "Ꮔ": "Ꮔ",
  "Ꮕ": "Ꮕ", "Ꮖ": "Ꮖ", "Ꮗ": "Ꮗ", "Ꮘ": "Ꮘ", "Ꮙ": "Ꮙ", "Ꮚ": "Ꮚ",
  "Ꮛ": "Ꮛ", "Ꮜ": "Ꮜ", "Ꮝ": "Ꮝ", "Ꮞ": "Ꮞ", "Ꮟ": "Ꮟ", "Ꮠ": "Ꮠ",
  "Ꮡ": "Ꮡ", "Ꮢ": "Ꮢ", "Ꮣ": "Ꮣ", "Ꮤ": "Ꮤ", "Ꮥ": "Ꮥ", "Ꮦ": "Ꮦ",
  "Ꮧ": "Ꮧ", "Ꮨ": "Ꮨ", "Ꮩ": "Ꮩ", "Ꮪ": "Ꮪ", "Ꮫ": "Ꮫ", "Ꮬ": "Ꮬ",
  "Ꮭ": "Ꮭ", "Ꮮ": "Ꮮ", "Ꮯ": "Ꮯ", "Ꮰ": "Ꮰ", "Ꮱ": "Ꮱ", "Ꮲ": "Ꮲ",
  "Ꮳ": "Ꮳ", "Ꮴ": "Ꮴ", "Ꮵ": "Ꮵ", "Ꮶ": "Ꮶ", "Ꮷ": "Ꮷ", "Ꮸ": "Ꮸ",
  "Ꮹ": "Ꮹ", "Ꮺ": "Ꮺ", "Ꮻ": "Ꮻ", "Ꮼ": "Ꮼ", "Ꮽ": "Ꮽ", "Ꮾ": "Ꮾ",
  "Ꮿ": "Ꮿ", "Ᏸ": "Ᏸ", "Ᏹ": "Ᏹ", "Ᏺ": "Ᏺ", "Ᏻ": "Ᏻ", "Ᏼ": "Ᏼ",
  "Ᏽ": "Ᏽ", "ᏸ": "Ᏸ", "ᏹ": "Ᏹ", "ᏺ": "Ᏺ", "ᏻ": "Ᏻ", "ᏼ": "Ᏼ",
  "ᏽ": "Ᏽ", "ᲀ": "в", "ᲁ": "д", "ᲂ": "о", "ᲃ": "с", "ᲄ": "т",
  "ᲅ": "т", "ᲆ": "ъ", "ᲇ": "ѣ", "ᲈ": "ꙋ", "ẖ": "ẖ", "ẗ": "ẗ",
  "ẘ": "ẘ", "ẙ": "ẙ", "ẚ": "aʾ", "ẛ": "ṡ", "ẞ": "ss", "ὐ": "ὐ",
  "ὒ": "ὒ", "ὔ": "ὔ", "ὖ": "ὖ", "ᾀ": "ᾀι", "ᾁ": "ᾁι",
  "ᾂ": "ᾂι", "ᾃ": "ᾃι", "ᾄ": "ᾄι", "ᾅ": "ᾅι", "ᾆ": "ᾆι", "ᾇ": "ᾇι",
  "ᾈ": "ᾀι", "ᾉ": "ᾁι", "ᾊ": "ᾂι", "ᾋ": "ᾃι", "ᾌ": "ᾄι", "ᾍ": "ᾅι",
  "ᾎ": "ᾆι", "ᾏ": "ᾇι", "ᾐ": "ᾐι", "ᾑ": "ᾑι", "ᾒ": "ᾒι", "ᾓ": "ᾓι",
  "ᾔ": "ᾔι", "ᾕ": "ᾕι", "ᾖ": "ᾖι", "ᾗ": "ᾗι", "ᾘ": "ᾐι", "ᾙ": "ᾑι",
  "ᾚ": "ᾒι", "ᾛ": "ᾓι", "ᾜ": "ᾔι", "ᾝ": "ᾕι", "ᾞ": "ᾖι", "ᾟ": "ᾗι",
  "ᾠ": "ᾠι", "ᾡ": "ᾡι", "ᾢ": "ᾢι", "ᾣ": "ᾣι", "ᾤ": "ᾤι", "ᾥ": "ᾥι",
  "ᾦ": "ᾦι", "ᾧ": "ᾧι", "ᾨ": "ᾠι", "ᾩ": "ᾡι", "ᾪ": "ᾢι", "ᾫ": "ᾣι",
  "ᾬ": "ᾤι", "ᾭ": "ᾥι", "ᾮ": "ᾦι", "ᾯ": "ᾧι", "ᾲ": "ὰι", "ᾳ": "αι",
  "ᾴ": "άι", "ᾶ": "ᾶ", "ᾷ": "ᾶι", "ᾼ": "αι", "ι": "ι", "ῂ": "ὴι",
  "ῃ": "ῃι", "ῄ": "ῄι", "ῆ": "ῆ", "ῇ": "ῆι", "ῌ": "ῃι", "ῒ": "ῒ",
  "ΐ": "ΐ", "ῖ": "ῖ", "ῗ": "ῗ", "ῢ": "ῢ", "ΰ": "ΰ", "ῤ": "ῤ",
  "ῦ": "ῦ", "ῧ": "ῧ", "ῲ": "ῲι", "ῳ": "ῳι", "ῴ": "ῴι", "ῶ": "ῶ",
  "ῷ": "ῶι", "ῼ": "ῳι", "ꭰ": "Ꭰ", "ꭱ": "Ꭱ", "ꭲ": "Ꭲ", "ꭳ": "Ꭳ",
  "ꭴ": "Ꭴ", "ꭵ": "Ꭵ", "ꭶ": "Ꭶ", "ꭷ": "Ꭷ", "ꭸ": "Ꭸ", "ꭹ": "Ꭹ",
  "ꭺ": "Ꭺ", "ꭻ": "Ꭻ", "ꭼ": "Ꭼ", "ꭽ": "Ꭽ", "ꭾ": "Ꭾ", "ꭿ": "Ꭿ",
  "ꮀ": "Ꮀ", "ꮁ": "Ꮁ", "ꮂ": "Ꮂ", "ꮃ": "Ꮃ", "ꮄ": "Ꮄ", "ꮅ": "Ꮅ",
  "ꮆ": "Ꮆ", "ꮇ": "Ꮇ", "ꮈ": "Ꮈ", "ꮉ": "Ꮉ", "ꮊ": "Ꮊ", "ꮋ": "Ꮋ",
  "ꮌ": "Ꮌ", "ꮍ": "Ꮍ", "ꮎ": "Ꮎ", "ꮏ": "Ꮏ", "ꮐ": "Ꮐ", "ꮑ": "Ꮑ",
  "ꮒ": "Ꮒ", "ꮓ": "Ꮓ", "ꮔ": "Ꮔ", "ꮕ": "Ꮕ", "ꮖ": "Ꮖ", "ꮗ": "Ꮗ",
  "ꮘ": "Ꮘ", "ꮙ": "Ꮙ", "ꮚ": "Ꮚ", "ꮛ": "Ꮛ", "ꮜ": "Ꮜ", "ꮝ": "Ꮝ",
  "ꮞ": "Ꮞ", "ꮟ": "Ꮟ", "ꮠ": "Ꮠ", "ꮡ": "Ꮡ", "ꮢ": "Ꮢ", "ꮣ": "Ꮣ",
  "ꮤ": "Ꮤ", "ꮥ": "Ꮥ", "ꮦ": "Ꮦ", "ꮧ": "Ꮧ", "ꮨ": "Ꮨ", "ꮩ": "Ꮩ",
  "ꮪ": "Ꮪ", "ꮫ": "Ꮫ", "ꮬ": "Ꮬ", "ꮭ": "Ꮭ", "ꮮ": "Ꮮ", "ꮯ": "Ꮯ",
  "ꮰ": "Ꮰ", "ꮱ": "Ꮱ", "ꮲ": "Ꮲ", "ꮳ": "Ꮳ", "ꮴ": "Ꮴ", "ꮵ": "Ꮵ",
  "ꮶ": "Ꮶ", "ꮷ": "Ꮷ", "ꮸ": "Ꮸ", "ꮹ": "Ꮹ", "ꮺ": "Ꮺ", "ꮻ": "Ꮻ",
  "ꮼ": "Ꮼ", "ꮽ": "Ꮽ", "ꮾ": "Ꮾ", "ꮿ": "Ꮿ", "ﬀ": "ff", "ﬁ": "fi",
  "ﬂ": "fl", "ﬃ": "ffi", "ﬄ": "ffl", "ﬅ": "st", "ﬆ": "st", "ﬓ": "մն",
  "ﬔ": "մե", "ﬕ": "մի", "ﬖ": "վն", "ﬗ": "մխ"
}
"""

    private val exceptions: Map<String, String> by lazy {
        Json.decodeFromString(MAPPING_JSON)
    }

    fun fold(text: String): String {
        val decomposed = Normalizer.normalize(text, Normalizer.Form.NFD)
        val folded = buildString {
            var index = 0
            while (index < decomposed.length) {
                val codePoint = decomposed.codePointAt(index)
                val scalar = String(Character.toChars(codePoint))
                append(exceptions[scalar] ?: scalar.lowercase(Locale.ROOT))
                index += Character.charCount(codePoint)
            }
        }
        return Normalizer.normalize(folded, Normalizer.Form.NFD)
    }
}

/** Normalized UTF-16 text with a source range retained for every normalized code unit. */
internal class EpubSearchText(
    source: String,
    ignoringWhitespace: Boolean = false,
) {
    val text: String
    private val starts: List<Int>
    private val ends: List<Int>

    init {
        val units = StringBuilder(source.length)
        val rangeStarts = mutableListOf<Int>()
        val rangeEnds = mutableListOf<Int>()
        var offset = 0
        while (offset < source.length) {
            val codePoint = source.codePointAt(offset)
            val original = String(Character.toChars(codePoint))
            val length = Character.charCount(codePoint)
            if (Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint)) {
                if (!ignoringWhitespace && units.isNotEmpty() && units.last() != ' ') {
                    units.append(' ')
                    rangeStarts += offset
                    rangeEnds += offset + length
                } else if (!ignoringWhitespace && rangeEnds.isNotEmpty()) {
                    // A whitespace run is one normalized space whose range covers the whole run.
                    rangeEnds[rangeEnds.lastIndex] = offset + length
                }
                offset += length
                continue
            }
            val normalized = EpubSearchCaseFolding.fold(original).replace("\u00AD", "")
            normalized.forEach { unit ->
                units.append(unit)
                rangeStarts += offset
                rangeEnds += offset + length
            }
            offset += length
        }
        text = units.toString()
        starts = rangeStarts
        ends = rangeEnds
    }

    fun normalizedOffset(forSourceOffset: Int): Int {
        var low = 0
        var high = starts.size
        while (low < high) {
            val mid = (low + high) / 2
            if (starts[mid] < forSourceOffset) low = mid + 1 else high = mid
        }
        return low
    }

    /** Maps a non-empty normalized UTF-16 range back to the original chapter text. */
    fun sourceRange(range: IntRange): IntRange? {
        if (range.isEmpty() || range.first < 0 || range.last >= starts.size) return null
        return starts[range.first] until ends[range.last]
    }

    fun matches(
        query: String,
        overlapping: Boolean = false,
        isCancelled: () -> Boolean = { false },
    ): List<IntRange> {
        if (query.isEmpty()) return emptyList()
        val matches = mutableListOf<IntRange>()
        var next = 0
        while (next < text.length) {
            if (isCancelled()) throw CancellationException("EPUB search cancelled")
            val at = text.indexOf(query, next)
            if (at < 0) break
            matches += at until at + query.length
            next = if (overlapping) at + 1 else at + query.length
        }
        return matches
    }

    companion object {
        /** Resolves a locator in fresh chapter text; context wins over the original compact offset. */
        fun resolve(location: EpubTextLocation, source: String): IntRange? {
            val normalized = EpubSearchText(source, ignoringWhitespace = true)
            val candidates = normalized.matches(location.quote, overlapping = true)
            var best: IntRange? = null
            var bestScore = -1
            var bestDistance = Int.MAX_VALUE
            candidates.forEach { candidate ->
                val score = normalized.contextScore(candidate, location)
                val distance = abs(candidate.first - location.offset)
                if (score > bestScore || score == bestScore && distance < bestDistance) {
                    best = candidate
                    bestScore = score
                    bestDistance = distance
                }
            }
            return best?.let(normalized::sourceRange)
        }
    }

    private fun contextScore(range: IntRange, location: EpubTextLocation): Int {
        var score = 0
        val prefixLength = minOf(location.prefix.length, range.first)
        for (index in 0 until prefixLength) {
            if (text[range.first - index - 1] != location.prefix[location.prefix.length - index - 1]) break
            score += 1
        }
        val suffixLength = minOf(location.suffix.length, text.length - range.last - 1)
        for (index in 0 until suffixLength) {
            if (text[range.last + 1 + index] != location.suffix[index]) break
            score += 1
        }
        return score
    }
}
