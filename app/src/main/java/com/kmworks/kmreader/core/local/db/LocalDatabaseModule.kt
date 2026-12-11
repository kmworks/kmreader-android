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

@Module
@InstallIn(SingletonComponent::class)
object LocalDatabaseModule {

    @Provides
    @Singleton
    fun provideLocalDatabase(@ApplicationContext context: Context): LocalLibraryDatabase =
        Room.databaseBuilder(context, LocalLibraryDatabase::class.java, "kmreader_local.db")
            // Deliberately no destructive fallback: a missing migration must fail loudly instead of
            // erasing the user's books, progress and bookmarks.
            .addMigrations(MIGRATION_1_2)
            .build()

    @Provides
    fun provideLocalCatalogDao(database: LocalLibraryDatabase): LocalCatalogDao = database.catalogDao()

    @Provides
    fun provideLocalImportJobDao(database: LocalLibraryDatabase): LocalImportJobDao = database.importJobDao()
}
