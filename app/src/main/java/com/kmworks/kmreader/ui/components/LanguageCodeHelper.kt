package com.kmworks.kmreader.ui.components

import java.util.Locale

/** The same options, in the same order, as iOS LanguageCodeHelper.commonLanguageCodes. */
internal val commonLanguageCodes = listOf(
    "en", "zh", "ja", "ko", "fr", "de", "es", "it", "pt", "ru",
    "ar", "th", "vi", "hi", "tr", "pl", "nl", "sv", "da", "fi",
    "no", "cs", "hu", "ro", "el", "he", "id", "ms", "uk", "bg",
    "hr", "sk", "sl", "et", "lv", "lt", "mt", "ga", "cy", "is",
)

/** Empty means no language, matching the leading None row in the iOS LanguagePicker. */
internal val languagePickerOptions = listOf("") + commonLanguageCodes

/**
 * Localized display name for a BCP 47 language tag (mirrors iOS LanguageCodeHelper).
 *
 * Komga stores the original tag, including locale identifiers that use underscores. Only the label
 * changes with the app locale; callers must keep submitting the original metadata value.
 */
internal fun languageDisplayName(code: String, displayLocale: Locale): String {
    if (code.isBlank()) return code
    val identifier = code.replace('_', '-')
    val locale = Locale.forLanguageTag(identifier)
    if (locale.language.isEmpty()) return code
    return locale.getDisplayName(displayLocale).ifBlank { code }
}
