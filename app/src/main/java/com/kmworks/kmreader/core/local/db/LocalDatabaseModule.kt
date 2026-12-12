package com.kmworks.kmreader.core.local.db

import android.content.Context
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * v1 -> v2: a linked folder learns whether it groups by sub-directory.
 *
 * The default is `0`, the rule v1 rows were scanned with, so an existing folder keeps its series
 * and nothing has to be re-read.
 */
private val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "ALTER TABLE local_sources ADD COLUMN oneshotLibrary INTEGER NOT NULL DEFAULT 0",
        )
    }
}

/**
 * v2 -> v3: the derived lists (ComicInfo `SeriesGroup` / `AlternateSeries` / `StoryArc`).
 *
 * Only empty tables are created. Every row of them is a projection of `local_books`, and the first
 * scan or import after the upgrade rebuilds them, so nothing has to be back-filled here — and a list
 * that the files no longer declare can never survive the migration as a stale extra.
 */
private val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `local_collections` (
                `collectionId` TEXT NOT NULL,
                `name` TEXT NOT NULL,
                `ordered` INTEGER NOT NULL,
                `sourceKind` TEXT NOT NULL,
                `createdAtMs` INTEGER NOT NULL,
                `lastModifiedAtMs` INTEGER NOT NULL,
                PRIMARY KEY(`collectionId`)
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_local_collections_name` ON `local_collections` (`name`)")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `local_collection_series` (
                `collectionId` TEXT NOT NULL,
                `seriesId` TEXT NOT NULL,
                `sortNumber` REAL NOT NULL,
                PRIMARY KEY(`collectionId`, `seriesId`)
            )
            """.trimIndent(),
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_local_collection_series_seriesId`" +
                " ON `local_collection_series` (`seriesId`)",
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `local_read_lists` (
                `readListId` TEXT NOT NULL,
                `name` TEXT NOT NULL,
                `summary` TEXT NOT NULL,
                `ordered` INTEGER NOT NULL,
                `sourceKind` TEXT NOT NULL,
                `createdAtMs` INTEGER NOT NULL,
                `lastModifiedAtMs` INTEGER NOT NULL,
                PRIMARY KEY(`readListId`)
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_local_read_lists_name` ON `local_read_lists` (`name`)")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `local_read_list_books` (
                `readListId` TEXT NOT NULL,
                `bookId` TEXT NOT NULL,
                `sortNumber` REAL NOT NULL,
                PRIMARY KEY(`readListId`, `bookId`)
            )
            """.trimIndent(),
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_local_read_list_books_bookId`" +
                " ON `local_read_list_books` (`bookId`)",
        )
    }
}

/**
 * v3 -> v4: lists become editable.
 *
 * The added columns default to the v3 meaning — every list and every member came from a file — so no
 * row has to be rewritten, and a user's first edit simply starts writing `user` rows next to them.
 */
private val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE local_collections ADD COLUMN origin TEXT NOT NULL DEFAULT 'derived'")
        db.execSQL("ALTER TABLE local_collections ADD COLUMN deleted INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE local_collection_series ADD COLUMN origin TEXT NOT NULL DEFAULT 'derived'")
        db.execSQL("ALTER TABLE local_collection_series ADD COLUMN removed INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE local_read_lists ADD COLUMN origin TEXT NOT NULL DEFAULT 'derived'")
        db.execSQL("ALTER TABLE local_read_lists ADD COLUMN deleted INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE local_read_list_books ADD COLUMN origin TEXT NOT NULL DEFAULT 'derived'")
        db.execSQL("ALTER TABLE local_read_list_books ADD COLUMN removed INTEGER NOT NULL DEFAULT 0")
    }
}

/**
 * v4 -> v5: metadata becomes editable on device. The flag marks a row whose metadata the user
 * changed, so a later scan keeps the user's values instead of the file's.
 */
private val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE local_books ADD COLUMN metadataEdited INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE local_series ADD COLUMN metadataEdited INTEGER NOT NULL DEFAULT 0")
    }
}

/**
 * v5 -> v6: a comic EPUB keeps its detected page list.
 *
 * Every existing EPUB row gets `NULL`, the "not analysed" sentinel, so the one-time backfill
 * re-reads exactly the files imported before this detection existed and writes `"[]"` for the ones
 * that are not comics. Nothing else on the row changes.
 */
private val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE local_books ADD COLUMN comicPagesJson TEXT")
    }
}

@Module
@InstallIn(SingletonComponent::class)
object LocalDatabaseModule {

    @Provides
    @Singleton
    fun provideLocalDatabase(@ApplicationContext context: Context): LocalLibraryDatabase =
        Room.databaseBuilder(context, LocalLibraryDatabase::class.java, "kmreader_local.db")
            // Deliberately no destructive fallback: a missing migration must fail loudly instead of
            // erasing the user's books, progress and bookmarks.
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
            .build()

    @Provides
    fun provideLocalCatalogDao(database: LocalLibraryDatabase): LocalCatalogDao = database.catalogDao()

    @Provides
    fun provideLocalImportJobDao(database: LocalLibraryDatabase): LocalImportJobDao = database.importJobDao()
}
