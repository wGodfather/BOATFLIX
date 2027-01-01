package com.nuvio.app.features.tmdb

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TmdbImageUrlsTest {

    @Test
    fun `w1280 tmdb image uses original size`() {
        assertEquals(
            "https://image.tmdb.org/t/p/original/backdrop.jpg?language=en",
            originalTmdbImageUrl("https://image.tmdb.org/t/p/w1280/backdrop.jpg?language=en"),
        )
    }

    @Test
    fun `other tmdb sizes remain unchanged`() {
        val posterUrl = "https://image.tmdb.org/t/p/w500/poster.jpg"

        assertEquals(posterUrl, originalTmdbImageUrl(posterUrl))
    }

    @Test
    fun `non tmdb urls remain unchanged`() {
        val imageUrl = "https://example.com/t/p/w1280/backdrop.jpg"

        assertEquals(imageUrl, originalTmdbImageUrl(imageUrl))
    }

    @Test
    fun `a picture is recognised at every tmdb size`() {
        val variants = tmdbImageUrlVariants("https://image.tmdb.org/t/p/w1280/backdrop.jpg")

        assertEquals("https://image.tmdb.org/t/p/w1280/backdrop.jpg", variants.first())
        assertEquals(true, "https://image.tmdb.org/t/p/w342/backdrop.jpg" in variants)
        assertEquals(true, "https://image.tmdb.org/t/p/original/backdrop.jpg" in variants)
        assertEquals(setOf("https://example.com/a.jpg"), tmdbImageUrlVariants("https://example.com/a.jpg"))
    }

    @Test
    fun `null image url remains null`() {
        assertNull(originalTmdbImageUrl(null))
    }

    @Test
    fun `poster is downsized to the drawn width`() {
        assertEquals(
            "https://image.tmdb.org/t/p/w342/poster.jpg",
            tmdbImageUrlForDisplayWidth("https://image.tmdb.org/t/p/w500/poster.jpg", 342),
        )
        assertEquals(
            "https://image.tmdb.org/t/p/w154/poster.jpg",
            tmdbImageUrlForDisplayWidth("https://image.tmdb.org/t/p/w500/poster.jpg", 150),
        )
    }

    @Test
    fun `size is never raised above the url size`() {
        val posterUrl = "https://image.tmdb.org/t/p/w500/poster.jpg"

        assertEquals(posterUrl, tmdbImageUrlForDisplayWidth(posterUrl, 1024))
        assertEquals(posterUrl, tmdbImageUrlForDisplayWidth(posterUrl, 500))
    }

    @Test
    fun `original backdrop uses w1280 up to 1280 px and keeps the query`() {
        assertEquals(
            "https://image.tmdb.org/t/p/w1280/backdrop.jpg?language=en",
            tmdbImageUrlForDisplayWidth("https://image.tmdb.org/t/p/original/backdrop.jpg?language=en", 1280),
        )
        assertEquals(
            "https://image.tmdb.org/t/p/w780/backdrop.jpg",
            tmdbImageUrlForDisplayWidth("https://image.tmdb.org/t/p/original/backdrop.jpg", 640),
        )
    }

    @Test
    fun `original backdrop stays original above 1280 px`() {
        val heroUrl = "https://image.tmdb.org/t/p/original/backdrop.jpg"

        assertEquals(heroUrl, tmdbImageUrlForDisplayWidth(heroUrl, 1281))
        assertEquals(heroUrl, tmdbImageUrlForDisplayWidth(heroUrl, 3840))
    }

    @Test
    fun `unknown width turns original into w1280 and keeps other sizes`() {
        assertEquals(
            "https://image.tmdb.org/t/p/w1280/backdrop.jpg",
            tmdbImageUrlForDisplayWidth("https://image.tmdb.org/t/p/original/backdrop.jpg", null),
        )
        val posterUrl = "https://image.tmdb.org/t/p/w500/poster.jpg"
        assertEquals(posterUrl, tmdbImageUrlForDisplayWidth(posterUrl, null))
    }

    @Test
    fun `svg and height sizes and other hosts are unchanged`() {
        val svgLogo = "https://image.tmdb.org/t/p/original/logo.svg"
        val heightSized = "https://image.tmdb.org/t/p/h632/profile.jpg"
        val otherHost = "https://example.com/t/p/original/backdrop.jpg"
        val proxied = "https://wsrv.nl/?url=https://image.tmdb.org/t/p/w500/poster.jpg"

        assertEquals(svgLogo, tmdbImageUrlForDisplayWidth(svgLogo, 300))
        assertEquals(heightSized, tmdbImageUrlForDisplayWidth(heightSized, 100))
        assertEquals(otherHost, tmdbImageUrlForDisplayWidth(otherHost, 300))
        assertEquals(proxied, tmdbImageUrlForDisplayWidth(proxied, 300))
    }
}
