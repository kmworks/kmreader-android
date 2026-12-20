package com.kmworks.kmreader.core.mangatranslation.data

import com.kmworks.kmreader.core.mangatranslation.model.PageTranslation
import com.kmworks.kmreader.core.mangatranslation.model.PageTranslationKey
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Read/write access to cached page translations.
 *
 * Mirrors iOS `MangaTranslationStore`: a page is addressed by a composite [PageTranslationKey] whose
 * signature catches model/provider changes, so switching either simply stops matching old rows without
 * a destructive migration. Reads are LRU-touched; writes evict the oldest rows past [MAX_PAGES].
 */
@Singleton
class TranslationStore @Inject constructor(
    private val dao: TranslationCacheDao,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /** Read a cached translation, or null when missing or corrupt (a bad row must never crash the reader). */
    suspend fun get(key: PageTranslationKey): PageTranslation? {
        val cacheKey = key.cacheKey()
        val raw = dao.get(cacheKey) ?: return null
        val decoded = runCatching { json.decodeFromString<PageTranslation>(raw) }
            .getOrElse { e ->
                if (e is SerializationException) null else throw e
            }
        if (decoded != null) dao.touch(cacheKey, System.currentTimeMillis())
        return decoded
    }

    /** Read a batch of pages for prefetch; corrupt rows are skipped. Keyed by the caller's cache key. */
    suspend fun getMany(keys: List<PageTranslationKey>): Map<String, PageTranslation> {
        if (keys.isEmpty()) return emptyMap()
        val rows = dao.getMany(keys.map { it.cacheKey() }).associateBy { it.key }
        val now = System.currentTimeMillis()
        return buildMap {
            keys.forEach { key ->
                val entity = rows[key.cacheKey()] ?: return@forEach
                val decoded = runCatching { json.decodeFromString<PageTranslation>(entity.json) }.getOrNull()
                    ?: return@forEach
                put(key.cacheKey(), decoded)
                dao.touch(key.cacheKey(), now)
            }
        }
    }

    /** Persist a translation. Existing rows under the same key are replaced. */
    suspend fun put(key: PageTranslationKey, translation: PageTranslation) {
        val cacheKey = key.cacheKey()
        val raw = json.encodeToString(translation)
        dao.put(
            key = cacheKey,
            instanceKey = key.instanceKey,
            bookId = key.bookId,
            pageNumber = key.pageNumber,
            json = raw,
            createdAtMs = System.currentTimeMillis(),
        )
        dao.touch(cacheKey, System.currentTimeMillis())
        evictIfNeeded()
    }

    suspend fun delete(key: PageTranslationKey) {
        val cacheKey = key.cacheKey()
        dao.delete(cacheKey)
    }

    /** Drop every cached page of one instance (settings "clear translation cache"). */
    suspend fun clearInstance(instanceKey: String) = dao.deleteInstance(instanceKey)

    /** Keep the table bounded; oldest-last-accessed rows go first. */
    private suspend fun evictIfNeeded() {
        val total = dao.count()
        if (total <= MAX_PAGES) return
        val overflow = total - MAX_PAGES
        val cutoff = System.currentTimeMillis() - MAX_AGE_MS
        val victims = dao.staleKeys(cutoff).take(overflow)
        if (victims.isEmpty()) return
        dao.deleteMany(victims)
        dao.deleteAccessMany(victims)
    }

    companion object {
        private const val MAX_PAGES = 240
        private const val MAX_AGE_MS = 30L * 24 * 60 * 60 * 1000
    }
}
