package com.nuvio.app.features.tmdb

import com.nuvio.app.features.addons.httpGetText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject

internal data class WatchProvider(val name: String, val logoUrl: String?)

internal data class WatchProviderGroups(
    val link: String?,
    val subscription: List<WatchProvider>,
    val rentOrBuy: List<WatchProvider>,
) {
    val isEmpty: Boolean get() = subscription.isEmpty() && rentOrBuy.isEmpty()
}

/** Where a film or series can be watched in one region (TMDB watch/providers, data from JustWatch). */
internal object TmdbWatchProviders {
    private const val REGION = "TR"
    private val mutex = Mutex()
    private val cache = linkedMapOf<String, WatchProviderGroups?>()

    /** Null when nothing is known (no key, no region data, request failed); never throws. */
    suspend fun load(videoId: String, type: String, fallbackImdbId: String?): WatchProviderGroups? {
        val mediaType = TmdbService.normalizeMediaType(type).takeIf { it == "movie" || it == "tv" } ?: return null
        val key = "$mediaType:$videoId"
        mutex.withLock { if (cache.containsKey(key)) return cache[key] }
        val result = try {
            withTimeoutOrNull(15_000L) {
                val tmdbId = TmdbService.ensureTmdbId(videoId, mediaType, fallbackImdbId = fallbackImdbId)
                val apiKey = BoatTmdbConfiguration.apiKey()
                if (tmdbId == null || apiKey.isBlank()) null
                else parseTmdbWatchProviders(
                    body = httpGetText(buildTmdbUrl("$mediaType/$tmdbId/watch/providers", apiKey)),
                    region = REGION,
                )
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
        mutex.withLock {
            cache[key] = result
            if (cache.size > 100) cache.remove(cache.keys.first())
        }
        return result
    }
}

private const val TMDB_LOGO_PREFIX = "https://image.tmdb.org/t/p/w92"

/** Groups the providers of [region] from a TMDB watch/providers response; null when the region has none. */
internal fun parseTmdbWatchProviders(body: String, region: String): WatchProviderGroups? {
    fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
    fun JsonObject.providers(key: String) = (this[key] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

    val root = Json.parseToJsonElement(body).jsonObject
    val entry = (root["results"] as? JsonObject)?.get(region) as? JsonObject ?: return null

    fun collect(vararg keys: String): List<WatchProvider> =
        keys.flatMap { entry.providers(it) }
            .sortedBy { (it["display_priority"] as? JsonPrimitive)?.intOrNull ?: Int.MAX_VALUE }
            .mapNotNull { item ->
                val name = item.text("provider_name") ?: return@mapNotNull null
                WatchProvider(name, item.text("logo_path")?.let { TMDB_LOGO_PREFIX + it })
            }
            .distinctBy { it.name }

    val groups = WatchProviderGroups(
        link = entry.text("link"),
        subscription = collect("flatrate", "free", "ads"),
        rentOrBuy = collect("rent", "buy"),
    )
    return groups.takeUnless { it.isEmpty }
}
