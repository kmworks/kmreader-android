package com.kmworks.kmreader.ui.settings

import com.kmworks.kmreader.ui.theme.AppUiStyle
import org.junit.Assert.assertEquals
import org.junit.Test

class UiStyleTest {

    @Test
    fun restoresSupportedStyles() {
        assertEquals(AppUiStyle.Material, AppUiStyle.fromStoredValue("material"))
        assertEquals(AppUiStyle.Miuix, AppUiStyle.fromStoredValue("miuix"))
    }

    @Test
    fun missingAndUnknownValuesKeepTheExistingMaterialAppearance() {
        assertEquals(AppUiStyle.Material, AppUiStyle.fromStoredValue(null))
        assertEquals(AppUiStyle.Material, AppUiStyle.fromStoredValue(""))
        assertEquals(AppUiStyle.Material, AppUiStyle.fromStoredValue("hyperos"))
    }
}
