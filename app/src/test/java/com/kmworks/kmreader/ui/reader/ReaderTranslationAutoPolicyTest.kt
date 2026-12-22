package com.kmworks.kmreader.ui.reader

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderTranslationAutoPolicyTest {
    @Test
    fun `no book override inherits global enabled and automatic switches`() {
        assertTrue(resolveAutoTranslationEnabled(globallyEnabled = true, automatic = true, bookOverride = null))
        assertFalse(resolveAutoTranslationEnabled(globallyEnabled = true, automatic = false, bookOverride = null))
        assertFalse(resolveAutoTranslationEnabled(globallyEnabled = false, automatic = true, bookOverride = null))
    }

    @Test
    fun `book enabled overrides global automatic disabled`() {
        assertTrue(resolveAutoTranslationEnabled(globallyEnabled = true, automatic = false, bookOverride = true))
    }

    @Test
    fun `book enabled overrides both global switches disabled`() {
        assertTrue(resolveAutoTranslationEnabled(globallyEnabled = false, automatic = false, bookOverride = true))
    }

    @Test
    fun `book disabled overrides global automatic enabled`() {
        assertFalse(resolveAutoTranslationEnabled(globallyEnabled = true, automatic = true, bookOverride = false))
    }

    @Test
    fun `unresolved stored override blocks automatic scheduling`() {
        assertFalse(
            resolveAutoTranslationEnabled(
                globallyEnabled = true,
                automatic = true,
                bookOverride = null,
                overrideResolved = false,
            ),
        )
    }
}
