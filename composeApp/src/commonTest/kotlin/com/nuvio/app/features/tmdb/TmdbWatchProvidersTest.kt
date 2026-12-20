package com.nuvio.app.features.tmdb

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TmdbWatchProvidersTest {
    private val body = """
        {"id":1,"results":{"TR":{"link":"https://www.themoviedb.org/movie/1/watch?locale=TR",
        "flatrate":[{"provider_name":"Netflix","logo_path":"/n.jpg","display_priority":2}],
        "free":[{"provider_name":"Tabii","logo_path":"/t.jpg","display_priority":1}],
        "rent":[{"provider_name":"Apple TV","logo_path":"/a.jpg","display_priority":3}],
        "buy":[{"provider_name":"Apple TV","logo_path":"/a.jpg","display_priority":3},
               {"provider_name":"Google Play","display_priority":5}]},
        "DE":{"link":"x","ads":[]}}}
    """.trimIndent()

    @Test
    fun groupsAndDeduplicatesProviders() {
        val groups = parseTmdbWatchProviders(body, "TR")!!
        assertEquals("https://www.themoviedb.org/movie/1/watch?locale=TR", groups.link)
        assertEquals(listOf("Tabii", "Netflix"), groups.subscription.map { it.name })
        assertEquals(listOf("Apple TV", "Google Play"), groups.rentOrBuy.map { it.name })
        assertEquals("https://image.tmdb.org/t/p/w92/n.jpg", groups.subscription[1].logoUrl)
        assertNull(groups.rentOrBuy[1].logoUrl)
    }

    @Test
    fun returnsNullWhenRegionMissingOrEmpty() {
        assertNull(parseTmdbWatchProviders(body, "FR"))
        assertNull(parseTmdbWatchProviders(body, "DE"))
    }
}
