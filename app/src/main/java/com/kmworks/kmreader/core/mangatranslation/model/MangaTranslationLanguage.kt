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

    /** iOS common languages plus explicit Simplified/Traditional Chinese variants (42 entries). */
    val COMMON_LANGUAGE_CODES = listOf(
        "en", "zh", "zh-CN", "zh-TW", "ja", "ko", "fr", "de", "es", "it", "pt", "ru",
        "ar", "th", "vi", "hi", "tr", "pl", "nl", "sv", "da", "fi",
        "no", "cs", "hu", "ro", "el", "he", "id", "ms", "uk", "bg",
        "hr", "sk", "sl", "et", "lv", "lt", "mt", "ga", "cy", "is",
    )

    /** Localized display name for a language tag (iOS displayName), JVM-friendly. */
    fun displayName(code: String, locale: Locale = Locale.getDefault()): String {
        if (code.isBlank()) return code
        when (normalized(code)?.lowercase()) {
            "zh-cn", "zh-hans" -> return if (primaryCode(locale.toLanguageTag()) == "zh") {
                if (locale.country in setOf("TW", "HK", "MO")) "中文（簡體）" else "中文（简体）"
            } else {
                "Chinese (Simplified)"
            }
            "zh-tw", "zh-hk", "zh-mo", "zh-hant" -> return if (primaryCode(locale.toLanguageTag()) == "zh") {
                if (locale.country in setOf("TW", "HK", "MO")) "中文（繁體）" else "中文（繁体）"
            } else {
                "Chinese (Traditional)"
            }
        }
        val localeForCode = Locale.forLanguageTag(code.replace('_', '-'))
        if (localeForCode.language.isEmpty()) return code
        return localeForCode.getDisplayName(locale).ifBlank { code }
    }

    /**
     * Picker catalogue (iOS pickerCodes): the common languages plus the device target plus the currently
     * selected language, de-duplicated and sorted by localized display name.
     */
    fun pickerCodes(currentLanguage: String? = null, locale: Locale = Locale.getDefault()): List<String> {
        val codes = COMMON_LANGUAGE_CODES.toMutableSet()
        pickerVariant(systemTarget(locale)).let(codes::add)
        normalized(currentLanguage)?.let { codes.add(pickerVariant(it)) }
        return codes.sortedBy { displayName(it, locale).lowercase() }
    }

    /** Collapse legacy/generic/script Chinese selections into the two visible picker options. */
    private fun pickerVariant(language: String): String {
        val normalized = normalized(language) ?: return "zh-CN"
        if (primaryCode(normalized) != "zh") return normalized
        val lower = normalized.lowercase()
        return if (lower == "zh-tw" || lower == "zh-hk" || lower == "zh-mo" || lower.contains("hant")) {
            "zh-TW"
        } else {
            "zh-CN"
        }
    }
}
