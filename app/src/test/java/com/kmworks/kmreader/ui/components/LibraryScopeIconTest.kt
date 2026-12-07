package com.kmworks.kmreader.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Menu
import com.kmworks.kmreader.core.settings.AppSettingsStore
import org.junit.Assert.assertSame
import org.junit.Test

class LibraryScopeIconTest {
    @Test
    fun allLibrariesUsesLines() {
        assertSame(Icons.Filled.Menu, libraryScopeIcon(AppSettingsStore.SCOPE_ALL, emptySet(), 3))
    }

    @Test
    fun singleLibraryUsesFilter() {
        assertSame(Icons.Filled.FilterList, libraryScopeIcon("library:one", setOf("one"), 3))
    }

    @Test
    fun pinnedSetWithOneEffectiveLibraryUsesFilter() {
        assertSame(Icons.Filled.FilterList, libraryScopeIcon(AppSettingsStore.SCOPE_PINNED, setOf("one"), 3))
    }

    @Test
    fun pinnedSubsetUsesChecklist() {
        assertSame(Icons.Filled.Checklist, libraryScopeIcon(AppSettingsStore.SCOPE_PINNED, setOf("one", "two"), 3))
    }

    @Test
    fun pinnedSetCoveringAllLibrariesUsesLines() {
        assertSame(Icons.Filled.Menu, libraryScopeIcon(AppSettingsStore.SCOPE_PINNED, setOf("one", "two"), 2))
    }
}
