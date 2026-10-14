package com.nuvio.app.features.search

import kotlinx.coroutines.*
import kotlinx.serialization.json.Json
import kotlin.test.*

class PersonSearchTest {
    @Test fun tmdbPeopleBecomeRealProfilesRatherThanMoviePosters() {
        val people = Json { ignoreUnknownKeys = true }.decodeFromString<TmdbPeopleSearchResponse>(
            """{"results":[{"id":1158,"name":"Al Pacino","profile_path":"/portrait.jpg","known_for_department":"Acting"},
            {"id":525,"name":"Christopher Nolan","known_for_department":"Directing"}]}""").toPeople()
        assertEquals(1158, people[0].id)
        assertEquals("https://image.tmdb.org/t/p/w185/portrait.jpg", people[0].photo)
        assertFalse(people[0].preferCrew)
        assertTrue(people[1].preferCrew)
        assertNull(people[1].photo)
    }
    @Test fun invalidAdultAndDuplicatePeopleAreExcluded() {
        val response = TmdbPeopleSearchResponse(listOf(TmdbSearchPerson(0, "Invalid"), TmdbSearchPerson(1, ""),
            TmdbSearchPerson(2, "Adult", adult = true), TmdbSearchPerson(3, "Valid"), TmdbSearchPerson(3, "Duplicate")))
        assertEquals(listOf("Valid"), response.toPeople().map { it.name })
    }
    @Test fun aSlowOldQueryCannotReplaceTheNewPersonResults() = runBlocking {
        val first = CompletableDeferred<List<PersonSearchPreview>>()
        val entered = CompletableDeferred<Unit>()
        val controller = PersonSearchController(this) { query ->
            if (query == "old") { entered.complete(Unit); withContext(NonCancellable) { first.await() } }
            else listOf(PersonSearchPreview(525, "Christopher Nolan", null, "Directing"))
        }
        controller.search("old"); entered.await(); controller.search("new")
        withTimeout(2_000) { while (controller.uiState.value.loading) yield() }
        first.complete(listOf(PersonSearchPreview(1158, "Al Pacino", null, "Acting")))
        yield()
        assertEquals("new", controller.uiState.value.query)
        assertEquals(525, controller.uiState.value.people.single().id)
        controller.clear()
        assertEquals(PersonSearchState(), controller.uiState.value)
    }
}
