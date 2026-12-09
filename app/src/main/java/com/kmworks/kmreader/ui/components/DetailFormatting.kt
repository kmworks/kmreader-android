package com.kmworks.kmreader.ui.components

import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * Created/modified timestamps use the same localized medium date as iOS formattedMediumDate.
 * Offset-aware values are converted to the device zone first; a plain LocalDate is kept as-is.
 * Malformed server input remains visible verbatim instead of being truncated into a fake date.
 */
internal fun formatDetailDate(
    value: String,
    locale: Locale = Locale.getDefault(),
    zone: ZoneId = ZoneId.systemDefault(),
): String {
    val instant = runCatching { OffsetDateTime.parse(value).toInstant() }.getOrNull()
        ?: runCatching { Instant.parse(value) }.getOrNull()
    val date = instant?.atZone(zone)?.toLocalDate()
        ?: runCatching { LocalDate.parse(value) }.getOrNull()
        ?: return value
    return date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale))
}
