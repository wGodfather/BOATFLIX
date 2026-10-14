package com.nuvio.app.features.home

import kotlin.test.*

class GenreCatalogDefinitionsTest {
    @Test fun movieAndTvGenreIdsHaveSeparateStableSettingsKeys() {
        val definitions = builtInGenreCatalogDefinitions()
        assertEquals(28, definitions.size)
        assertEquals(28, definitions.map { it.key }.distinct().size)
        assertTrue(definitions.any { it.type == "movie" && it.tmdbGenreId == 27 })
        assertTrue(definitions.any { it.type == "series" && it.tmdbGenreId == 10759 })
        assertEquals(setOf("movie", "series"), definitions.filter { it.tmdbGenreId == 18 }.map { it.type }.toSet())
        assertTrue(definitions.all { it.supportsPagination && it.defaultTitle.isNotBlank() })
        assertTrue(definitions.all { it.key.startsWith("boatflix:genre:") })
    }
}
