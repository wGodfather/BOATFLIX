package com.nuvio.app.features.addons

import kotlin.test.Test
import kotlin.test.assertEquals

class TmdbSearchQueryTest {
    @Test fun `plain and Turkish text is sent as typed`() {
        assertEquals(TmdbSearchQuery.Text("Örümcek Adam"), parseTmdbSearchQuery("  Örümcek Adam "))
        assertEquals(TmdbSearchQuery.Text("Kurtlar Vadisi"), parseTmdbSearchQuery("Kurtlar Vadisi"))
    }

    @Test fun `a query that is only a year-like title stays a title`() {
        assertEquals(TmdbSearchQuery.Text("1917"), parseTmdbSearchQuery("1917"))
        assertEquals(TmdbSearchQuery.Text("2012"), parseTmdbSearchQuery("2012"))
        assertEquals(TmdbSearchQuery.Text("(2012)"), parseTmdbSearchQuery("(2012)"))
    }

    @Test fun `trailing and bracketed years are split off and the original text is kept`() {
        assertEquals(TmdbSearchQuery.TitleWithYear("dune", 2021, "dune 2021"), parseTmdbSearchQuery("dune 2021"))
        assertEquals(TmdbSearchQuery.TitleWithYear("dune", 2021, "dune (2021)"), parseTmdbSearchQuery("dune (2021)"))
        assertEquals(TmdbSearchQuery.TitleWithYear("Babam ve Oğlum", 2005, "Babam ve Oğlum [2005]"), parseTmdbSearchQuery("Babam ve Oğlum [2005]"))
        assertEquals(TmdbSearchQuery.Text("dune2021"), parseTmdbSearchQuery("dune2021"))
    }

    /**
     * Order for titles ending in a number: the year-filtered title is tried first ("dune 2021" finds the
     * 2021 film), and only when it finds nothing is the original text searched, which is how
     * "blade runner 2049" is found (see TmdbCatalogTransportTest).
     */
    @Test fun `a title ending in a year-like number keeps the original for the fallback`() {
        val query = parseTmdbSearchQuery("blade runner 2049")
        assertEquals(TmdbSearchQuery.TitleWithYear("blade runner", 2049, "blade runner 2049"), query)
    }

    @Test fun `IMDb IDs and links are recognised`() {
        assertEquals(TmdbSearchQuery.ImdbId("tt1160419"), parseTmdbSearchQuery("tt1160419"))
        assertEquals(TmdbSearchQuery.ImdbId("tt1160419"), parseTmdbSearchQuery("TT1160419"))
        assertEquals(TmdbSearchQuery.ImdbId("tt1160419"), parseTmdbSearchQuery("https://www.imdb.com/title/tt1160419/?ref_=nv_sr_1"))
        assertEquals(TmdbSearchQuery.ImdbId("tt0903747"), parseTmdbSearchQuery("https://m.imdb.com/tr/title/tt0903747/"))
    }

    @Test fun `TMDB links are recognised`() {
        assertEquals(TmdbSearchQuery.TmdbLink("movie", "438631"), parseTmdbSearchQuery("https://www.themoviedb.org/movie/438631-dune"))
        assertEquals(TmdbSearchQuery.TmdbLink("tv", "1396"), parseTmdbSearchQuery("themoviedb.org/tv/1396-breaking-bad?language=tr-TR"))
    }
}
