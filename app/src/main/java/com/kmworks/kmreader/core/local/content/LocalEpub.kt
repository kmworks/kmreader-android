package com.kmworks.kmreader.core.local.content

import com.kmworks.kmreader.core.epub.EpubHref
import com.kmworks.kmreader.core.logging.AppLog
import java.io.File
import java.util.zip.ZipFile
import org.jsoup.Jsoup
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

/**
 * EPUB reading for Local Mode.
 *
 * The reader itself keeps using `EpubZip` for the WebPub manifest, so a local EPUB is not a second
 * reading implementation: this object only answers what an *import* needs before there is a reader —
 * metadata, spine size, cover, DRM state, and whether the file is really a comic (which routes it to
 * the DIVINA reader, exactly as Komga's `epubDivinaCompatible` does for a server book).
 *
 * Hardening mirrors the ComicInfo parser: no document type declaration is accepted (no entity
 * expansion, no external fetch), every entry read is size-capped, and a path that tries to escape
 * the archive is rejected instead of normalized into something else.
 */
object LocalEpub {

    const val MEDIA_TYPE = "application/epub+zip"

    /** Metadata entry size cap: a package document is kilobytes, anything larger is hostile. */
    private const val MAX_XML_BYTES = 4 * 1024 * 1024

    /** Total spine bytes read while testing the comic heuristic. */
    private const val MAX_SPINE_BYTES = 8 * 1024 * 1024

    /** A comic page carries (almost) no text; Komga/Apple use the same 15-character threshold. */
    private const val MAX_PAGE_TEXT = 15

    private const val CONTAINER_PATH = "META-INF/container.xml"

    private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "avif")

    /** One spine entry: what the reading order points at, and how it is encoded. */
    data class SpineItem(val href: String, val mediaType: String)

    /** What an import can recover from the package document. */
    data class Package(
        val title: String = "",
        val authors: List<String> = emptyList(),
        val publisher: String = "",
        val language: String = "",
        val summary: String = "",
        /** Calibre `calibre:series` or EPUB 3 `belongs-to-collection` marked as a series. */
        val seriesTitle: String = "",
        val seriesNumber: String = "",
        val coverHref: String? = null,
        val readingProgression: String? = null,
        val spine: List<SpineItem> = emptyList(),
        /** Rights management is present: the file is refused rather than half-read. */
        val drmProtected: Boolean = false,
    ) {
        val pageCount: Int get() = spine.size
    }

    /** Parses the package document; null when the file is not a readable EPUB. */
    fun parse(file: File): Package? = runCatching {
        ZipFile(file).use { zip -> parseFromZip(zip) }
    }.getOrElse { error ->
        AppLog.w(TAG, "parse ${file.name} failed: ${error.message}")
        null
    }

    /**
     * The image href of every spine page when the file is a comic, else an empty list.
     *
     * The test is the one Komga and Apple use: every spine document is a page with at most a few
     * characters of text and exactly one manifest image. Anything else (a novel, a picture book with
     * captions, an SVG page the DIVINA reader cannot decode) keeps the EPUB reader.
     */
    fun comicPageHrefs(file: File): List<String> = runCatching {
        ZipFile(file).use { zip ->
            val pkg = parseFromZip(zip) ?: return@use emptyList()
            if (pkg.drmProtected || pkg.spine.isEmpty()) return@use emptyList()
            val hrefs = mutableListOf<String>()
            var budget = MAX_SPINE_BYTES
            for (item in pkg.spine) {
                if (!item.mediaType.contains("html", ignoreCase = true)) return@use emptyList()
                val data = readEntry(zip, item.href, budget) ?: return@use emptyList()
                budget -= data.size
                if (budget <= 0) return@use emptyList()
                val image = singlePageImage(item.href, data.decodeToString())
                    ?: return@use emptyList()
                hrefs += image
            }
            hrefs
        }
    }.getOrElse { error ->
        AppLog.w(TAG, "comic test of ${file.name} failed: ${error.message}")
        emptyList()
    }

    /** Declared cover bytes, or null when the package declares none that exists. */
    fun coverBytes(file: File, pkg: Package): ByteArray? = runCatching {
        val href = pkg.coverHref ?: return@runCatching null
        ZipFile(file).use { zip -> readEntry(zip, href, MAX_XML_BYTES * 4) }
    }.getOrNull()

    // ---- Package document ----

    private fun parseFromZip(zip: ZipFile): Package? {
        if (isDrmProtected(zip)) return Package(drmProtected = true)
        val opfPath = containerRootPath(zip) ?: return null
        val raw = readEntry(zip, opfPath, MAX_XML_BYTES) ?: return null
        val opfDir = opfPath.substringBeforeLast('/', "")

        val items = mutableMapOf<String, ManifestItem>()
        val spineIds = mutableListOf<String>()
        val collections = mutableMapOf<String, String>()
        val seriesCollections = mutableSetOf<String>()
        val groupPositions = mutableMapOf<String, String>()
        var title = ""
        var publisher = ""
        var language = ""
        var summary = ""
        val authors = mutableListOf<String>()
        var calibreSeries = ""
        var calibreIndex = ""
        var coverId = ""
        var readingProgression: String? = null

        val parser = parserFor(raw) ?: return null
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                when (parser.name.lowercase()) {
                    "item" -> {
                        val id = parser.attributeValue("id").orEmpty()
                        val href = parser.attributeValue("href").orEmpty()
                        val mediaType = parser.attributeValue("media-type").orEmpty()
                        val properties = parser.attributeValue("properties").orEmpty()
                        if (id.isNotBlank() && href.isNotBlank()) {
                            items[id] = ManifestItem(
                                href = combine(opfDir, href),
                                mediaType = mediaType,
                                properties = properties,
                            )
                        }
                    }

                    "spine" -> {
                        parser.attributeValue("page-progression-direction")
                            ?.takeIf { it.isNotBlank() }
                            ?.let { readingProgression = it }
                    }

                    "itemref" -> parser.attributeValue("idref")
                        ?.takeIf { it.isNotBlank() }
                        ?.let { spineIds += it }

                    "meta" -> {
                        val name = parser.attributeValue("name")
                        val content = parser.attributeValue("content")
                        val property = parser.attributeValue("property")
                        val refines = parser.attributeValue("refines")?.removePrefix("#")
                        val id = parser.attributeValue("id")
                        when {
                            name != null && content != null -> when (name.lowercase()) {
                                "calibre:series" -> calibreSeries = content.trim()
                                "calibre:series_index" -> calibreIndex = content.trim()
                                "cover" -> coverId = content.trim()
                            }

                            property != null -> {
                                // `<meta>` carrying text (EPUB 3 collection fields).
                                val value = runCatching { parser.nextText() }.getOrDefault("").trim()
                                when (property.lowercase()) {
                                    "belongs-to-collection" -> if (id != null) collections[id] = value
                                    "collection-type" ->
                                        if (value.equals("series", ignoreCase = true) && refines != null) {
                                            seriesCollections += refines
                                        }

                                    "group-position" -> if (refines != null) groupPositions[refines] = value
                                }
                            }
                        }
                    }

                    "title" -> title = parser.nextText().trim()
                    "creator" -> parser.nextText().trim().takeIf { it.isNotEmpty() }?.let(authors::add)
                    "publisher" -> publisher = parser.nextText().trim()
                    "language" -> language = parser.nextText().trim()
                    "description" -> summary = parser.nextText().trim()
                }
            }
            event = parser.next()
        }

        val spine = spineIds.mapNotNull { id ->
            items[id]?.let { SpineItem(href = it.href, mediaType = it.mediaType) }
        }
        if (spine.isEmpty()) return null

        val seriesFromCollections = seriesCollections
            .mapNotNull { id -> collections[id]?.takeIf { it.isNotBlank() }?.let { it to (groupPositions[id] ?: "") } }
            .firstOrNull()

        val cover = when {
            items.values.any { it.properties.split(' ').any { p -> p.equals("cover-image", true) } } ->
                items.values.first { it.properties.split(' ').any { p -> p.equals("cover-image", true) } }.href

            coverId.isNotBlank() -> items[coverId]?.href
            else -> null
        }

        return Package(
            title = title,
            authors = authors.distinct(),
            publisher = publisher,
            language = language,
            summary = summary,
            seriesTitle = calibreSeries.ifBlank { seriesFromCollections?.first.orEmpty() },
            seriesNumber = calibreIndex.ifBlank { seriesFromCollections?.second.orEmpty() },
            coverHref = cover,
            readingProgression = readingProgression,
            spine = spine,
        )
    }

    private data class ManifestItem(val href: String, val mediaType: String, val properties: String)

    private fun containerRootPath(zip: ZipFile): String? {
        val raw = readEntry(zip, CONTAINER_PATH, MAX_XML_BYTES) ?: return null
        val path = Regex("""full-path\s*=\s*"([^"]+)"""")
            .find(raw.decodeToString())
            ?.groupValues
            ?.getOrNull(1)
            ?: return null
        return safePath(path)
    }

    /**
     * Rights management, fail closed.
     *
     * `rights.xml` / `sinf.xml` / an LCP licence are DRM by definition. `encryption.xml` is only
     * tolerated when it merely obfuscates fonts (the usual "font mangling" an EPUB ships with), which
     * the resource chain handles; any other algorithm means the text itself is encrypted.
     */
    private fun isDrmProtected(zip: ZipFile): Boolean {
        val entries = zip.entries().asSequence().map { it.name }.toSet()
        if ("META-INF/rights.xml" in entries) return true
        if ("META-INF/sinf.xml" in entries) return true
        if (entries.any { it.endsWith(".lcpl") || it.equals("META-INF/license.lcpl", ignoreCase = true) }) return true
        val encryption = readEntry(zip, "META-INF/encryption.xml", MAX_XML_BYTES) ?: return false
        val text = encryption.decodeToString()
        if (!text.contains("<EncryptedData", ignoreCase = true)) return false
        // Font obfuscation is the only algorithm an unencrypted EPUB legitimately carries.
        val algorithms = Regex("""Algorithm\s*=\s*"([^"]+)"""")
            .findAll(text)
            .map { it.groupValues[1] }
            .toList()
        return algorithms.any { algorithm ->
            !algorithm.contains("font", ignoreCase = true) &&
                !algorithm.contains("obfuscation", ignoreCase = true)
        }
    }

    /**
     * The single image of one spine page, or null when the page is not a bare image.
     *
     * Text is measured after parsing the HTML, so markup, entities and CSS do not count as content;
     * an SVG page is rejected because DIVINA renders bitmaps only.
     */
    private fun singlePageImage(spineHref: String, html: String): String? {
        val document = runCatching { Jsoup.parse(html) }.getOrNull() ?: return null
        val text = document.body()?.text()?.trim().orEmpty()
        if (text.length > MAX_PAGE_TEXT) return null
        val images = document.select("img[src]")
        if (images.size != 1) return null
        val src = images[0].attr("src").trim()
        if (src.isEmpty() || src.startsWith("http", ignoreCase = true) || src.startsWith("data:")) return null
        val href = combine(spineHref.substringBeforeLast('/', ""), src)
        return href.takeIf { it.substringAfterLast('.', "").lowercase() in IMAGE_EXTENSIONS }
    }

    // ---- Zip helpers ----

    /** Reads one entry, refusing anything over [limit] bytes instead of buffering it. */
    private fun readEntry(zip: ZipFile, path: String, limit: Int): ByteArray? {
        val safe = safePath(path) ?: return null
        val entry = zip.getEntry(safe) ?: zip.entries().asSequence().firstOrNull { candidate ->
            !candidate.isDirectory && EpubHref.normalize(candidate.name).lowercase() == safe.lowercase()
        } ?: return null
        if (entry.size > limit) {
            AppLog.w(TAG, "entry ${entry.name} is larger than the limit")
            return null
        }
        return runCatching {
            zip.getInputStream(entry).use { input ->
                val buffer = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(64 * 1024)
                var total = 0
                while (true) {
                    val read = input.read(chunk)
                    if (read < 0) break
                    total += read
                    if (total > limit) return@use null
                    buffer.write(chunk, 0, read)
                }
                buffer.toByteArray()
            }
        }.getOrNull()
    }

    /** Normalized archive path, or null when it is empty, absolute or escapes the archive root. */
    private fun safePath(path: String): String? {
        val normalized = EpubHref.normalize(path.replace('\\', '/'))
        if (normalized.isEmpty()) return null
        if (normalized.startsWith("../") || normalized == ".." || normalized.contains("/../")) return null
        return normalized
    }

    private fun combine(baseDir: String, href: String): String {
        val path = EpubHref.normalize(href)
        val base = EpubHref.normalize(baseDir)
        return if (base.isEmpty()) path else EpubHref.normalize("$base/$path")
    }

    /**
     * Pull parser with entity expansion disabled. A document that declares a DOCTYPE is refused
     * outright: it is the one shape that turns a metadata read into an entity/XXE attack, and no
     * legitimate EPUB needs one.
     */
    private fun parserFor(raw: ByteArray): XmlPullParser? = runCatching {
        val text = raw.decodeToString()
        if (text.contains("<!DOCTYPE", ignoreCase = true)) return null
        val factory = XmlPullParserFactory.newInstance().apply {
            isNamespaceAware = true
            setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
        }
        factory.newPullParser().apply {
            setInput(java.io.StringReader(text))
        }
    }.getOrNull()

    private fun XmlPullParser.attributeValue(name: String): String? {
        for (index in 0 until attributeCount) {
            val attribute = getAttributeName(index)
            if (attribute.equals(name, ignoreCase = true) || attribute.substringAfter(':').equals(name, ignoreCase = true)) {
                return getAttributeValue(index)
            }
        }
        return null
    }

    private const val TAG = "LocalEpub"
}
