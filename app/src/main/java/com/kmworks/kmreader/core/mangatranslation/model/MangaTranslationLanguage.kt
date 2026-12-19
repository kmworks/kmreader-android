package com.kmworks.kmreader.core.mangatranslation.model

import java.util.Locale

/**
 * Language resolution and matching for manga translation, a port of iOS `MangaTranslationLanguage`.
 *
 * Pure and JVM-testable. The source language prefers the series' own language metadata over the
 * user's default; a page is NOT translated when source and target are the same language (including
 * variants — zh / zh-CN / zh-TW all share the primary code zh).
 */
object MangaTranslationLanguage {

    const val DEFAULT_SOURCE = "ja"

    /** Trim, unify `_` to `-`, empty -> null (iOS `normalized`). */
    fun normalized(language: String?): String? {
        val value = language?.trim()?.replace('_', '-').orEmpty()
        return value.ifEmpty { null }
    }

    /** Primary subtag before the first `-`, lowercased (iOS `primaryLanguageCode`). */
    fun primaryCode(language: String?): String? =
        normalized(language)?.split('-')?.firstOrNull()?.lowercase()

    /**
     * True when source and target share the primary language code, so translation is pointless.
     * Variants collapse: zh, zh-CN and zh-TW all match; ja vs zh does not.
     */
    fun isSameLanguage(source: String?, target: String?): Boolean {
        val sourceCode = primaryCode(source) ?: return false
        val targetCode = primaryCode(target) ?: return false
        return sourceCode == targetCode
    }

    /**
     * Resolve the source language: series metadata wins, then the user's default, then Japanese.
     * (iOS resolvedLanguages: metadata.sourceLanguage ?? preferences.sourceLanguage ?? defaultSource.)
     */
    fun resolveSource(seriesLanguage: String?, preferenceSource: String?): String =
        normalized(seriesLanguage) ?: normalized(preferenceSource) ?: DEFAULT_SOURCE

    /** Resolve the target language: user preference, else the device locale (iOS systemTarget). */
    fun resolveTarget(preferenceTarget: String?, deviceLocale: Locale = Locale.getDefault()): String =
        normalized(preferenceTarget) ?: systemTarget(deviceLocale)

    /** Device target language with an optional 4-letter script subtag preserved (iOS systemTarget). */
    fun systemTarget(locale: Locale = Locale.getDefault()): String {
        val identifier = normalized(locale.toLanguageTag()) ?: "en"
        val components = identifier.split('-')
        val language = components.firstOrNull() ?: "en"
        if (components.size > 1 && components[1].length == 4 && components[1].all { it.isLetter() }) {
            return "$language-${components[1]}"
        }
        return language
    }

    /** Vertical typesetting reads naturally only for Chinese and Japanese (iOS supportsVerticalLayout). */
    fun supportsVerticalLayout(language: String): Boolean =
        language.startsWith("ja") || language.startsWith("zh")
}
