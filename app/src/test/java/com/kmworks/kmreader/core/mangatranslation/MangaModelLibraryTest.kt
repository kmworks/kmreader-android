package com.kmworks.kmreader.core.mangatranslation

import com.kmworks.kmreader.core.mangatranslation.inference.BuiltInModels
import com.kmworks.kmreader.core.mangatranslation.inference.MangaModelLibrary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MangaModelLibraryTest {
    @Test
    fun `only downloaded models of the requested role are selectable`() {
        val ready = setOf(BuiltInModels.RECOGNIZER_ID)
        assertNull(MangaModelLibrary.selectedModel(null, "detector") { it.id in ready })
        assertEquals(
            BuiltInModels.RECOGNIZER_ID,
            MangaModelLibrary.selectedModel(null, "recognizer") { it.id in ready }?.id,
        )
    }

    @Test
    fun `explicit downloaded selection wins and deleted selection falls back`() {
        val ready = setOf(BuiltInModels.RECOGNIZER_ID, BuiltInModels.KEMOLATE_ID)
        assertEquals(
            BuiltInModels.KEMOLATE_ID,
            MangaModelLibrary.selectedModel(BuiltInModels.KEMOLATE_ID, "recognizer") { it.id in ready }?.id,
        )
        assertEquals(
            BuiltInModels.RECOGNIZER_ID,
            MangaModelLibrary.selectedModel(BuiltInModels.KEMOLATE_ID, "recognizer") {
                it.id == BuiltInModels.RECOGNIZER_ID
            }?.id,
        )
    }
}
