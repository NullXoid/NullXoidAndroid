package com.nullxoid.android.edge

import com.nullxoid.android.edge.vault.*
import org.junit.Assert.*
import org.junit.Test

class VaultSearchTest {
    private val stamp = SearchSnapshot(1,1,10,null)
    private fun search(text: String, title: String, body: String) = SearchText(text).match(
        SearchRecord(Destination.Entry("fixture"),title,"Note",body),stamp,SearchSource.ENTRY,1)

    @Test fun punctuationAndCaseFoldingAreLiteral() {
        assertEquals(2,SearchText("  100%_done ").index("x 100%_Done"))
        assertEquals(-1,SearchText("100%_done").index("x 100X_done"))
        assertEquals(2,SearchText("Иней").index("🌲ИНЕЙ"))
        assertEquals(0,SearchText("𐐨").index("𐐀"))
        assertEquals(-1,SearchText("cafe").index("café"))
        assertEquals(0,SearchText("σ").index("ς"))
        assertEquals(-1,SearchText("' OR 1=1").index("literal only"))
    }

    @Test fun matchingExcerptsStayBoundedAndKeepEmojiIntact() {
        val hit = search("cedar","Title","🌲".repeat(240)+"Cedar"+"🟣".repeat(250))!!
        assertTrue(hit.snippet.contains("Cedar"))
        assertTrue(hit.snippet.length <= 158)
        assertEquals(hit.snippet,hit.snippet.toByteArray().toString(Charsets.UTF_8))
        assertFalse(hit.toString().contains("Cedar"))
    }

    @Test fun titleRankingAndScope() {
        val ranks = listOf("Cedar","Cedar bench","Red cedar","Title").map {
            search("cedar",it,"Cedar shelf")!!.rank
        }
        assertEquals(listOf(0,1,2,3),ranks)
        assertNull(search("absent","Title","Notes"))
        assertTrue(runCatching { SearchText("  ") }.isFailure)
        assertTrue(runCatching { SearchText("s\u0000x") }.isFailure)
        assertTrue(runCatching { SearchText("é".repeat(2049)) }.isFailure)
    }
}
