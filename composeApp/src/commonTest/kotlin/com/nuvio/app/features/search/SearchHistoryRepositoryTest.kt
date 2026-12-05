package com.nuvio.app.features.search

import kotlin.test.Test
import kotlin.test.assertEquals

class SearchHistoryRepositoryTest {
    @Test
    fun `applySearchHistoryEntry moves existing query to front`() {
        val updated = applySearchHistoryEntry(
            current = listOf("batman", "dune", "silo"),
            query = "dune",
            limit = 10,
        )

        assertEquals(listOf("dune", "batman", "silo"), updated)
    }

    @Test
    fun `applySearchHistoryEntry respects max size`() {
        val updated = applySearchHistoryEntry(
            current = listOf("a", "b", "c"),
            query = "d",
            limit = 3,
        )

        assertEquals(listOf("d", "a", "b"), updated)
    }

    @Test
    fun `applySearchHistoryEntry drops older entries that are a case-insensitive prefix of the new query`() {
        val updated = applySearchHistoryEntry(
            current = listOf("Breaking b", "dune", "bre", "BREAK", "breaking bad 2"),
            query = "breaking bad",
            limit = 10,
        )

        assertEquals(listOf("breaking bad", "dune", "breaking bad 2"), updated)
    }

    @Test
    fun `applySearchHistoryEntry replaces a case variant of the same query`() {
        val updated = applySearchHistoryEntry(
            current = listOf("batman", "Dune"),
            query = "dune",
            limit = 10,
        )

        assertEquals(listOf("dune", "batman"), updated)
    }
}
