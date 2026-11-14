package com.nuvio.app.features.tmdb

import com.nuvio.app.features.addons.httpGetText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/**
 * Original, alternative and translated titles of a film or series (TMDB), so a file named in another language
 * can be verified. Looked up once per title in the background and kept for the session; until the lookup has
 * finished, or when it fails, [cached] is empty and verification uses only the titles it already had.
 */
internal object TmdbAlternativeTitles {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mutex = Mutex()
    private val titles = linkedMapOf<String, List<String>>()
    private val requested = mutableSetOf<String>()

    /** Starts the lookup when it has not run yet; never waits for it. */
    suspend fun request(type: String, videoId: String) {
        val key = key(type, videoId) ?: return
        mutex.withLock { if (!requested.add(key)) return }
        scope.launch {
            val found = withTimeoutOrNull(15_000L) { fetch(key.substringBefore(':'), key.substringAfter(':')) }
            mutex.withLock {
                if (found == null) { requested.remove(key); return@withLock } // A later request may try again.
                titles[key] = found
                if (titles.size > 200) titles.keys.first().let { oldest -> titles.remove(oldest); requested.remove(oldest) }
            }
        }
    }

    suspend fun cached(type: String, videoId: String): List<String> {
        val key = key(type, videoId) ?: return emptyList()
        return mutex.withLock { titles[key].orEmpty() }
    }

    private fun key(type: String, videoId: String): String? {
        val mediaType = TmdbService.normalizeMediaType(type).takeIf { it == "movie" || it == "tv" } ?: return null
        val imdbId = Regex("tt[0-9]+").find(videoId)?.value ?: return null
        return "$mediaType:$imdbId"
    }

    private suspend fun fetch(mediaType: String, imdbId: String): List<String>? = try {
        val tmdbId = TmdbService.ensureTmdbId(imdbId, mediaType)
        val apiKey = BoatTmdbConfiguration.apiKey()
        if (tmdbId == null || apiKey.isBlank()) null
        else parseTmdbAlternativeTitles(httpGetText(buildTmdbUrl("$mediaType/$tmdbId", apiKey,
            mapOf("append_to_response" to "alternative_titles,translations"))))
    } catch (error: CancellationException) { throw error } catch (_: Exception) { null }
}

/** Titles from a TMDB movie or tv details response with `alternative_titles,translations` appended. */
internal fun parseTmdbAlternativeTitles(body: String): List<String> {
    fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
    fun JsonObject.objects(key: String) = (this[key] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
    val root = Json.parseToJsonElement(body).jsonObject
    val alternative = root["alternative_titles"] as? JsonObject // Movies list "titles", series "results".
    val translations = (root["translations"] as? JsonObject)?.objects("translations").orEmpty()
    return (listOfNotNull(root.text("original_title"), root.text("original_name"), root.text("title"), root.text("name")) +
        (alternative?.objects("titles").orEmpty() + alternative?.objects("results").orEmpty()).mapNotNull { it.text("title") } +
        translations.mapNotNull { (it["data"] as? JsonObject)?.let { data -> data.text("title") ?: data.text("name") } }).distinct()
}
