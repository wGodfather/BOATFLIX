package com.nuvio.app.features.search

import com.nuvio.app.features.tmdb.TmdbMetadataService
import kotlinx.atomicfu.atomic
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

data class PersonSearchPreview(val id: Int, val name: String, val photo: String?, val department: String?) {
    val preferCrew: Boolean get() = department == "Directing" || department == "Writing"
}

data class PersonSearchState(val query: String = "", val people: List<PersonSearchPreview> = emptyList(),
    val loading: Boolean = false, val failed: Boolean = false, internal val requestId: Long = 0)

@Serializable internal data class TmdbPeopleSearchResponse(val results: List<TmdbSearchPerson> = emptyList())
@Serializable internal data class TmdbSearchPerson(val id: Int = 0, val name: String = "", val adult: Boolean = false,
    @SerialName("profile_path") val profilePath: String? = null,
    @SerialName("known_for_department") val department: String? = null)

internal fun TmdbPeopleSearchResponse.toPeople(): List<PersonSearchPreview> = results
    .filter { it.id > 0 && it.name.isNotBlank() && !it.adult }.distinctBy { it.id }.take(20)
    .map { PersonSearchPreview(it.id, it.name.trim(), it.profilePath?.takeIf(String::isNotBlank)
        ?.let { path -> "https://image.tmdb.org/t/p/w185$path" }, it.department) }

internal class PersonSearchController(private val scope: CoroutineScope,
    private val load: suspend (String) -> List<PersonSearchPreview>?) {
    private val state = MutableStateFlow(PersonSearchState())
    val uiState = state.asStateFlow()
    private var job: Job? = null
    private val sequence = atomic(0L)

    fun clear() { job?.cancel(); job = null; state.value = PersonSearchState() }

    fun search(query: String, force: Boolean = false) {
        val normalized = query.trim()
        if (normalized.isEmpty()) { clear(); return }
        if (!force && state.value.query == normalized && !state.value.failed) return
        job?.cancel()
        val id = sequence.incrementAndGet()
        state.value = PersonSearchState(normalized, loading = true, requestId = id)
        job = scope.launch {
            try {
                val people = load(normalized)
                ensureActive()
                state.update { current -> if (current.requestId != id) current
                    else PersonSearchState(normalized, people.orEmpty(), failed = people == null, requestId = id) }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { state.update { current -> if (current.requestId != id) current
                else PersonSearchState(normalized, failed = true, requestId = id) } }
        }
    }
}

object PersonSearchRepository {
    private val controller = PersonSearchController(CoroutineScope(SupervisorJob() + Dispatchers.Default),
        TmdbMetadataService::searchPeople)
    val uiState = controller.uiState
    fun clear() = controller.clear()
    fun search(query: String, force: Boolean = false) = controller.search(query, force)
}
