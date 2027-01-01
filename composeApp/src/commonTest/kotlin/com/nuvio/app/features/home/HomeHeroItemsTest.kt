package com.nuvio.app.features.home

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class HomeHeroItemsTest {
    private fun titles(prefix: String, count: Int, name: String = "") =
        (1..count).map { MetaPreview(id = "$prefix$it", type = "movie", name = "$name$prefix$it") }

    private fun pick(candidates: List<MetaPreview>, shown: List<MetaPreview> = emptyList()) =
        pickHomeHeroItems(candidates = candidates, shown = shown, limit = 8, random = Random(7))

    @Test
    fun `catalogs that arrive later do not swap the hero`() {
        val start = pick(titles("a", 20))
        val grown = titles("a", 64, name = "new ") + titles("b", 64)

        val kept = pick(candidates = grown, shown = start)

        assertEquals(start.map(MetaPreview::id), kept.map(MetaPreview::id))
        // With the fresh data of the same titles.
        assertEquals("new ${kept.first().id}", kept.first().name)
        assertNotEquals(start.map(MetaPreview::id), pick(grown).map(MetaPreview::id))
    }

    @Test
    fun `the hero is drawn again when a shown title is no longer offered or more titles fit`() {
        val start = pick(titles("a", 20))

        assertEquals(pick(titles("b", 30)), pick(candidates = titles("b", 30), shown = start))
        assertEquals(8, pick(candidates = titles("a", 20), shown = titles("a", 3)).size)
    }
}
