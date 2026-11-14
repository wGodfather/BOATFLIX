package com.nuvio.app.features.details

import co.touchlab.kermit.Logger
import com.nuvio.app.features.addons.httpRequestRaw
import com.nuvio.app.features.library.LibraryClock
import com.nuvio.app.features.tmdb.TmdbService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

enum class TitleRatingSource {
    IMDB,
    TMDB,
}

data class TitleRating(
    val source: TitleRatingSource,
    val value: String,
)

/**
 * The title rating shown on the details screen. A real IMDb rating (from the meta itself or from
 * the IMDb lookup) wins; otherwise the TMDB score is shown under its own TMDB label. While the
 * lookup is still running nothing is shown, so a TMDB score never flashes before the IMDb one.
 */
internal fun resolveTitleRating(
    imdbRating: String?,
    tmdbRating: String?,
    lookupPending: Boolean,
    lookedUpImdbRating: String?,
): TitleRating? {
    validRatingOrNull(imdbRating)?.let { return TitleRating(TitleRatingSource.IMDB, it) }
    if (lookupPending) return null
    validRatingOrNull(lookedUpImdbRating)?.let { return TitleRating(TitleRatingSource.IMDB, it) }
    validRatingOrNull(tmdbRating)?.let { return TitleRating(TitleRatingSource.TMDB, it) }
    return null
}

internal fun validRatingOrNull(raw: String?): String? =
    raw?.trim()?.takeIf { value -> value.toDoubleOrNull()?.let { it > 0.0 } == true }

/**
 * Title-level IMDb rating read from the public Cinemeta addon (keyed by IMDb id, no API key).
 * Used only by the details screen: one request per opened title, cached.
 */
object ImdbRatingRepository {
    private data class CacheEntry(
        val rating: String?,
        val expiresAtMs: Long,
    )

    private val log = Logger.withTag("ImdbRatingRepo")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()
    private val cache = mutableMapOf<String, CacheEntry>()
    private val inFlight = mutableMapOf<String, Deferred<String?>>()

    suspend fun getRating(
        type: String,
        id: String,
        imdbId: String?,
    ): String? {
        val cinemetaType = cinemetaType(type) ?: return null
        val directImdbId = extractImdbId(imdbId) ?: extractImdbId(id)
        val tmdbId = if (directImdbId == null) extractTmdbId(id) else null
        if (directImdbId == null && tmdbId == null) return null

        val cacheKey = "$cinemetaType:${directImdbId ?: "tmdb:$tmdbId"}"
        val now = LibraryClock.nowEpochMs()
        mutex.withLock {
            cache[cacheKey]?.let { cached ->
                if (cached.expiresAtMs > now) return cached.rating
                cache.remove(cacheKey)
            }
        }

        val deferred = mutex.withLock {
            inFlight[cacheKey] ?: scope.async {
                try {
                    fetchRating(cinemetaType, directImdbId, tmdbId).also { rating ->
                        mutex.withLock {
                            cache[cacheKey] = CacheEntry(
                                rating = rating,
                                // A failed request also yields null: retry it soon.
                                expiresAtMs = LibraryClock.nowEpochMs() +
                                    if (rating == null) EMPTY_CACHE_TTL_MS else CACHE_TTL_MS,
                            )
                        }
                    }
                } finally {
                    mutex.withLock {
                        inFlight.remove(cacheKey)
                    }
                }
            }.also { created ->
                inFlight[cacheKey] = created
            }
        }

        return deferred.await()
    }

    private suspend fun fetchRating(
        cinemetaType: String,
        imdbId: String?,
        tmdbId: Int?,
    ): String? {
        return try {
            val resolvedImdbId = imdbId
                ?: tmdbId?.let { extractImdbId(TmdbService.tmdbToImdb(tmdbId = it, mediaType = cinemetaType)) }
                ?: return null
            val response = httpRequestRaw(
                method = "GET",
                url = "$CINEMETA_BASE_URL/meta/$cinemetaType/$resolvedImdbId.json",
                headers = mapOf("Accept" to "application/json"),
                body = "",
            )
            if (response.status !in 200..299 || response.body.isBlank()) {
                log.w { "IMDb rating request failed for $resolvedImdbId (${response.status})" }
                return null
            }
            parseCinemetaRating(response.body)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            log.w(error) { "IMDb rating request failed for ${imdbId ?: "tmdb:$tmdbId"}" }
            null
        }
    }

    internal fun parseCinemetaRating(payload: String): String? {
        val root = runCatching { json.parseToJsonElement(payload) }.getOrNull() as? JsonObject ?: return null
        val meta = root["meta"] as? JsonObject ?: return null
        return validRatingOrNull((meta["imdbRating"] as? JsonPrimitive)?.contentOrNull)
    }

    internal fun cinemetaType(type: String): String? =
        when (type.trim().lowercase()) {
            "movie", "film" -> "movie"
            "series", "show", "tv", "tvshow" -> "series"
            else -> null
        }

    internal fun extractImdbId(value: String?): String? =
        value
            ?.trim()
            ?.substringBefore(':')
            ?.takeIf { IMDB_ID_REGEX.matches(it) }

    internal fun extractTmdbId(value: String?): Int? =
        value
            ?.trim()
            ?.takeIf { it.startsWith("tmdb:", ignoreCase = true) }
            ?.substringAfter(':')
            ?.substringBefore(':')
            ?.toIntOrNull()
            ?.takeIf { it > 0 }

    private val IMDB_ID_REGEX = Regex("tt\\d+")
    private const val CINEMETA_BASE_URL = "https://v3-cinemeta.strem.io"
    private const val CACHE_TTL_MS = 6L * 60L * 60L * 1000L
    private const val EMPTY_CACHE_TTL_MS = 2L * 60L * 1000L
}
