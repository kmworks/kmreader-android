package com.kmworks.kmreader.core.local.importer

/**
 * Volume/chapter numbers recovered from common comic file names.
 *
 * This is the Android counterpart of iOS `LocalFolderScanner.numberSort`. A number declared inside
 * the publication outranks the file name; an issue/chapter outranks a volume, and the series folder
 * is stripped before looking for a number so `100 Lanterns 03` is volume 3 rather than 100.
 */
internal object LocalBookNumber {

    private const val bracketGroup = "(?:\\([^)]*\\)|\\[[^\\]]*\\])"
    private const val outsideBrackets = "(?![^(\\[]*[)\\]])"

    private val patterns = listOf(
        // `v2011 #3`, `Vol.1 Ch.4`, `v01 c005`: issue/chapter first.
        Regex("""(?:#|\bc(?:h(?:apter)?)?\.?)\s*(\d+(?:\.\d+)?)\b$outsideBrackets""", RegexOption.IGNORE_CASE),
        // `Vol. 01`, `v02`, and a bracketed chapter such as `Title (Ch. 3)`.
        Regex("""(?:#|\b(?:vol(?:ume)?\.?|v\.?|ch(?:apter)?\.?))\s*(\d+(?:\.\d+)?)\b""", RegexOption.IGNORE_CASE),
        // `04 - Title`, `05. Title`, `Title 06`.
        Regex("""(?:^|\s|-)(\d+(?:\.\d+)?)(?:\.?\s|$|-)"""),
        // `第07巻`, `T08`, or any remaining number outside brackets.
        Regex("""(\d+(?:\.\d+)?)$outsideBrackets"""),
        // `Title (9)` / `Title [09]`.
        Regex("""[(\[](\d{1,3})[)\]]"""),
    )

    private val bracketGroupRegex = Regex(bracketGroup)

    fun resolve(metadataNumber: String, fileName: String, seriesFolder: String?): String {
        metadataNumber.trim().takeIf { it.toDoubleOrNull()?.isFinite() == true }?.let { return it }
        return fromFileName(fileName, seriesFolder).orEmpty()
    }

    fun fromFileName(fileName: String, seriesFolder: String?): String? {
        val name = fileName.substringBeforeLast('.', fileName).replace('_', ' ')
        val titleEnd = seriesFolder?.let { titleEnd(it, name) }
        return if (titleEnd == null) {
            firstNumber(name)
        } else {
            firstNumber(name.substring(titleEnd)) ?: firstNumber(name)
        }
    }

    private fun firstNumber(name: String): String? = patterns.firstNotNullOfOrNull { pattern ->
        pattern.find(name)?.groupValues?.getOrNull(1)
            ?.takeIf { it.toDoubleOrNull()?.isFinite() == true }
    }

    /** Folder title at the start of a file name, after any `[Group]` / `(Group)` tags. */
    private fun titleEnd(seriesFolder: String, name: String): Int? {
        val title = seriesFolder.replace('_', ' ').replace(bracketGroupRegex, "").trim()
        if (title.isEmpty()) return null
        val prefix = Regex(
            """^(?:\s|$bracketGroup)*${Regex.escape(title)}(?!\.?\d)""",
            RegexOption.IGNORE_CASE,
        )
        return prefix.find(name)?.range?.last?.plus(1)
    }
}
