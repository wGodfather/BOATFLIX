package com.nuvio.app.features.calendar

import co.touchlab.kermit.Logger
import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import com.nuvio.app.core.time.isoEpochDay
import com.nuvio.app.core.time.parseIsoCalendarDate
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.buildAddonResourceUrl
import com.nuvio.app.features.addons.enabledAddons
import com.nuvio.app.features.addons.fetchAddonResponseText
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaDetailsParser
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.tmdb.TmdbService
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.concurrent.Volatile

internal data class CalendarUiState(
    val isLoading: Boolean = false,
    val hasLoaded: Boolean = false,
    val episodes: List<CalendarEpisode> = emptyList(),
    val requestedSeriesCount: Int = 0,
    val failedSeriesCount: Int = 0,
) {
    val allSeriesFailed: Boolean
        get() = hasLoaded && requestedSeriesCount > 0 && failedSeriesCount >= requestedSeriesCount
}

/**
 * Loads the dated episodes of the followed series. A series already held by the details cache
 * costs no request; any other costs one addon `meta` request (a second addon is tried only when
 * the first fails), without the TMDB enrichment the details page adds, which is several requests
 * per title. Results are kept in memory per series for [CacheTtlMs].
 */
internal object CalendarRepository {
    private const val FetchConcurrency = 4
    private const val MaxAddonAttemptsPerSeries = 2
    private const val AddonFetchTimeoutMs = 8_000L
    private const val IdLookupTimeoutMs = 5_000L
    private const val ManifestsReadyTimeoutMs = 10_000L
    private const val CacheTtlMs = 60L * 60L * 1_000L

    private class CachedSeries(
        val episodes: List<CalendarEpisode>,
        val fetchedAtEpochMs: Long,
    )

    private val log = Logger.withTag("Calendar")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val cacheMutex = Mutex()
    private val cache = mutableMapOf<String, CachedSeries>()
    private var cacheProfileId: Int? = null

    private val _uiState = MutableStateFlow(CalendarUiState())
    val uiState: StateFlow<CalendarUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null
    private var stateProfileId: Int? = null

    @Volatile
    private var loadGeneration = 0

    /** Call from the main thread. A newer call replaces a load still in flight. */
    fun load(series: List<CalendarSeries>, forceRefresh: Boolean = false) {
        val profileId = ProfileRepository.activeProfileId
        val generation = loadGeneration + 1
        loadGeneration = generation
        loadJob?.cancel()
        if (stateProfileId != profileId) {
            stateProfileId = profileId
            _uiState.value = CalendarUiState(isLoading = true)
        }
        loadJob = scope.launch {
            try {
                runLoad(series, profileId, forceRefresh, generation)
            } catch (error: Throwable) {
                currentCoroutineContext().ensureActive()
                log.w { "Calendar load failed: ${error.message}" }
                publish(
                    generation,
                    CalendarUiState(
                        hasLoaded = true,
                        requestedSeriesCount = series.size,
                        failedSeriesCount = series.size,
                    ),
                )
            }
        }
    }

    private fun publish(generation: Int, state: CalendarUiState) {
        if (generation == loadGeneration) {
            _uiState.value = state
        }
    }

    private suspend fun runLoad(
        series: List<CalendarSeries>,
        profileId: Int,
        forceRefresh: Boolean,
        generation: Int,
    ) {
        val nowEpochMs = EpisodeReleaseDatePlatform.nowEpochMs()
        val wantedKeys = series.mapTo(mutableSetOf()) { it.key }
        val cachedEpisodesByKey = cacheMutex.withLock {
            if (cacheProfileId != profileId || forceRefresh) cache.clear()
            cacheProfileId = profileId
            val iterator = cache.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                val ageMs = nowEpochMs - entry.value.fetchedAtEpochMs
                if (entry.key !in wantedKeys || ageMs < 0L || ageMs > CacheTtlMs) iterator.remove()
            }
            cache.mapValues { it.value.episodes }
        }
        val cachedEpisodes = cachedEpisodesByKey.values.flatten()
        val pending = series.filter { it.key !in cachedEpisodesByKey }

        publish(
            generation,
            CalendarUiState(
                isLoading = pending.isNotEmpty(),
                hasLoaded = pending.isEmpty(),
                episodes = cachedEpisodes,
                requestedSeriesCount = series.size,
            ),
        )
        if (pending.isEmpty()) return

        AddonRepository.initialize()
        withTimeoutOrNull(ManifestsReadyTimeoutMs) {
            AddonRepository.awaitManifestsLoaded()
        }

        // One day of slack so a cached series still covers the window after midnight.
        val minEpochDay = parseIsoCalendarDate(CurrentDateProvider.todayIsoDate())
            ?.let { today -> isoEpochDay(today) - CalendarPastDays - 1L }
            ?: Long.MIN_VALUE
        val semaphore = Semaphore(FetchConcurrency)
        val results = coroutineScope {
            pending.map { item ->
                async {
                    semaphore.withPermit {
                        val episodes = fetchEpisodes(item, minEpochDay)
                        if (episodes != null) {
                            cacheMutex.withLock {
                                if (cacheProfileId == profileId) {
                                    cache[item.key] = CachedSeries(
                                        episodes = episodes,
                                        fetchedAtEpochMs = EpisodeReleaseDatePlatform.nowEpochMs(),
                                    )
                                }
                            }
                        }
                        episodes
                    }
                }
            }.awaitAll()
        }

        publish(
            generation,
            CalendarUiState(
                isLoading = false,
                hasLoaded = true,
                episodes = cachedEpisodes + results.flatMap { it.orEmpty() },
                requestedSeriesCount = series.size,
                failedSeriesCount = results.count { it == null },
            ),
        )
    }

    /** Null when no metadata could be loaded for [series]; throws only when this load is cancelled. */
    private suspend fun fetchEpisodes(series: CalendarSeries, minEpochDay: Long): List<CalendarEpisode>? {
        val meta = try {
            MetaDetailsRepository.peek(series.type, series.id) ?: fetchAddonMeta(series)
        } catch (error: Throwable) {
            currentCoroutineContext().ensureActive()
            log.w { "Failed to load episodes for ${series.key}: ${error.message}" }
            null
        }
        if (meta == null) return null
        return extractCalendarEpisodes(series = series, meta = meta, minEpochDay = minEpochDay)
    }

    private suspend fun fetchAddonMeta(series: CalendarSeries): MetaDetails? {
        val lookupId = resolveLookupId(series)
        val manifests = AddonRepository.uiState.value.addons
            .enabledAddons()
            .mapNotNull { it.manifest }
            .filter { manifest ->
                manifest.resources.any { resource ->
                    resource.name == "meta" &&
                        resource.types.contains(series.type) &&
                        (resource.idPrefixes.isEmpty() || resource.idPrefixes.any { lookupId.startsWith(it) })
                }
            }
            .take(MaxAddonAttemptsPerSeries)

        for (manifest in manifests) {
            val url = buildAddonResourceUrl(
                manifestUrl = manifest.transportUrl,
                resource = "meta",
                type = series.type,
                id = lookupId,
            )
            val meta = try {
                withTimeoutOrNull(AddonFetchTimeoutMs) {
                    MetaDetailsParser.parse(fetchAddonResponseText(url))
                }
            } catch (error: Throwable) {
                // A timeout inside the HTTP layer is a failed request, not a cancelled load.
                currentCoroutineContext().ensureActive()
                log.w { "Meta request failed for ${series.key} (${manifest.name}): ${error.message}" }
                null
            }
            if (meta != null) return meta
        }
        return null
    }

    /** Same id mapping as the details page: addons are asked with the IMDb id of a tmdb: item. */
    private suspend fun resolveLookupId(series: CalendarSeries): String {
        val tmdbId = series.id
            .takeIf { it.startsWith("tmdb:", ignoreCase = true) }
            ?.substringAfter(':')
            ?.substringBefore(':')
            ?.toIntOrNull()
            ?: return series.id

        return withTimeoutOrNull(IdLookupTimeoutMs) {
            TmdbService.tmdbToImdb(tmdbId = tmdbId, mediaType = series.type)
        }
            ?.takeIf { it.isNotBlank() }
            ?: series.id
    }
}
