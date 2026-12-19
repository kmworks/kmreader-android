package com.kmworks.kmreader.core.epub

import java.time.Instant
import kotlin.math.abs

/** What the reader should do with one successful remote progression check. */
internal enum class EpubRemoteProgressAction {
    /** No device position exists, so the first restorable server position may be restored. */
    RESTORE,

    /** A different, strictly newer server position needs an explicit user choice. */
    OFFER,

    /** Missing, older, identical, invalid or unmappable progress leaves the device position alone. */
    IGNORE,
}

/**
 * Pure decision rules for the one remote progression check made when an EPUB opens.
 *
 * Automatic restoration is limited to a reader with no device position. Once a device position
 * exists, only a strictly newer and genuinely different locator is offered; an href outside the
 * current spine is ignored rather than being mistaken for chapter zero (iOS PR #1406 parity).
 */
internal fun resolveEpubRemoteProgressAction(
    local: EpubProgressionDto?,
    remote: EpubProgressionDto,
    chapters: List<EpubChapter>,
): EpubRemoteProgressAction {
    if (chapters.none { EpubHref.matches(it.href, remote.locator.href) }) {
        return EpubRemoteProgressAction.IGNORE
    }
    if (local == null) return EpubRemoteProgressAction.RESTORE
    val remoteModified = remote.modified.instantMillisOrNull() ?: return EpubRemoteProgressAction.IGNORE
    val localModified = local.modified.instantMillisOrNull() ?: return EpubRemoteProgressAction.IGNORE
    if (remoteModified <= localModified) return EpubRemoteProgressAction.IGNORE
    return if (sameEpubResumePosition(local, remote)) {
        EpubRemoteProgressAction.IGNORE
    } else {
        EpubRemoteProgressAction.OFFER
    }
}

internal fun EpubProgressionDto.modifiedInstantMillisOrNull(): Long? = modified.instantMillisOrNull()

private fun String.instantMillisOrNull(): Long? = try {
    Instant.parse(this).toEpochMilli()
} catch (_: Exception) {
    null
}

private fun sameEpubResumePosition(left: EpubProgressionDto, right: EpubProgressionDto): Boolean {
    if (!EpubHref.matches(left.locator.href, right.locator.href)) return false
    val leftFraction = left.locator.locations?.progression ?: 0f
    val rightFraction = right.locator.locations?.progression ?: 0f
    return abs(leftFraction - rightFraction) < 0.000_001f
}
