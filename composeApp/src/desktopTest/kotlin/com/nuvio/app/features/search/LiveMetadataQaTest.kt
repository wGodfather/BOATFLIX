package com.nuvio.app.features.search

import com.nuvio.app.features.tmdb.TmdbMetadataService
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import kotlin.test.*

class LiveMetadataQaTest {
    @Test fun alPacinoSearchOpensHisActualFilmography() = runBlocking {
        assumeTrue(System.getenv("BOATFLIX_LIVE_METADATA_QA") == "1")
        val actor = TmdbMetadataService.searchPeople("Al Pacino")?.firstOrNull { it.id == 1158 }
        assertNotNull(actor)
        assertFalse(actor.preferCrew)
        val detail = TmdbMetadataService.fetchPersonDetail(actor.id, false)
        assertNotNull(detail)
        assertTrue(detail.movieCredits.any { it.id == "tmdb:238" }, "The Godfather must be in Al Pacino's filmography")
    }
    @Test fun nolanSearchAndGenreDiscoveryUseTmdb() = runBlocking {
        assumeTrue(System.getenv("BOATFLIX_LIVE_METADATA_QA") == "1")
        val director = TmdbMetadataService.searchPeople("Christopher Nolan")?.firstOrNull { it.id == 525 }
        assertNotNull(director)
        assertTrue(director.preferCrew)
        val horror = TmdbMetadataService.fetchGenreCatalog(27, "movie")
        assertTrue(horror.items.isNotEmpty())
        assertEquals(2, horror.nextSkip)
        val second = TmdbMetadataService.fetchGenreCatalog(27, "movie", 2)
        assertTrue(second.items.isNotEmpty())
        assertNotEquals(horror.items.first().id, second.items.first().id)
    }
}
