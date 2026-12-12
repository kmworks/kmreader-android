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
 *
 * version 4 makes those lists editable: a list row records whether the file or the user owns it
 * (`origin`, `deleted`) and a member row whether the user added or removed it. The defaults describe
 * v3 rows exactly — everything was derived from a file — so the migration only adds columns.
 *
 * version 6 persists a comic EPUB's page list (`local_books.comicPagesJson`). It is null for every
 * pre-v6 row, which is exactly the "not analysed yet" state the one-time Divina backfill looks for.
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
    version = 6,
    exportSchema = true,
)
abstract class LocalLibraryDatabase : RoomDatabase() {
    abstract fun catalogDao(): LocalCatalogDao
    abstract fun importJobDao(): LocalImportJobDao
}
