package com.kmworks.kmreader.core.mangatranslation.data

import androidx.room.Database
import androidx.room.RoomDatabase

/**
 * Separate database for manga translation results.
 *
 * Deliberately not part of [com.kmworks.kmreader.core.db.KmReaderDatabase]: that database is a
 * disposable catalog cache with a destructive-migration fallback, while translation rows are user
 * data that must survive an app update. Keeping them apart also means adding this feature cannot
 * bump the catalog schema version or invalidate anyone's offline shelf.
 */
@Database(
    entities = [PageTranslationEntity::class, PageTranslationAccessEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class TranslationDatabase : RoomDatabase() {
    abstract fun translationCacheDao(): TranslationCacheDao
}
