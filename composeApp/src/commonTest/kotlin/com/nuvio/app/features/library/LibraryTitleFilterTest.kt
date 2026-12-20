package com.nuvio.app.features.library

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class LibraryTitleFilterTest {
    private val sections = listOf(
        LibrarySection(
            type = "watchlist",
            displayTitle = "Watchlist",
            items = listOf(item("1", "Yüzüklerin Efendisi"), item("2", "İstanbul Kırmızısı"), item("3", "Dune")),
        ),
        LibrarySection(type = "favorites", displayTitle = "Favorites", items = listOf(item("4", "Babam ve Oğlum"))),
    )

    @Test fun `blank query keeps the sections unchanged`() {
        assertSame(sections, filterLibrarySectionsByTitle(sections, "  "))
    }

    @Test fun `Turkish letters are folded both ways`() {
        assertEquals(listOf("1"), ids(filterLibrarySectionsByTitle(sections, "yuzuklerin")))
        assertEquals(listOf("2"), ids(filterLibrarySectionsByTitle(sections, "ISTANBUL")))
        assertEquals(listOf("2"), ids(filterLibrarySectionsByTitle(sections, "kirmizi")))
        assertEquals(listOf("4"), ids(filterLibrarySectionsByTitle(sections, "oğlum babam")))
    }

    @Test fun `sections without a match stay as empty sections`() {
        val result = filterLibrarySectionsByTitle(sections, "dune")
        assertEquals(listOf("watchlist", "favorites"), result.map { it.type })
        assertEquals(listOf(1, 0), result.map { it.items.size })
    }

    private fun ids(sections: List<LibrarySection>) = sections.flatMap { section -> section.items.map { it.id } }

    private fun item(id: String, name: String) = LibraryItem(id = id, type = "movie", name = name, savedAtEpochMs = 0L)
}
