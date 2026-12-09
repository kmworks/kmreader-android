package com.kmworks.kmreader.ui.components

import com.kmworks.kmreader.data.AuthorRole
import com.kmworks.kmreader.data.Creator
import com.kmworks.kmreader.data.NotableEntity
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class MetadataSortingTest {

    private val locale = Locale.US

    @Test
    fun localizedSortingUsesCaseWidthAndNumericCollation() {
        val values = listOf("Chapter 10", "Chapter 2", "chapter 1", "Ｃhapter 3")

        assertEquals(
            listOf("chapter 1", "Chapter 2", "Ｃhapter 3", "Chapter 10"),
            localizedMetadataSorted(values, locale),
        )
    }

    @Test
    fun creatorsSortByRoleThenLocalizedName() {
        val creators = listOf(
            Creator("Zoe", AuthorRole.Writer),
            Creator("alice", AuthorRole.Writer),
            Creator("Bob", AuthorRole.Penciller),
            Creator("Aaron", AuthorRole.Custom),
        )

        assertEquals(
            listOf("alice", "Zoe", "Bob", "Aaron"),
            sortedDetailCreators(creators, locale).map(Creator::name),
        )
    }

    @Test
    fun seriesTagsKeepOwnGroupBeforeDeduplicatedBookOnlyTags() {
        assertEquals(
            listOf("Action", "Drama", "Adventure", "School"),
            combinedSeriesTags(
                seriesTags = listOf("Drama", "Action", ""),
                bookTags = listOf("School", "Action", "Adventure", "School"),
                locale = locale,
            ),
        )
    }

    @Test
    fun notableEntitiesUseIndependentKnownAndCustomKindGroups() {
        val entities = listOf(
            NotableEntity("Zoe", "character"),
            NotableEntity("alpha", "character"),
            NotableEntity("Location B", "location"),
            NotableEntity("Team A", "team"),
            NotableEntity("Zeta", "zodiac"),
            NotableEntity("Beta", "arc"),
        )

        val groups = notableEntityGroups(entities, locale)

        assertEquals(listOf("character", "team", "location", "arc", "zodiac"), groups.map(NotableEntityGroup::kind))
        assertEquals(listOf("alpha", "Zoe"), groups[0].entities.map(NotableEntity::name))
        assertEquals(listOf("Team A"), groups[1].entities.map(NotableEntity::name))
        assertEquals(listOf("Beta"), groups[3].entities.map(NotableEntity::name))
    }
}
