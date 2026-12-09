package com.kmworks.kmreader.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KomgaErrorCodeFormatterTest {

    private val localizedCodes = mapOf(
        "ERR_1000" to "File could not be accessed during analysis",
        "ERR_1018" to "File not found",
    )

    @Test
    fun nullAndEmptyMessagesReturnNull() {
        assertNull(replaceKomgaErrorCodes(null, localizedCodes::get))
        assertNull(replaceKomgaErrorCodes("", localizedCodes::get))
    }

    @Test
    fun whitespaceOnlyMessageIsPreserved() {
        assertEquals("  \t\n ", replaceKomgaErrorCodes("  \t\n ", localizedCodes::get))
    }

    @Test
    fun replacesEveryMatchUsingTheInjectedLookup() {
        assertEquals(
            "Analysis: File could not be accessed during analysis; import: File not found.",
            replaceKomgaErrorCodes("Analysis: ERR_1000; import: ERR_1018.", localizedCodes::get),
        )
    }

    @Test
    fun replacesRepeatedOccurrencesIndependently() {
        assertEquals(
            "File not found / File not found",
            replaceKomgaErrorCodes("ERR_1018 / ERR_1018", localizedCodes::get),
        )
    }

    @Test
    fun unknownAndUnmappedCodesRemainVerbatim() {
        assertEquals(
            "ERR_9999 + ERR_1010 + File not found",
            replaceKomgaErrorCodes("ERR_9999 + ERR_1010 + ERR_1018", localizedCodes::get),
        )
    }

    @Test
    fun messageWithoutAnErrorCodeIsUnchanged() {
        assertEquals("Nothing to localize", replaceKomgaErrorCodes("Nothing to localize", localizedCodes::get))
    }
}
