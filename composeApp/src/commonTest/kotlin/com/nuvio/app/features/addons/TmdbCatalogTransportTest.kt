package com.nuvio.app.features.addons

import com.nuvio.app.features.catalog.catalogNextSkip
import com.nuvio.app.features.catalog.supportsPagination
import com.nuvio.app.features.home.HomeCatalogParser
import com.nuvio.app.features.details.MetaDetailsParser
import io.ktor.http.Url
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import kotlin.test.*

class TmdbCatalogTransportTest {
    @Test fun `legacy static manifest acquires genres pagination and two search catalogs`() {
        val manifest = AddonManifestParser.parse("https://catalog-test.example/manifest.json", """{
          "id":"community.nuvio.boat","name":"Test","version":"1.7.6","types":["movie","series"],"resources":["catalog","meta"],
          "catalogs":[{"id":"tmdb_trending_movies","type":"movie"},{"id":"tmdb_top_movies","type":"movie"},{"id":"tmdb_popular_series","type":"series"},{"id":"tmdb_anime","type":"series"}]}
        """)
        assertTrue(manifest.catalogs.all { it.supportsPagination() })
        assertEquals(2, manifest.catalogs.count { c -> c.extra.any { it.name == "search" } })
        assertTrue("Bilim-Kurgu" in manifest.catalogs.first().extra.first { it.name == "genre" }.options)
        assertEquals("https://catalog-test.example/manifest.json", manifest.transportUrl)
    }

    @Test fun `ordinary Stremio addon is unchanged`() {
        val manifest = AddonManifestParser.parse("https://other.example/manifest.json", """{"id":"other","name":"Other","version":"1","types":["movie"],"resources":["catalog"],"catalogs":[{"id":"tmdb_trending_movies","type":"movie","extra":[{"name":"search"}]}]}""")
        assertFalse(manifest.catalogs.first().supportsPagination())
        assertEquals(1, manifest.catalogs.first().extra.size)
    }

    @Test fun `locally executed catalog addon is never asked for streams or subtitles`() {
        val local = AddonManifestParser.parse("https://catalog-streams.example/manifest.json", """{
          "id":"community.nuvio.boat","name":"Test","version":"1.7.6","types":["movie","series"],"resources":["catalog","meta","stream","subtitles"],
          "catalogs":[{"id":"tmdb_trending_movies","type":"movie"}]}
        """)
        assertEquals(listOf("catalog", "meta"), local.resources.map { it.name })

        val ordinary = AddonManifestParser.parse("https://streams.example/manifest.json", """{"id":"other","name":"Other","version":"1","types":["movie"],"resources":["catalog","stream"]}""")
        assertEquals(listOf("catalog", "stream"), ordinary.resources.map { it.name })
    }

    @Test fun `Turkish search is encoded and resolves true IMDb IDs`() = runBlocking {
        val urls = mutableListOf<Url>()
        val client = client { url ->
            urls += url
            if (url.encodedPath.endsWith("external_ids")) """{"imdb_id":"tt0068646"}"""
            else """{"page":1,"total_pages":44,"results":[{"id":238,"title":"Baba","release_date":"1972-03-14","genre_ids":[18,80]}]}"""
        }
        val data = client.catalog("movie", "tmdb_trending_movies", mapOf("search" to "Örümcek & Baba/İ"))
        val query = urls.first()
        assertEquals("/3/search/movie", query.encodedPath)
        assertEquals("Örümcek & Baba/İ", query.parameters["query"])
        assertEquals("tr-TR", query.parameters["language"])
        val item = HomeCatalogParser.parseCatalog(data.toString()).single()
        assertEquals("tt0068646", item.id)
        assertEquals("Baba", item.name)
        assertEquals(20, catalogNextSkip(data.toString(), 0, 1))
    }

    @Test fun `page two keeps search query and stops on final partial page`() = runBlocking {
        val client = client { url ->
            assertEquals("/3/search/movie", url.encodedPath)
            assertEquals("Baba", url.parameters["query"])
            assertEquals("2", url.parameters["page"])
            """{"page":2,"total_pages":2,"results":[]}"""
        }
        val data = client.catalog("movie", "tmdb_trending_movies", mapOf("search" to "Baba", "skip" to "20"))
        assertNull(catalogNextSkip(data.toString(), 20, 0))
    }

    @Test fun `genre applies on discover endpoint and unrelated results are excluded`() = runBlocking {
        val client = client { url ->
            if (url.encodedPath.endsWith("external_ids")) """{"imdb_id":"tt1234567"}"""
            else {
                assertEquals("/3/discover/movie", url.encodedPath)
                assertEquals("878", url.parameters["with_genres"])
                """{"total_pages":3,"results":[{"id":1,"title":"Science fiction","genre_ids":[878]},{"id":2,"title":"Wrong genre","genre_ids":[35]}]}"""
            }
        }
        assertEquals(listOf("Science fiction"), HomeCatalogParser.parseCatalog(client.catalog("movie", "tmdb_trending_movies", mapOf("genre" to "Bilim-Kurgu")).toString()).map { it.name })
    }

    @Test fun `missing external ID uses TMDB namespace and never invents IMDb ID`() = runBlocking {
        val client = client { url -> if (url.encodedPath.endsWith("external_ids")) """{"imdb_id":null}""" else """{"total_pages":1,"results":[{"id":999,"title":"Test","genre_ids":[]}]}""" }
        val item = HomeCatalogParser.parseCatalog(client.catalog("movie", "tmdb_trending_movies", emptyMap()).toString()).single()
        assertEquals("tmdb:999", item.id)
    }

    @Test fun `empty search succeeds while server failure remains an error`() = runBlocking {
        val empty = client { """{"total_pages":0,"results":[]}""" }.catalog("movie", "tmdb_trending_movies", mapOf("search" to "nosuchtitle"))
        assertTrue(HomeCatalogParser.parseCatalog(empty.toString()).isEmpty())
        assertNull(catalogNextSkip(empty.toString(), 0, 0))
        assertFailsWith<IllegalStateException> {
            client { error("HTTP 500") }.catalog("movie", "tmdb_trending_movies", emptyMap())
        }
        Unit
    }

    @Test fun `new search result has real metadata without a static JSON file`() = runBlocking {
        val client = client { url ->
            assertEquals("/3/movie/238", url.encodedPath)
            """{"id":238,"title":"Baba","original_title":"The Godfather","release_date":"1972-03-14","overview":"Test","runtime":175,"genres":[{"name":"Dram"}],"external_ids":{"imdb_id":"tt0068646"},"credits":{"cast":[{"name":"Marlon Brando"}],"crew":[{"job":"Director","name":"Francis Ford Coppola"}]},"videos":{"results":[]}}"""
        }
        val meta = MetaDetailsParser.parse(client.meta("movie", "tmdb:238").toString())
        assertEquals("tt0068646", meta.id)
        assertEquals("tt0068646", meta.imdbId)
        assertEquals("175 min", meta.runtime)
        assertEquals(listOf("Francis Ford Coppola"), meta.director)
    }

    @Test fun `TMDB vote average is exposed as a TMDB rating and never as an IMDb rating`() = runBlocking {
        val client = client { url ->
            when {
                url.encodedPath == "/3/movie/238/external_ids" -> """{"imdb_id":"tt0068646"}"""
                url.encodedPath.endsWith("external_ids") -> """{"imdb_id":null}"""
                url.encodedPath == "/3/movie/238" -> """{"id":238,"title":"Baba","vote_average":8.687,"external_ids":{"imdb_id":"tt0068646"}}"""
                else -> """{"total_pages":1,"results":[{"id":238,"title":"Baba","vote_average":8.687,"genre_ids":[]},{"id":239,"title":"Unrated","vote_average":0,"genre_ids":[]}]}"""
            }
        }
        val items = HomeCatalogParser.parseCatalog(client.catalog("movie", "tmdb_trending_movies", emptyMap()).toString())
        assertEquals(listOf("8.7", null), items.map { it.tmdbRating })
        assertTrue(items.all { it.imdbRating == null })
        val meta = MetaDetailsParser.parse(client.meta("movie", "tmdb:238").toString())
        assertEquals("8.7", meta.tmdbRating)
        assertNull(meta.imdbRating)
    }

    @Test fun `static addon pagination retains existing raw count behavior`() {
        assertEquals(40, catalogNextSkip("""{"metas":[]}""", 20, 20))
        assertNull(catalogNextSkip("""{"metas":[],"nuvioNextSkip":null}""", 20, 7))
    }

    @Test fun `series preserves interactive cast creators logo and distinct season artwork`() = runBlocking {
        val client = client { url ->
            when (url.encodedPath) {
                "/3/tv/1413" -> """{"id":1413,"name":"Suits","external_ids":{"imdb_id":"tt1632701"},"created_by":[{"id":123,"name":"Aaron Korsh","profile_path":"/creator.jpg"}],"aggregate_credits":{"cast":[{"id":42,"name":"Gabriel Macht","profile_path":"/actor.jpg","roles":[{"character":"Harvey Specter"}]}],"crew":[{"id":55,"name":"Director","profile_path":"/director.jpg","jobs":[{"job":"Director"}]}]},"images":{"logos":[{"file_path":"/english.png","iso_639_1":"en"}]},"seasons":[{"season_number":1,"poster_path":"/s1.jpg"},{"season_number":2,"poster_path":"/s2.jpg"}]}"""
                else -> """{"episodes":[{"episode_number":1,"name":"Pilot","still_path":"/episode.jpg"}]}"""
            }
        }
        val meta = MetaDetailsParser.parse(client.meta("series", "tmdb:1413").toString())
        assertEquals(42, meta.cast.single().tmdbId)
        assertEquals("Harvey Specter", meta.cast.single().role)
        assertTrue(meta.cast.single().photo!!.endsWith("/actor.jpg"))
        assertEquals(setOf(55, 123), meta.creativeTeam.map { it.tmdbId }.toSet())
        assertTrue(meta.logo!!.endsWith("/english.png"))
        assertNotEquals(meta.seasonPosters[1], meta.seasonPosters[2])
        assertEquals(2, meta.videos.size)
        assertNotEquals(meta.videos[0].seasonPoster, meta.videos[1].seasonPoster)
    }

    @Test fun `logo language preference falls back to English then neutral`() {
        val images = Json.parseToJsonElement("""{"logos":[{"file_path":"/neutral.png","iso_639_1":null},{"file_path":"/en.png","iso_639_1":"en"},{"file_path":"/tr.png","iso_639_1":"tr"}]}""").jsonObject
        assertTrue(tmdbLogoMeta(images, "tr-TR")!!.endsWith("/tr.png"))
        assertTrue(tmdbLogoMeta(images, "fr-FR")!!.endsWith("/en.png"))
        assertNull(tmdbLogoMeta(null, "tr-TR"))
    }

    @Test fun `identical cast names retain different TMDB identities and name-only fallbacks do not duplicate them`() {
        val meta = MetaDetailsParser.parse("""{"meta":{"id":"tmdb:1","type":"movie","name":"Fixture","cast":["Same Name"],"app_extras":{"cast":[{"name":"Same Name","tmdbId":1,"photo":"https://example.invalid/one.jpg"},{"name":"Same Name","tmdbId":2,"photo":"https://example.invalid/two.jpg"}]}}}""")
        assertEquals(2, meta.cast.size)
        assertEquals(setOf(1,2), meta.cast.map { it.tmdbId }.toSet())
        assertEquals(2, meta.cast.map { it.photo }.distinct().size)
    }

    @Test fun `trailing year filters the search and an empty filtered search retries the text as typed`() = runBlocking {
        val urls = mutableListOf<Url>()
        val client = client { url ->
            urls += url
            when {
                url.encodedPath.endsWith("external_ids") -> """{"imdb_id":"tt1856101"}"""
                url.parameters["year"] == "2049" -> """{"page":1,"total_pages":0,"total_results":0,"results":[]}"""
                else -> """{"page":1,"total_pages":1,"total_results":1,"results":[{"id":335984,"title":"Blade Runner 2049","genre_ids":[]}]}"""
            }
        }
        val items = HomeCatalogParser.parseCatalog(client.catalog("movie", "tmdb_trending_movies", mapOf("search" to "blade runner 2049")).toString())
        assertEquals(listOf("Blade Runner 2049"), items.map { it.name })
        val searches = urls.filter { it.encodedPath == "/3/search/movie" }
        assertEquals(listOf("blade runner", "blade runner 2049"), searches.map { it.parameters["query"] })
        assertEquals(listOf("2049", null), searches.map { it.parameters["year"] })
    }

    @Test fun `series search uses first air date year and keeps the filter when it finds something`() = runBlocking {
        val urls = mutableListOf<Url>()
        val client = client { url ->
            urls += url
            if (url.encodedPath.endsWith("external_ids")) """{"imdb_id":null}"""
            else """{"page":1,"total_pages":1,"total_results":1,"results":[{"id":1,"name":"Dune","genre_ids":[]}]}"""
        }
        client.catalog("series", "tmdb_popular_series", mapOf("search" to "dune (2021)"))
        val search = urls.first { it.encodedPath == "/3/search/tv" }
        assertEquals("dune", search.parameters["query"])
        assertEquals("2021", search.parameters["first_air_date_year"])
    }

    @Test fun `a year that belongs to the title is found ahead of the year filtered hits`() = runBlocking {
        val client = client { url ->
            when {
                url.encodedPath.endsWith("external_ids") -> """{"imdb_id":null}"""
                url.parameters["first_air_date_year"] == "1999" ->
                    """{"page":1,"total_pages":1,"total_results":2,"results":[{"id":2,"name":"Space Cases","genre_ids":[]},{"id":1,"name":"Space: 1999","genre_ids":[]}]}"""
                else -> """{"page":1,"total_pages":1,"total_results":1,"results":[{"id":1,"name":"Space: 1999","genre_ids":[]}]}"""
            }
        }
        val items = HomeCatalogParser.parseCatalog(client.catalog("series", "tmdb_popular_series", mapOf("search" to "space 1999")).toString())
        assertEquals(listOf("Space: 1999", "Space Cases"), items.map { it.name })
    }

    @Test fun `IMDb ID search finds the title through TMDB find`() = runBlocking {
        val client = client { url ->
            assertEquals("/3/find/tt1160419", url.encodedPath)
            assertEquals("imdb_id", url.parameters["external_source"])
            """{"movie_results":[{"id":438631,"title":"Dune: Çöl Gezegeni","genre_ids":[878]}],"tv_results":[]}"""
        }
        val data = client.catalog("movie", "tmdb_trending_movies", mapOf("search" to "https://www.imdb.com/title/tt1160419/"))
        val item = HomeCatalogParser.parseCatalog(data.toString()).single()
        assertEquals("tt1160419", item.id)
        assertNull(catalogNextSkip(data.toString(), 0, 1))
        val series = client { """{"movie_results":[{"id":438631,"title":"Dune"}],"tv_results":[]}""" }
            .catalog("series", "tmdb_popular_series", mapOf("search" to "tt1160419"))
        assertTrue(HomeCatalogParser.parseCatalog(series.toString()).isEmpty())
    }

    @Test fun `TMDB link opens that title only in the matching media row`() = runBlocking {
        val requested = mutableListOf<String>()
        val client = client { url ->
            requested += url.encodedPath
            when (url.encodedPath) {
                "/3/tv/1396/external_ids" -> """{"imdb_id":"tt0903747"}"""
                "/3/tv/1396" -> """{"id":1396,"name":"Breaking Bad","genres":[{"id":18,"name":"Dram"}]}"""
                else -> error("unexpected ${url.encodedPath}")
            }
        }
        val link = "https://www.themoviedb.org/tv/1396-breaking-bad"
        val item = HomeCatalogParser.parseCatalog(client.catalog("series", "tmdb_popular_series", mapOf("search" to link)).toString()).single()
        assertEquals("tt0903747", item.id)
        assertEquals(listOf("Dram"), item.genres)
        assertTrue(HomeCatalogParser.parseCatalog(client.catalog("movie", "tmdb_trending_movies", mapOf("search" to link)).toString()).isEmpty())
        assertTrue(requested.none { it.startsWith("/3/movie") })
    }

    @Test fun `untranslated title falls back to the original title`() = runBlocking {
        val client = client { url ->
            when {
                url.encodedPath.endsWith("external_ids") -> """{"imdb_id":null}"""
                url.encodedPath == "/3/discover/movie" -> """{"total_pages":1,"results":[{"id":5,"title":"","original_title":"Original","genre_ids":[]}]}"""
                else -> """{"total_pages":1,"results":[{"id":6,"name":null,"original_name":"Show","genre_ids":[]}]}"""
            }
        }
        assertEquals("Original", HomeCatalogParser.parseCatalog(client.catalog("movie", "tmdb_trending_movies", emptyMap()).toString()).single().name)
        assertEquals("Show", HomeCatalogParser.parseCatalog(client.catalog("series", "tmdb_popular_series", emptyMap()).toString()).single().name)
    }

    @Test fun `empty Turkish overview is filled from one English request`() = runBlocking {
        val languages = mutableListOf<String?>()
        val client = client { url ->
            languages += url.parameters["language"]
            if (url.parameters["language"] == "en-US") """{"id":7,"title":"Seven","overview":"English overview"}"""
            else """{"id":7,"title":"Yedi","overview":"","external_ids":{"imdb_id":"tt0114369"}}"""
        }
        val meta = MetaDetailsParser.parse(client.meta("movie", "tmdb:7").toString())
        assertEquals("English overview", meta.description)
        assertEquals(listOf<String?>("tr-TR", "en-US"), languages)
    }

    @Test fun `a failed season is retried once and otherwise left out`() = runBlocking {
        var seasonTwoAttempts = 0
        val details = """{"id":1413,"name":"Suits","overview":"x","external_ids":{"imdb_id":"tt1632701"},"seasons":[{"season_number":1},{"season_number":2},{"season_number":3}]}"""
        val client = client { url ->
            when (url.encodedPath) {
                "/3/tv/1413" -> details
                "/3/tv/1413/season/2" -> if (++seasonTwoAttempts == 1) error("timeout") else """{"episodes":[{"episode_number":1}]}"""
                "/3/tv/1413/season/3" -> error("HTTP 500")
                else -> """{"episodes":[{"episode_number":1},{"episode_number":2}]}"""
            }
        }
        val meta = MetaDetailsParser.parse(client.meta("series", "tmdb:1413").toString())
        assertEquals(2, seasonTwoAttempts)
        assertEquals(listOf(1 to 1, 1 to 2, 2 to 1), meta.videos.map { it.season to it.episode })

        val allFailing = client { url -> if (url.encodedPath == "/3/tv/1413") details else error("HTTP 500") }
        assertFailsWith<IllegalStateException> { allFailing.meta("series", "tmdb:1413") }
        Unit
    }

    @Test fun `failed IMDb lookup is not cached but a real missing IMDb ID is`() = runBlocking {
        var externalIdCalls = 0
        var failLookup = true
        val client = client { url ->
            if (url.encodedPath.endsWith("external_ids")) {
                externalIdCalls++
                if (failLookup) error("network") else """{"imdb_id":"tt0000999"}"""
            } else """{"total_pages":1,"results":[{"id":999,"title":"Test","genre_ids":[]}]}"""
        }
        assertEquals("tmdb:999", HomeCatalogParser.parseCatalog(client.catalog("movie", "tmdb_trending_movies", emptyMap()).toString()).single().id)
        failLookup = false
        assertEquals("tt0000999", HomeCatalogParser.parseCatalog(client.catalog("movie", "tmdb_trending_movies", emptyMap()).toString()).single().id)
        assertEquals(2, externalIdCalls)

        var missingCalls = 0
        val missing = client { url ->
            if (url.encodedPath.endsWith("external_ids")) { missingCalls++; """{"imdb_id":null}""" }
            else """{"total_pages":1,"results":[{"id":5,"title":"Test","genre_ids":[]}]}"""
        }
        repeat(2) { missing.catalog("movie", "tmdb_trending_movies", emptyMap()) }
        assertEquals(1, missingCalls)
    }

    private fun client(fetch: (Url) -> String) = TmdbCatalogClient("tr-TR", { "test-key" }) { url, _ -> fetch(Url(url)) }
}
