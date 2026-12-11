package com.kmworks.kmreader.core.local.db

import androidx.room.Database
import androidx.room.RoomDatabase

/**
 * Durable user library database. It is physically separate from `kmreader_cache.db` because the
 * cache is allowed to be dropped on a schema mismatch while these rows are not.
 *
 * Rules:
 * - `exportSchema = true`; every version bump ships an explicit migration.
 * - never add `fallbackToDestructiveMigration` here.
 * - only an explicit "clear local library" user action may delete rows.
 *
 * version 2 added `local_sources.oneshotLibrary` (a linked folder can stop grouping by
 * sub-directory); the default reproduces the v1 rule, so no row needs rewriting.
 */
@Database(
    entities = [
        LocalSourceEntity::class,
        LocalSeriesEntity::class,
        LocalBookEntity::class,
        LocalBookFileEntity::class,
        LocalSeriesSourceEntity::class,
        LocalMetadataIndexEntity::class,
        LocalReadingProgressEntity::class,
        LocalEpubPositionEntity::class,
        LocalEpubBookmarkEntity::class,
        LocalImportJobEntity::class,
    ],
    version = 2,
    exportSchema = true,
)
abstract class LocalLibraryDatabase : RoomDatabase() {
    abstract fun catalogDao(): LocalCatalogDao
    abstract fun importJobDao(): LocalImportJobDao
}
