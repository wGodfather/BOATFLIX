package com.nuvio.app.features.tmdb

import com.nuvio.app.features.addons.httpGetText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** The public BOAT configuration supplies metadata credentials when no personal/build key exists. */
internal object BoatTmdbConfiguration {
    private val mutex = Mutex()
    private var providerKey: String? = null

    suspend fun apiKey(): String = TmdbSettingsRepository.effectiveApiKey().ifBlank {
        try { withTimeoutOrNull(5_000L) { mutex.withLock {
            providerKey ?: Json.parseToJsonElement(httpGetText(CONFIG_URL)).jsonObject
                .get("api_keys")?.jsonObject?.get("tmdb")?.jsonPrimitive?.contentOrNull
                ?.takeIf(String::isNotBlank)?.also { providerKey = it }
                ?: ""
        } } ?: ""
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { "" }
    }

    private const val CONFIG_URL = "https://raw.githubusercontent.com/wGodfather/BOAT/main/config.json"
}
