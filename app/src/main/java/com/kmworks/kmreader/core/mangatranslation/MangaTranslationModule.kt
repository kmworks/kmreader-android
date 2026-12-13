package com.kmworks.kmreader.core.mangatranslation

import com.kmworks.kmreader.core.mangatranslation.inference.TextRecognizer
import com.kmworks.kmreader.core.mangatranslation.inference.UnavailableTextRecognizer
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * DI bindings for the translation pipeline.
 *
 * [TextRecognizer] is bound to the unavailable placeholder until the TFLite manga-ocr decoder lands;
 * swapping in the real implementation is a one-line change here.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class MangaTranslationModule {
    @Binds
    @Singleton
    abstract fun bindTextRecognizer(impl: UnavailableTextRecognizer): TextRecognizer
}
