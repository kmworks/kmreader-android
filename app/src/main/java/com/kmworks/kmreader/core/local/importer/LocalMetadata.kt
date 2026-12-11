package com.kmworks.kmreader.core.local.importer

import com.kmworks.kmreader.core.local.content.LocalBookFormat
import java.io.File
import java.io.InputStream
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

/**
 * The metadata a local import can recover on its own, stored as JSON on the book row.
 *
 * Deliberately a flat, serializable shape instead of a Komga DTO: the catalog is durable and must
 * keep decoding rows written by older builds, so the wire contract of a server does not belong here.
 */
@Serializable
data class LocalBookMetadata(
    val title: String = "",
    val seriesTitle: String = "",
    val number: String = "",
    val summary: String = "",
    val writers: List<String> = emptyList(),
    val genres: List<String> = emptyList(),
    val publisher: String = "",
    val year: Int? = null,
    /**
     * ComicInfo list fields, mapped exactly as Komga's `ComicInfoProvider` reads them: a
     * `<SeriesGroup>` makes the *series* a member of a collection, `<AlternateSeries>` and
     * `<StoryArc>` make the *book* a member of a read list, and each carries its own order number.
     * Defaults keep rows written by older builds decoding.
     */
    val seriesGroups: List<String> = emptyList(),
    val alternateSeries: String = "",
    val alternateNumber: String = "",
    val storyArcs: List<String> = emptyList(),
    val storyArcNumbers: List<String> = emptyList(),
)

/**
 * Series metadata the user edited on device (Komga's SERIES_METADATA equivalent). Null means "not
 * overridden": the derived value from the books still applies for that field.
 */
@Serializable
data class LocalSeriesMetadata(
    val title: String? = null,
    val summary: String? = null,
    val publisher: String? = null,
    val genres: List<String>? = null,
    val writers: List<String>? = null,
    val year: Int? = null,
) {
    /** Patch semantics: a non-null field wins, a null field keeps the previous override. */
    operator fun plus(patch: LocalSeriesMetadata): LocalSeriesMetadata = LocalSeriesMetadata(
        title = patch.title ?: title,
        summary = patch.summary ?: summary,
        publisher = patch.publisher ?: publisher,
        genres = patch.genres ?: genres,
        writers = patch.writers ?: writers,
        year = patch.year ?: year,
    )
}

/** JSON codec for [LocalBookMetadata]; unknown keys are ignored so older rows keep decoding. */
object LocalMetadataCodec {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun encodeSeries(metadata: LocalSeriesMetadata): String = json.encodeToString(metadata)

    fun decodeSeries(raw: String?): LocalSeriesMetadata =
        raw?.takeIf { it.isNotBlank() }
            ?.let { runCatching { json.decodeFromString<LocalSeriesMetadata>(it) }.getOrNull() }
            ?: LocalSeriesMetadata()

    fun decode(raw: String?): LocalBookMetadata =
        raw?.takeIf { it.isNotBlank() }
            ?.let { runCatching { json.decodeFromString<LocalBookMetadata>(it) }.getOrNull() }
            ?: LocalBookMetadata()

    fun encode(metadata: LocalBookMetadata): String = json.encodeToString(metadata)
}

/**
 * ComicInfo.xml reader (the de-facto CBZ metadata standard).
 *
 * Only the fields a shelf needs are read, and parsing is bounded: a document type declaration is
 * refused outright, so a crafted archive cannot make the parser expand entities or fetch anything.
 * A missing or malformed file is not an error — the import still succeeds with filename metadata.
 */
object ComicInfoParser {

    fun parse(file: File, mediaType: String): LocalBookMetadata? {
        if (!LocalBookFormat.isArchive(mediaType)) return null
        return readFromArchive(file)
    }

    /**
     * Parses `ComicInfo.xml` bytes already pulled out of an archive. A linked CBZ is indexed with a
     * single sequential pass, so it never has to be copied to disk just to read its metadata.
     */
    fun parse(bytes: ByteArray): LocalBookMetadata? = runCatching {
        parseStream(bytes.inputStream())
    }.getOrNull()

    private fun readFromArchive(file: File): LocalBookMetadata? = runCatching {
        java.util.zip.ZipFile(file).use { zip ->
            val entry = zip.entries().asSequence().firstOrNull { entry ->
                !entry.isDirectory && entry.name.substringAfterLast('/').equals("ComicInfo.xml", ignoreCase = true)
            } ?: return null
            zip.getInputStream(entry).use { parseStream(it) }
        }
    }.getOrNull()

    private fun parseStream(input: InputStream): LocalBookMetadata? {
        val factory = XmlPullParserFactory.newInstance().apply {
            isNamespaceAware = false
            setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
        }
        val parser = factory.newPullParser()
        parser.setInput(input, null)
        val values = mutableMapOf<String, String>()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                val name = parser.name
                if (name.equals("ComicInfo", ignoreCase = true)) {
                    // root: nothing to read
                } else if (name.lowercase() in knownFields) {
                    val text = parser.nextText().trim()
                    if (text.isNotEmpty()) values[name.lowercase()] = text
                }
            }
            event = parser.next()
        }
        if (values.isEmpty()) return null
        return LocalBookMetadata(
            title = values["title"].orEmpty(),
            seriesTitle = values["series"].orEmpty(),
            number = values["number"].orEmpty(),
            summary = values["summary"].orEmpty(),
            writers = values["writer"].orEmpty()
                .split(',', ';')
                .map { it.trim() }
                .filter { it.isNotEmpty() },
            genres = values["genre"].orEmpty()
                .split(',', ';')
                .map { it.trim() }
                .filter { it.isNotEmpty() },
            publisher = values["publisher"].orEmpty(),
            year = values["year"]?.toIntOrNull(),
            // Komga splits these on a comma only (its ComicInfoProvider reads a comma-separated
            // list), so a semicolon inside a group name stays part of the name here too.
            seriesGroups = values["seriesgroup"].splitList(),
            alternateSeries = values["alternateseries"].orEmpty(),
            alternateNumber = values["alternatenumber"].orEmpty(),
            storyArcs = values["storyarc"].splitList(),
            storyArcNumbers = values["storyarcnumber"].splitList(),
        )
    }

    private fun String?.splitList(): List<String> =
        this.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }

    private val knownFields = setOf(
        "title", "series", "number", "summary", "writer", "genre", "publisher", "year",
        "seriesgroup", "alternateseries", "alternatenumber", "storyarc", "storyarcnumber",
    )
}
