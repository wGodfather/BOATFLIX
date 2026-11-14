package com.nuvio.app.features.details

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

class ImdbEpisodeRatingsMappingTest {
    private val json = Json { ignoreUnknownKeys = true }

    private fun parse(body: String): List<SeriesGraphSeasonRatingsDto> =
        json.decodeFromString<List<SeriesGraphSeasonRatingsDto>>(body)

    @Test
    fun seriesGraphPayloadMapsEveryEpisodeOfEverySeason() {
        val payload = parse(
            """
            [{"season_number":1,"episodes":[
              {"vote_average":9.1,"num_votes":87664,"episode_number":1,"season_number":1,"tconst":"tt0959621","tmdb_season_number":1,"tmdb_episode_number":1,"imdb_rating":9.1},
              {"vote_average":8.6,"episode_number":2,"season_number":1,"tmdb_season_number":1,"tmdb_episode_number":2,"imdb_rating":8.6}
            ]},
            {"season_number":2,"episodes":[
              {"vote_average":9.3,"episode_number":1,"season_number":2,"tmdb_season_number":2,"tmdb_episode_number":1,"imdb_rating":9.3}
            ]}]
            """.trimIndent(),
        )

        assertEquals(
            mapOf((1 to 1) to 9.1, (1 to 2) to 8.6, (2 to 1) to 9.3),
            ImdbEpisodeRatingsRepository.toRatingsMap(payload),
        )
    }

    @Test
    fun tmdbNumberingIsUsedAndUnmappedImdbEpisodesAreSkipped() {
        // IMDb lists an extra episode (6x4) that TMDB does not have, so IMDb 6x5 is TMDB 6x4.
        val payload = parse(
            """
            [{"season_number":6,"episodes":[
              {"vote_average":7.0,"episode_number":3,"season_number":6,"tmdb_season_number":6,"tmdb_episode_number":3},
              {"vote_average":6.0,"episode_number":4,"season_number":6,"tmdb_season_number":null,"tmdb_episode_number":null},
              {"vote_average":8.0,"episode_number":5,"season_number":6,"tmdb_season_number":6,"tmdb_episode_number":4}
            ]},
            {"season_number":1,"episodes":[
              {"vote_average":7.5,"episode_number":62,"season_number":1,"tmdb_season_number":2,"tmdb_episode_number":62}
            ]}]
            """.trimIndent(),
        )

        assertEquals(
            mapOf((6 to 3) to 7.0, (6 to 4) to 8.0, (2 to 62) to 7.5),
            ImdbEpisodeRatingsRepository.toRatingsMap(payload),
        )
    }

    @Test
    fun payloadWithoutTmdbMappingUsesItsOwnNumbering() {
        val payload = parse(
            """[{"episodes":[{"vote_average":8.2,"episode_number":3,"season_number":2}]}]""",
        )

        assertEquals(mapOf((2 to 3) to 8.2), ImdbEpisodeRatingsRepository.toRatingsMap(payload))
    }

    @Test
    fun episodesWithoutRatingAreLeftOut() {
        val payload = parse(
            """
            [{"episodes":[
              {"vote_average":null,"episode_number":1,"season_number":1,"tmdb_season_number":1,"tmdb_episode_number":1},
              {"vote_average":0.0,"episode_number":2,"season_number":1,"tmdb_season_number":1,"tmdb_episode_number":2},
              {"episode_number":3,"season_number":1,"tmdb_season_number":1,"tmdb_episode_number":3}
            ]}]
            """.trimIndent(),
        )

        assertEquals(emptyMap<Pair<Int, Int>, Double>(), ImdbEpisodeRatingsRepository.toRatingsMap(payload))
        assertEquals(emptyMap<Pair<Int, Int>, Double>(), ImdbEpisodeRatingsRepository.toRatingsMap(emptyList()))
    }

    @Test
    fun seriesGraphIsUsedWhenNoRatingsUrlIsConfigured() {
        assertEquals("https://seriesgraph.com", SeriesGraphApi.resolveBaseUrl(""))
        assertEquals("https://seriesgraph.com", SeriesGraphApi.resolveBaseUrl("   "))
        assertEquals("https://ratings.example", SeriesGraphApi.resolveBaseUrl(" https://ratings.example "))
    }
}
