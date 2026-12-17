package com.kmworks.kmreader.data

import android.os.Bundle
import androidx.compose.runtime.saveable.Saver

/**
 * Persists [Book] fields across process death for saved-state containers (the reader route and the
 * book a reader session has moved on to). All values are primitives and string arrays so the
 * bundle survives the platform's saved-state round trip without custom parcellables.
 */
internal fun Book.toSavedBundle(): Bundle = Bundle().apply {
    putInt("id", id)
    putString("number", number)
    putString("title", title)
    putString("seriesTitle", seriesTitle)
    putString("seriesDtoId", seriesDtoId)
    putFloat("hue", hue)
    putInt("pageCount", pageCount)
    if (progress != null) putFloat("progress", progress)
    putBoolean("oneshot", oneshot)
    putString("author", author)
    putString("mediaStatus", mediaStatus)
    putString("mediaType", mediaType)
    putBoolean("epubDivinaCompatible", epubDivinaCompatible)
    putBoolean("deleted", deleted)
    putStringArray("links", links.flatMap { listOf(it.first, it.second) }.toTypedArray())
    putStringArray("entityNames", notableEntities.map { it.name }.toTypedArray())
    putStringArray("entityKinds", notableEntities.map { it.kind }.toTypedArray())
    if (lastReadAtMs != null) putLong("lastReadAtMs", lastReadAtMs)
}

internal fun Bundle.toSavedBook(): Book {
    val links = getStringArray("links").orEmpty()
    val entityNames = getStringArray("entityNames").orEmpty()
    val entityKinds = getStringArray("entityKinds").orEmpty()
    return Book(
        id = getInt("id"),
        number = getString("number").orEmpty(),
        title = getString("title").orEmpty(),
        seriesTitle = getString("seriesTitle").orEmpty(),
        seriesDtoId = getString("seriesDtoId"),
        hue = getFloat("hue"),
        pageCount = getInt("pageCount"),
        progress = if (containsKey("progress")) getFloat("progress") else null,
        oneshot = getBoolean("oneshot"),
        author = getString("author"),
        mediaStatus = getString("mediaStatus") ?: "READY",
        mediaType = getString("mediaType").orEmpty(),
        epubDivinaCompatible = getBoolean("epubDivinaCompatible"),
        deleted = getBoolean("deleted"),
        links = links.toList().chunked(2).mapNotNull { pair ->
            if (pair.size == 2) pair[0] to pair[1] else null
        },
        notableEntities = entityNames.indices.mapNotNull { index ->
            entityKinds.getOrNull(index)?.let { kind -> NotableEntity(entityNames[index], kind) }
        },
        lastReadAtMs = if (containsKey("lastReadAtMs")) getLong("lastReadAtMs") else null,
    )
}

internal val BookSaver: Saver<Book, Bundle> = Saver(
    save = { it.toSavedBundle() },
    restore = { it.toSavedBook() },
)
