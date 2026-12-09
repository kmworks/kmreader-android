package com.kmworks.kmreader.ui.components

import android.content.Context
import com.kmworks.kmreader.R

private val komgaErrorCodeShape = Regex("""ERR_\d{4}""")

/**
 * Mirrors iOS `KomgaErrorCodeFormatter.localizedMessage(for:)`: replace every known Komga error
 * code in the server's message, leave unknown codes verbatim, and suppress null or empty messages.
 */
internal object KomgaErrorCodeFormatter {

    fun localizedMessage(context: Context, message: String?): String? =
        replaceKomgaErrorCodes(message) { code ->
            val stringResource = when (code) {
                "ERR_1000" -> R.string.komga_error_1000
                "ERR_1001" -> R.string.komga_error_1001
                "ERR_1002" -> R.string.komga_error_1002
                "ERR_1003" -> R.string.komga_error_1003
                "ERR_1004" -> R.string.komga_error_1004
                "ERR_1005" -> R.string.komga_error_1005
                "ERR_1006" -> R.string.komga_error_1006
                "ERR_1007" -> R.string.komga_error_1007
                "ERR_1008" -> R.string.komga_error_1008
                "ERR_1009" -> R.string.komga_error_1009
                "ERR_1015" -> R.string.komga_error_1015
                "ERR_1016" -> R.string.komga_error_1016
                "ERR_1017" -> R.string.komga_error_1017
                "ERR_1018" -> R.string.komga_error_1018
                "ERR_1019" -> R.string.komga_error_1019
                "ERR_1020" -> R.string.komga_error_1020
                "ERR_1021" -> R.string.komga_error_1021
                "ERR_1022" -> R.string.komga_error_1022
                "ERR_1023" -> R.string.komga_error_1023
                "ERR_1024" -> R.string.komga_error_1024
                "ERR_1025" -> R.string.komga_error_1025
                "ERR_1026" -> R.string.komga_error_1026
                "ERR_1027" -> R.string.komga_error_1027
                "ERR_1028" -> R.string.komga_error_1028
                "ERR_1029" -> R.string.komga_error_1029
                "ERR_1030" -> R.string.komga_error_1030
                "ERR_1031" -> R.string.komga_error_1031
                "ERR_1032" -> R.string.komga_error_1032
                "ERR_1033" -> R.string.komga_error_1033
                "ERR_1034" -> R.string.komga_error_1034
                "ERR_1035" -> R.string.komga_error_1035
                "ERR_1036" -> R.string.komga_error_1036
                "ERR_1037" -> R.string.komga_error_1037
                "ERR_1038" -> R.string.komga_error_1038
                "ERR_1039" -> R.string.komga_error_1039
                else -> null
            }
            stringResource?.let { context.getString(it) }
        }
}

/**
 * Pure replacement core shared with the Android resource adapter. The injected lookup keeps the
 * iOS matching semantics testable on the JVM without Android resources or Robolectric.
 */
internal fun replaceKomgaErrorCodes(
    message: String?,
    lookup: (String) -> String?,
): String? {
    if (message.isNullOrEmpty()) return null
    return komgaErrorCodeShape.replace(message) { match ->
        lookup(match.value) ?: match.value
    }
}
