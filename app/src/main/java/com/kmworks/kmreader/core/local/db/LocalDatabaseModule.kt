package com.kmworks.kmreader.core.local.db

import android.content.Context
import androidx.room.Room
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object LocalDatabaseModule {

    @Provides
    @Singleton
    fun provideLocalDatabase(@ApplicationContext context: Context): LocalLibraryDatabase =
        Room.databaseBuilder(context, LocalLibraryDatabase::class.java, "kmreader_local.db")
            // Deliberately no destructive fallback: a missing migration must fail loudly instead of
            // erasing the user's books, progress and bookmarks.
            .build()

    @Provides
    fun provideLocalCatalogDao(database: LocalLibraryDatabase): LocalCatalogDao = database.catalogDao()

    @Provides
    fun provideLocalImportJobDao(database: LocalLibraryDatabase): LocalImportJobDao = database.importJobDao()
}
