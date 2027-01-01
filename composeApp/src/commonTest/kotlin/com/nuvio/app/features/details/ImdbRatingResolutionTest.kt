package com.nuvio.app.features.details

import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.components.previewMetadataLine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ImdbRatingResolutionTest {
    @Test
    fun `own IMDb rating wins even while a lookup is pending`() {
        assertEquals(
            TitleRating(TitleRatingSource.IMDB, "7.8"),
            resolveTitleRating(imdbRating = "7.8", tmdbRating = "6.5", lookupPending = true, lookedUpImdbRating = null),
        )
    }

    @Test
    fun `nothing is shown while the IMDb lookup is pending`() {
        assertNull(resolveTitleRating(imdbRating = null, tmdbRating = "6.5", lookupPending = true, lookedUpImdbRating = null))
    }

    @Test
    fun `looked up IMDb rating replaces the TMDB score`() {
        assertEquals(
            TitleRating(TitleRatingSource.IMDB, "8.1"),
            resolveTitleRating(imdbRating = null, tmdbRating = "6.5", lookupPending = false, lookedUpImdbRating = "8.1"),
        )
    }

    @Test
    fun `TMDB score keeps its TMDB source when no IMDb rating exists`() {
        assertEquals(
            TitleRating(TitleRatingSource.TMDB, "6.5"),
            resolveTitleRating(imdbRating = "0", tmdbRating = "6.5", lookupPending = false, lookedUpImdbRating = null),
        )
        assertNull(resolveTitleRating(imdbRating = null, tmdbRating = "0.0", lookupPending = false, lookedUpImdbRating = null))
    }

    @Test
    fun `Cinemeta payload yields the IMDb rating`() {
        assertEquals(
            "9.2",
            ImdbRatingRepository.parseCinemetaRating("""{"meta":{"id":"tt0068646","type":"movie","name":"The Godfather","imdbRating":"9.2"}}"""),
        )
        assertEquals("8.5", ImdbRatingRepository.parseCinemetaRating("""{"meta":{"imdbRating":8.5}}"""))
    }

    @Test
    fun `Cinemeta payload without a usable rating yields null`() {
        assertNull(ImdbRatingRepository.parseCinemetaRating("""{"meta":{"id":"tt1","imdbRating":""}}"""))
        assertNull(ImdbRatingRepository.parseCinemetaRating("""{"meta":{"id":"tt1"}}"""))
        assertNull(ImdbRatingRepository.parseCinemetaRating("""{"meta":null}"""))
        assertNull(ImdbRatingRepository.parseCinemetaRating("""{}"""))
        assertNull(ImdbRatingRepository.parseCinemetaRating("not json"))
    }

    @Test
    fun `lookup ids and types are recognised`() {
        assertEquals("tt0068646", ImdbRatingRepository.extractImdbId("tt0068646"))
        assertEquals("tt0903747", ImdbRatingRepository.extractImdbId("tt0903747:1:2"))
        assertNull(ImdbRatingRepository.extractImdbId("tmdb:238"))
        assertEquals(238, ImdbRatingRepository.extractTmdbId("tmdb:238"))
        assertNull(ImdbRatingRepository.extractTmdbId("tt0068646"))
        assertEquals("movie", ImdbRatingRepository.cinemetaType("movie"))
        assertEquals("series", ImdbRatingRepository.cinemetaType("series"))
        assertNull(ImdbRatingRepository.cinemetaType("channel"))
    }

    @Test
    fun `catalog card labels a TMDB score as TMDB and a real IMDb rating as IMDb`() {
        val tmdbOnly = MetaPreview(id = "tt1", type = "movie", name = "A", tmdbRating = "7.3")
        assertEquals("Movie • TMDB 7.3", tmdbOnly.previewMetadataLine(typeLabel = "Movie", tmdbLabel = "TMDB"))
        val both = tmdbOnly.copy(imdbRating = "8.0")
        assertEquals("Movie • IMDb 8.0", both.previewMetadataLine(typeLabel = "Movie", tmdbLabel = "TMDB"))
    }
}
