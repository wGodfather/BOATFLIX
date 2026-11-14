package com.nuvio.app.features.plugins

import com.nuvio.app.core.network.DesktopIPv4FirstDns
import com.nuvio.app.core.storage.DesktopStorage
import com.nuvio.app.features.plugins.runtime.network.LOCAL_NETWORK_BLOCKED
import com.nuvio.app.features.plugins.runtime.network.isBlockedPluginAddress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Dns
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.Locale

internal object PluginStorage {
    private const val pluginsStateKey = "plugins_state"
    private val store = DesktopStorage.store("nuvio_plugins")

    fun loadState(profileId: Int): String? =
        store.getString("${pluginsStateKey}_$profileId")

    fun saveState(profileId: Int, payload: String) {
        store.putString("${pluginsStateKey}_$profileId", payload)
    }

    fun hasScraperCode(profileId: Int, scraperId: String): Boolean =
        store.contains(scraperCodeKey(profileId, scraperId))

    fun loadScraperCode(profileId: Int, scraperId: String): String? =
        store.getString(scraperCodeKey(profileId, scraperId))

    fun saveScraperCode(
        profileId: Int,
        scraperId: String,
        code: String,
        overwrite: Boolean,
    ): Boolean {
        val key = scraperCodeKey(profileId, scraperId)
        if (!overwrite && store.contains(key)) return true
        return runCatching { store.putString(key, code) }.isSuccess
    }

    fun loadScraperSettings(scraperId: String): String? =
        store.getString("settings_${scraperId}")

    fun saveScraperSettings(scraperId: String, payload: String) {
        store.putString("settings_${scraperId}", payload)
    }

    private fun scraperCodeKey(profileId: Int, scraperId: String): String =
        "scraper_code_${profileId}_${pluginDigestHex("SHA256", scraperId)}"
}

internal fun currentPluginPlatform(): String = "desktop"

internal fun currentPluginPlatformTags(): Set<String> {
    val osName = System.getProperty("os.name").orEmpty().lowercase(Locale.ROOT)
    val osTag = when {
        osName.contains("mac") || osName.contains("darwin") -> "macos"
        osName.contains("win") -> "windows"
        osName.contains("linux") -> "linux"
        else -> null
    }
    return buildSet {
        add(currentPluginPlatform())
        add("jvm")
        osTag?.let(::add)
    }
}

internal fun currentEpochMillis(): Long = System.currentTimeMillis()

/** Name lookups for plugin fetches, both the policy check and the connection; tests replace it. */
internal var pluginHostDns: Dns = DesktopIPv4FirstDns()

/** Addresses [host] resolves to, so plugin fetches to names pointing at local addresses can be refused. */
internal suspend fun resolvePluginHostAddresses(host: String): List<ByteArray>? =
    withContext(Dispatchers.IO) {
        // An unresolvable name is left to the HTTP client, which fails the request (or hands it to a proxy).
        try { pluginHostDns.lookup(host).map { it.address } } catch (_: UnknownHostException) { null }
    }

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
