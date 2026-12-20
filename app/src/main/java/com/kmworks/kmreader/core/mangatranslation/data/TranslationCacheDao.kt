package com.kmworks.kmreader.core.mangatranslation.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query

/**
 * Persisted translation result for one page variant. The whole [PageTranslation] JSON is stored as a
 * string so adding a field needs no schema migration — the [key] already carries every input that can
 * invalidate it (see [com.kmworks.kmreader.core.mangatranslation.model.PageTranslationKey]).
 *
 * Translations are treated as user data (like jedzqer and unlike the byok extension): changing a model
 * or provider does not silently delete them. Instead a new key is computed and the old row is simply
 * no longer read; an explicit "retranslate" writes a fresh row under the new key.
 */
@Entity(tableName = "page_translations")
data class PageTranslationEntity(
    @PrimaryKey val key: String,
    val instanceKey: String,
    val bookId: String,
    val pageNumber: Int,
    val json: String,
    val createdAtMs: Long,
)

/** Last access stamp per page, used by the LRU eviction that keeps the table bounded. */
@Entity(tableName = "page_translation_access")
data class PageTranslationAccessEntity(
    @PrimaryKey val key: String,
    val lastAccessMs: Long,
)

@Dao
interface TranslationCacheDao {
    @Query("SELECT json FROM page_translations WHERE key = :key")
    suspend fun get(key: String): String?

    @Query("SELECT * FROM page_translations WHERE key IN (:keys)")
    suspend fun getMany(keys: List<String>): List<PageTranslationEntity>

    @Query(
        """
        INSERT INTO page_translations(key, instanceKey, bookId, pageNumber, json, createdAtMs)
        VALUES(:key, :instanceKey, :bookId, :pageNumber, :json, :createdAtMs)
        ON CONFLICT(key) DO UPDATE SET
            json = excluded.json,
            createdAtMs = excluded.createdAtMs
        """,
    )
    suspend fun put(
        key: String,
        instanceKey: String,
        bookId: String,
        pageNumber: Int,
        json: String,
        createdAtMs: Long,
    )

    @Query("DELETE FROM page_translations WHERE key = :key")
    suspend fun delete(key: String)

    @Query("DELETE FROM page_translations WHERE instanceKey = :instanceKey")
    suspend fun deleteInstance(instanceKey: String)

    /** Keys older than [cutoffMs], oldest first, for bounded LRU eviction. */
    @Query(
        """
        SELECT t.key FROM page_translations t
        LEFT JOIN page_translation_access a ON t.key = a.key
        WHERE COALESCE(a.lastAccessMs, t.createdAtMs) < :cutoffMs
        ORDER BY COALESCE(a.lastAccessMs, t.createdAtMs) ASC
        """,
    )
    suspend fun staleKeys(cutoffMs: Long): List<String>

    /** Number of cached pages, for the eviction watermark. */
    @Query("SELECT COUNT(*) FROM page_translations")
    suspend fun count(): Int

    /** Delete a batch of keys (Room rewrites IN clauses via a @Query with a list parameter). */
    @Query("DELETE FROM page_translations WHERE key IN (:keys)")
    suspend fun deleteMany(keys: List<String>)

    @Query("DELETE FROM page_translation_access WHERE key IN (:keys)")
    suspend fun deleteAccessMany(keys: List<String>)

    @Query(
        """
        INSERT INTO page_translation_access(key, lastAccessMs) VALUES(:key, :nowMs)
        ON CONFLICT(key) DO UPDATE SET lastAccessMs = excluded.lastAccessMs
        """,
    )
    suspend fun touch(key: String, nowMs: Long)
}
