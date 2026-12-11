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
 *
 * version 3 adds the derived lists (`local_collections` + membership, `local_read_lists` +
 * membership). They are rebuilt from the books table on the next scan/import, so the migration only
 * creates empty tables: a stale list is impossible, and a fresh install and an upgraded one converge
 * on the same rows.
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
        LocalCollectionEntity::class,
        LocalCollectionSeriesEntity::class,
        LocalReadListEntity::class,
        LocalReadListBookEntity::class,
    ],
    version = 3,
    exportSchema = true,
)
abstract class LocalLibraryDatabase : RoomDatabase() {
    abstract fun catalogDao(): LocalCatalogDao
    abstract fun importJobDao(): LocalImportJobDao
}
