package com.kmworks.kmreader.ui.theme

import androidx.compose.runtime.staticCompositionLocalOf

/** Android-only presentation variant; the routes and information architecture stay identical. */
enum class AppUiStyle(val storedValue: String) {
    Material("material"),
    Miuix("miuix"),
    ;

    companion object {
        val Default = Material

        fun fromStoredValue(value: String?): AppUiStyle =
            entries.firstOrNull { it.storedValue == value } ?: Default
    }
}

/** Rarely changes, so invalidating the whole style-aware subtree is intentional. */
val LocalAppUiStyle = staticCompositionLocalOf { AppUiStyle.Default }
