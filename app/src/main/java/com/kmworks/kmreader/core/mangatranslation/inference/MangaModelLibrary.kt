package com.kmworks.kmreader.core.mangatranslation.inference

import com.kmworks.kmreader.core.mangatranslation.model.MangaModelInfo

/** Role-aware selection over DOWNLOADED models, mirroring iOS MangaModelLibrary. */
object MangaModelLibrary {
    fun models(role: String): List<MangaModelInfo> = BuiltInModels.all.filter { it.role == role }

    /**
     * Explicit selection wins only while that package remains installed. Otherwise fall back to the
     * first downloaded package for the role (legacy installs predate explicit role selections).
     */
    fun selectedModel(
        selectedId: String?,
        role: String,
        isReady: (MangaModelInfo) -> Boolean,
    ): MangaModelInfo? {
        val downloaded = models(role).filter(isReady)
        return downloaded.firstOrNull { it.id == selectedId } ?: downloaded.firstOrNull()
    }
}
