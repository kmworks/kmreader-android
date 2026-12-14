package com.kmworks.kmreader.core.mangatranslation

import com.kmworks.kmreader.core.mangatranslation.inference.TfliteTextRecognizer
import com.kmworks.kmreader.core.mangatranslation.inference.TextRecognizer
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * DI bindings for the translation pipeline.
 *
 * [TextRecognizer] is the LiteRT manga-ocr recognizer (Apache-2.0, same upstream as the iOS CoreML
 * models). Models are downloaded on demand through [com.kmworks.kmreader.core.mangatranslation.inference.ModelManager];
 * before they are present, [TfliteTextRecognizer] surfaces a readable "model not downloaded" error
 * instead of crashing. The detector binding lives in its own module.
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class MangaTranslationModule {
    @Binds
    @Singleton
    abstract fun bindTextRecognizer(impl: TfliteTextRecognizer): TextRecognizer
}
