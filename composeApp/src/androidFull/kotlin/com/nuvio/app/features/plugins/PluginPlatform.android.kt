package com.nuvio.app.features.plugins

import android.content.Context
import android.content.SharedPreferences
import com.nuvio.app.core.network.IPv4FirstDns
import com.nuvio.app.features.plugins.runtime.network.LOCAL_NETWORK_BLOCKED
import com.nuvio.app.features.plugins.runtime.network.isBlockedPluginAddress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Dns
import java.net.InetAddress
import java.net.UnknownHostException

internal object PluginStorage {
    private const val preferencesName = "nuvio_plugins"
    private const val pluginsStateKey = "plugins_state"
    private const val scraperCodeDirectoryName = "nuvio_plugin_scrapers"

    private var preferences: SharedPreferences? = null
    private var scraperCodeStore: PluginScraperCodeFileStore? = null

    fun initialize(context: Context) {
        preferences = context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
        scraperCodeStore = PluginScraperCodeFileStore(context.filesDir.resolve(scraperCodeDirectoryName))
    }

    fun loadState(profileId: Int): String? =
        preferences?.getString("${pluginsStateKey}_$profileId", null)

    fun saveState(profileId: Int, payload: String) {
        preferences
            ?.edit()
            ?.putString("${pluginsStateKey}_$profileId", payload)
            ?.apply()
    }

    fun hasScraperCode(profileId: Int, scraperId: String): Boolean =
        scraperCodeStore?.contains(profileId, scraperId) == true

    fun loadScraperCode(profileId: Int, scraperId: String): String? =
        scraperCodeStore?.load(profileId, scraperId)

    fun saveScraperCode(
        profileId: Int,
        scraperId: String,
        code: String,
        overwrite: Boolean,
    ): Boolean = scraperCodeStore?.save(profileId, scraperId, code, overwrite) == true

    fun loadScraperSettings(scraperId: String): String? =
        preferences?.getString("settings_${scraperId}", null)

    fun saveScraperSettings(scraperId: String, payload: String) {
        preferences
            ?.edit()
            ?.putString("settings_${scraperId}", payload)
            ?.apply()
    }
}

internal fun currentPluginPlatform(): String = "android"

internal fun currentPluginPlatformTags(): Set<String> = setOf(currentPluginPlatform())

internal fun currentEpochMillis(): Long = System.currentTimeMillis()

/** Addresses [host] resolves to, so plugin fetches to names pointing at local addresses can be refused. */
internal suspend fun resolvePluginHostAddresses(host: String): List<ByteArray>? =
    withContext(Dispatchers.IO) {
        // An unresolvable name is left to the HTTP client, which fails the request.
        try { InetAddress.getAllByName(host).map { it.address } } catch (_: UnknownHostException) { null }
    }

private val pluginHostDns = IPv4FirstDns()

/**
 * DNS of the client that sends plugin fetches: the name is resolved once and the request fails unless every
 * address passes the plugin network policy, so OkHttp connects only to checked addresses and a second, different
 * answer (DNS rebinding) cannot reach a local address. TLS still uses the URL host name. IP literals never get
 * here (OkHttp does not resolve them); their URL check already covers them.
 */
internal object PluginFetchDns : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        val addresses = pluginHostDns.lookup(hostname)
        if (addresses.any { isBlockedPluginAddress(it.address) }) throw UnknownHostException(LOCAL_NETWORK_BLOCKED)
        return addresses
    }
}
