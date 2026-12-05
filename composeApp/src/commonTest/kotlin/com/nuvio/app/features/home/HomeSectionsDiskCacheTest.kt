package com.nuvio.app.features.home

import com.nuvio.app.features.catalog.CatalogTarget
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HomeSectionsDiskCacheTest {
    private fun preview(index: Int) = MetaPreview(
        id = "tt$index",
        type = "movie",
        name = "Movie $index",
        poster = "https://img/$index.jpg",
        posterShape = PosterShape.Landscape,
        description = "About $index",
        releaseInfo = "2024",
        rawReleaseDate = "2024-01-0${index % 9 + 1}",
        popularity = 1.5,
        voteCount = 10,
        imdbRating = "7.1",
        genres = listOf("Drama"),
        rawPosterUrl = "https://raw/$index.jpg",
        landscapePoster = "https://land/$index.jpg",
        tmdbRating = "6.9",
    )

    private val addonSection = HomeCatalogSection(
        key = "addon-top",
        title = "Top",
        subtitle = "Cinemeta",
        addonName = "Cinemeta",
        target = CatalogTarget.Addon(
            manifestUrl = "https://addon/manifest.json",
            contentType = "movie",
            catalogId = "top",
            supportsPagination = true,
        ),
        items = (1..3).map(::preview),
        availableItemCount = 100,
        hasMore = true,
    )

    private val genreSection = HomeCatalogSection(
        key = "genre-28",
        title = "Action",
        subtitle = "TMDB",
        addonName = "TMDB",
        target = CatalogTarget.TmdbGenre(genreId = 28, contentType = "movie"),
        items = listOf(preview(9)),
    )

    @Test
    fun `round trip through json restores the same sections`() {
        val cache = assertNotNull(
            buildHomeSectionsDiskCache(
                profileId = 2,
                requestKey = "a|b",
                sectionsByCacheKey = listOf("a" to addonSection, "b" to genreSection),
            ),
        )

        val restored = decodeHomeSectionsDiskCache(encodeHomeSectionsDiskCache(cache))
            ?.restoreSectionsFor(requestKey = "a|b", profileId = 2)

        assertEquals(mapOf("a" to addonSection, "b" to genreSection), restored)
    }

    @Test
    fun `items are capped per section but the available count is kept`() {
        val bigSection = addonSection.copy(items = (1..30).map(::preview), availableItemCount = 30)
        val cache = assertNotNull(
            buildHomeSectionsDiskCache(
                profileId = 1,
                requestKey = "a",
                sectionsByCacheKey = listOf("a" to bigSection),
                itemLimit = 20,
            ),
        )

        val restored = assertNotNull(cache.restoreSectionsFor(requestKey = "a", profileId = 1))["a"]
        assertEquals(bigSection.items.take(20), restored?.items)
        assertEquals(30, restored?.availableItemCount)
    }

    @Test
    fun `empty sections are not persisted`() {
        assertNull(
            buildHomeSectionsDiskCache(
                profileId = 1,
                requestKey = "a",
                sectionsByCacheKey = listOf("a" to addonSection.copy(items = emptyList())),
            ),
        )
    }

    @Test
    fun `cache only matches the same request key profile and version`() {
        val cache = assertNotNull(
            buildHomeSectionsDiskCache(
                profileId = 1,
                requestKey = "a|b",
                sectionsByCacheKey = listOf("a" to addonSection),
            ),
        )

        assertTrue(cache.matches(requestKey = "a|b", profileId = 1))
        assertFalse(cache.matches(requestKey = "a|c", profileId = 1))
        assertFalse(cache.matches(requestKey = "a|b", profileId = 2))
        assertFalse(cache.copy(version = HOME_SECTIONS_DISK_CACHE_VERSION + 1).matches(requestKey = "a|b", profileId = 1))
        assertNull(cache.restoreSectionsFor(requestKey = "a", profileId = 1))
        assertNull(cache.restoreSectionsFor(requestKey = "a|b", profileId = 3))
    }

    @Test
    fun `corrupt or old format payloads are ignored`() {
        assertNull(decodeHomeSectionsDiskCache(null))
        assertNull(decodeHomeSectionsDiskCache(""))
        assertNull(decodeHomeSectionsDiskCache("{not json"))
        assertNull(decodeHomeSectionsDiskCache("""{"sections":[]}"""))
        assertNull(decodeHomeSectionsDiskCache("""["a","b"]"""))
    }

    @Test
    fun `unknown poster shape falls back to poster`() {
        val payload = """
            {"version":$HOME_SECTIONS_DISK_CACHE_VERSION,"profileId":1,"requestKey":"a","sections":[
              {"cacheKey":"a","key":"k","title":"T","subtitle":"S","addonName":"A","contentType":"movie",
               "tmdbGenreId":12,"items":[{"id":"x","type":"movie","name":"X","posterShape":"Hexagon"}],
               "availableItemCount":1,"hasMore":false}
            ]}
        """.trimIndent()

        val restored = decodeHomeSectionsDiskCache(payload)?.restoreSectionsFor(requestKey = "a", profileId = 1)

        assertEquals(PosterShape.Poster, restored?.get("a")?.items?.single()?.posterShape)
    }
}
