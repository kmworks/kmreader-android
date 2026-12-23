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

    /**
     * One spine document is kilobytes; anything larger is not a comic page. The limit is per page,
     * not a running budget: Komga and iOS impose none, and a cumulative budget made a long book fail
     * near its last pages depending on how large the preceding XHTML happened to be.
     */
    private const val MAX_PAGE_BYTES = 4 * 1024 * 1024

    /**
     * Body text a comic page may still carry, matching Komga's default
     * `komga.epub-divina-letter-count-threshold` (15) — the value iOS' `LocalEpubDivinaAnalyzer` also
     * uses. A page above it is prose, and the DIVINA reader cannot render prose.
     */
    private const val MAX_PAGE_TEXT = 15

    private const val CONTAINER_PATH = "META-INF/container.xml"

    /** One spine entry: what the reading order points at, and how it is encoded. */
    data class SpineItem(val href: String, val mediaType: String)

    /**
     * One page of a comic EPUB: the archive entry a page extractor reads and the media type the
     * reader decodes it as. Persisted on the book row, so neither routing nor reading has to run the
     * heuristic again.
     */
    data class ComicPage(val href: String, val mediaType: String)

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
        /** Normalized `href` → declared media type, so a page image can be checked against the manifest. */
        val manifestMediaTypes: Map<String, String> = emptyMap(),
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
     * The page list of a comic EPUB, else an empty list.
     *
     * The test is Komga's divina detection (`EpubExtractor.getDivinaPages`) as iOS'
     * `LocalEpubDivinaAnalyzer` mirrors it: every spine item is one page — either the item is
     * itself an image, or its XHTML document carries at most [MAX_PAGE_TEXT] characters of body
     * text and points at image(s) the manifest declares as raster images and the archive holds. A
     * single prose page disqualifies the whole file. Pages may repeat an image (KCC emits the same
     * one twice); each page is deduplicated and the total must equal the spine length, which is
     * Komga's rule, not "exactly one image per page". Anything else (a novel, a picture book with
     * captions, an SVG page the DIVINA reader cannot decode) keeps the EPUB reader.
     */
    fun comicPages(file: File): List<ComicPage> = runCatching {
        ZipFile(file).use { zip ->
            val pkg = parseFromZip(zip) ?: return@use emptyList()
            if (pkg.drmProtected || pkg.spine.isEmpty()) return@use emptyList()
            val archive = archiveEntries(zip)
            if (archive.isEmpty()) return@use emptyList()
            // Two spine entries for one document are not two pages: the page count would no longer
            // match the spine, and Komga's detector gives up in exactly that case.
            if (pkg.spine.distinctBy { it.href }.size != pkg.spine.size) return@use emptyList()

            val pages = ArrayList<List<String>>(pkg.spine.size)
            for (item in pkg.spine) {
                val entryName = archive[lookupKey(item.href)] ?: return@use emptyList()
                if (item.mediaType.startsWith("image", ignoreCase = true)) {
                    // A spine item that is itself an image is one page, with no XHTML in between.
                    if (isSvg(item.mediaType)) return@use emptyList()
                    pages += listOf(entryName)
                    continue
                }
                val data = readEntry(zip, item.href, MAX_PAGE_BYTES) ?: return@use emptyList()
                pages += pageImages(item.href, data.decodeToString(), archive, pkg)
                    ?: return@use emptyList()
            }
            val hrefs = pages.flatMap { page -> page.distinct() }
            if (hrefs.size != pkg.spine.size) return@use emptyList()

            val comic = ArrayList<ComicPage>(hrefs.size)
            for (href in hrefs) {
                val mediaType = pkg.manifestMediaTypes[lookupKey(href)] ?: return@use emptyList()
                if (!mediaType.startsWith("image/", ignoreCase = true) || isSvg(mediaType)) {
                    return@use emptyList()
                }
                comic += ComicPage(href = href, mediaType = mediaType)
            }
            comic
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

        val seriesTitle = calibreSeries.ifBlank { seriesFromCollections?.first.orEmpty() }
        return Package(
            title = title,
            authors = authors.distinct(),
            publisher = publisher,
            language = language,
            summary = summary,
            seriesTitle = seriesTitle,
            // Calibre writes series_index=1 even for a book with no series. That default is not a
            // volume number and must not make every unrelated EPUB sort as volume 1 (iOS #1456).
            seriesNumber = if (seriesTitle.isBlank()) {
                ""
            } else {
                calibreIndex.ifBlank { seriesFromCollections?.second.orEmpty() }
            },
            coverHref = cover,
            readingProgression = readingProgression,
            spine = spine,
            manifestMediaTypes = items.values.associate { lookupKey(it.href) to it.mediaType },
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
     * The archive entries one spine document points at, or null when the page is not a comic page.
     *
     * Text is measured after parsing the document, so markup, entities and CSS do not count as
     * content — the same measurement iOS makes. An `<img>` and an `<svg><image xlink:href>` both
     * point at a page image (compositors emit either); every referenced image still has to be
     * declared as a raster image in the manifest and present in the archive, and SVG is refused
     * because DIVINA decodes bitmaps only.
     */
    private fun pageImages(
        spineHref: String,
        html: String,
        archive: Map<String, String>,
        pkg: Package,
    ): List<String>? {
        val document = runCatching { Jsoup.parse(html) }.getOrNull() ?: return null
        val text = document.body().text()
        if (text.length > MAX_PAGE_TEXT) return null
        val pageDir = spineHref.substringBeforeLast('/', "")
        val sources = ArrayList<String>()
        for (image in document.select("img[src]")) sources += image.attr("src")
        for (image in document.select("svg > image")) sources += image.attr("xlink:href")
        val resolved = sources.asSequence()
            .map { it.trim() }
            .filter {
                it.isNotEmpty() &&
                    !it.startsWith("http://", ignoreCase = true) &&
                    !it.startsWith("https://", ignoreCase = true) &&
                    !it.startsWith("data:", ignoreCase = true)
            }
            .map { combine(pageDir, it) }
            .distinct()
            .toList()
        for (href in resolved) {
            val mediaType = pkg.manifestMediaTypes[lookupKey(href)] ?: return null
            if (!mediaType.startsWith("image/", ignoreCase = true) || isSvg(mediaType)) return null
            if (archive[lookupKey(href)] == null) return null
        }
        return resolved
    }

    private fun isSvg(mediaType: String): Boolean = mediaType.equals("image/svg+xml", ignoreCase = true)

    /** Every archive entry by normalized path, keeping the original name for exact extraction. */
    private fun archiveEntries(zip: ZipFile): Map<String, String> {
        val index = HashMap<String, String>()
        for (entry in zip.entries()) {
            if (entry.isDirectory) continue
            val key = lookupKey(entry.name)
            if (key.isNotEmpty() && key !in index) index[key] = entry.name
        }
        return index
    }

    private fun lookupKey(path: String): String = EpubHref.normalize(path).lowercase()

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

    /**
     * Resolves [href] against [baseDir] the way iOS' `LocalEpubXMLSupport.resolveHref` and Komga's
     * `Path.resolve` do: join first, normalize once.
     *
     * Normalizing the href on its own first loses its meaning: `../images/1.jpg` became
     * `images/1.jpg`, which was then appended to the page directory and no longer named the
     * manifest entry. A comic EPUB stores pages under `text/` and images under `images/`, so that
     * one ordering difference made the detection fail for every such file.
     */
    private fun combine(baseDir: String, href: String): String {
        val raw = href.replace('\\', '/').trim()
        if (raw.isEmpty()) return ""
        // A root-relative href is resolved against the archive root, never against the OPF directory.
        if (raw.startsWith("/")) return EpubHref.normalize(raw)
        val base = EpubHref.normalize(baseDir)
        return EpubHref.normalize(if (base.isEmpty()) raw else "$base/$raw")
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
            // Not every pull parser implements this feature (the JVM one used by unit tests does
            // not); the DOCTYPE refusal above is the actual guard, this is defence in depth.
            runCatching { setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false) }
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
