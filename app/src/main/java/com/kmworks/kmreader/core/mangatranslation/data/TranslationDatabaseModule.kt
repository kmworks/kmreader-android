package com.kmworks.kmreader.core.mangatranslation.data

import android.content.Context
import androidx.room.Room
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** Hilt wiring for the translation database. No destructive fallback: rows are user data. */
@Module
@InstallIn(SingletonComponent::class)
object TranslationDatabaseModule {

    @Provides
    @Singleton
    fun provideTranslationDatabase(@ApplicationContext context: Context): TranslationDatabase =
        Room.databaseBuilder(context, TranslationDatabase::class.java, "kmreader_translation.db")
            .build()

    @Provides
    fun provideTranslationCacheDao(database: TranslationDatabase): TranslationCacheDao =
        database.translationCacheDao()
}
