package com.kmworks.kmreader.core.mangatranslation

import android.content.Context
import androidx.annotation.StringRes
import com.kmworks.kmreader.R
import java.io.IOException

/** A failure whose user-facing message is resolved from string resources. */
interface LocalizedFailure {
    @get:StringRes val messageRes: Int
    val messageArgs: List<Any?>
}

/** Deferred resource-backed message, used as an argument of another [LocalizedFailure]. */
data class LocalizedText(@StringRes val resId: Int, val args: List<Any?> = emptyList())

/** User-facing failure from detection, OCR or model management. */
class MangaTranslationException(
    @StringRes override val messageRes: Int,
    override val messageArgs: List<Any?> = emptyList(),
    cause: Throwable? = null,
) : IllegalStateException("MangaTranslationError(res=$messageRes, args=$messageArgs)", cause), LocalizedFailure

/** Model download/write failure; still an [IOException] for the download state machine. */
class ModelDownloadException(
    @StringRes override val messageRes: Int,
    override val messageArgs: List<Any?> = emptyList(),
    cause: Throwable? = null,
) : IOException("MangaTranslationError(res=$messageRes, args=$messageArgs)", cause), LocalizedFailure

/** Extract a caught error as a format argument that the UI will localize with its own Context. */
fun Throwable.asLocalizedArgument(): Any = when (this) {
    is LocalizedFailure -> LocalizedText(messageRes, messageArgs)
    else -> message ?: LocalizedText(R.string.manga_translation_error_unknown)
}

/**
 * Resolve [error] to a user-visible string at the UI boundary.
 * Core code only passes resource ids through, so the active app locale applies.
 */
fun Context.localizedFailureMessage(
    error: Throwable,
    @StringRes fallbackRes: Int = R.string.manga_translation_error_unknown,
): String = when (error) {
    is LocalizedFailure -> resolveLocalizedText(LocalizedText(error.messageRes, error.messageArgs))
    else -> error.message ?: getString(fallbackRes)
}

private fun Context.resolveLocalizedText(text: LocalizedText): String {
    val args: Array<Any> = text.args.map { arg ->
        when (arg) {
            is LocalizedText -> resolveLocalizedText(arg)
            else -> arg ?: ""
        }
    }.toTypedArray()
    return getString(text.resId, *args)
}
