package com.nuvio.app.features.p2p

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

internal const val TORRSERVER_MEMORY_CACHE_BYTES = 256L * 1024 * 1024
internal const val TORRSERVER_CONNECTIONS_LIMIT = 200

/**
 * settings.json written before each TorrServer launch. The user's P2P cache size becomes a disk
 * cache (deep read-ahead for 4K); "none" keeps a 256 MiB RAM cache. Everything else stays at
 * TorrServer's defaults except the per-torrent peer limit, which the default of 25 starves 4K sources of,
 * and uploading, which follows the user's P2P setting.
 */
internal fun torrServerSettingsJson(
    cacheSize: P2pCacheSize,
    cacheDirectory: File,
    enableUpload: Boolean = true,
): String {
    val useDisk = cacheSize.bytes > 0L
    val settings = buildJsonObject {
        putJsonObject("BitTorr") {
            put("CacheSize", if (useDisk) cacheSize.bytes else TORRSERVER_MEMORY_CACHE_BYTES)
            put("UseDisk", useDisk)
            put("TorrentsSavePath", if (useDisk) cacheDirectory.absolutePath else "")
            put("RemoveCacheOnDrop", true)
            put("ConnectionsLimit", TORRSERVER_CONNECTIONS_LIMIT)
            put("ReaderReadAHead", 95)
            put("PreloadCache", 50)
            put("TorrentDisconnectTimeout", 30)
            put("PeersListenPort", 0)
            put("DisableUPNP", false)
            put("DisableDHT", false)
            put("DisablePEX", false)
            put("DisableTCP", false)
            put("DisableUTP", false)
            put("DisableUpload", !enableUpload)
            put("DownloadRateLimit", 0)
            put("UploadRateLimit", 0)
            put("EnableLPD", true)
            put("EnableIPv6", false)
            put("EnableDebug", false)
            put("ResponsiveMode", true)
            put("RetrackersMode", 1)
            put("StoreSettingsInJson", true)
        }
    }
    return Json { prettyPrint = true }.encodeToString(kotlinx.serialization.json.JsonObject.serializer(), settings)
}
