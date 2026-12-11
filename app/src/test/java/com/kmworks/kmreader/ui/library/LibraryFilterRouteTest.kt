package com.kmworks.kmreader.ui.library

import com.kmworks.kmreader.data.BrowseOptions
import com.kmworks.kmreader.data.NotableEntity
import com.kmworks.kmreader.data.filterKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Chip routes injected by a metadata jump: parse, apply and the matching revoke. */
class LibraryFilterRouteTest {

    @Test
    fun `a tag route injects its value and revokes exactly that value`() {
        val base = BrowseOptions(tags = listOf("existing"), genres = listOf("genre"))
        val (next, applied) = applyFilterRoute(base, "tag · 战斗")!!

        assertEquals(listOf("existing", "战斗"), next.tags)
        assertEquals(listOf("genre"), next.genres)
        assertTrue(applied.added)
        assertEquals(base, revokeFilterRoute(next, applied))
    }

    @Test
    fun `a value already in the list is not dropped on revoke`() {
        val base = BrowseOptions(tags = listOf("战斗"))
        val (next, applied) = applyFilterRoute(base, "tag · 战斗")!!

        assertFalse(applied.added)
        assertEquals(base, next)
        assertEquals(base, revokeFilterRoute(next, applied))
    }

    @Test
    fun `notable routes keep their entity key`() {
        val entity = NotableEntity(name = "Lucy", kind = "character")
        val (next, applied) = applyFilterRoute(BrowseOptions(), "notable · character · Lucy")!!

        assertEquals(listOf(entity), next.notableEntities)
        assertEquals(entity.filterKey, applied.value)
        assertTrue(BrowseOptions() == revokeFilterRoute(next, applied))
    }

    @Test
    fun `unknown routes are ignored`() {
        assertNull(applyFilterRoute(BrowseOptions(), "unknown · 战斗"))
        assertNull(parseFilterRoute("tag · "))
        assertNull(parseFilterRoute("notable · character"))
    }
}
