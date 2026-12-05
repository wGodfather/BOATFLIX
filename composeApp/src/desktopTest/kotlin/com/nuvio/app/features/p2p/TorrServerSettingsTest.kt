package com.nuvio.app.features.p2p

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TorrServerSettingsTest {
    private fun bitTorr(cacheSize: P2pCacheSize) =
        Json.parseToJsonElement(torrServerSettingsJson(cacheSize, File("C:\\data\\cache"))).jsonObject["BitTorr"]!!.jsonObject

    @Test fun `a chosen cache size becomes a disk cache of that size under the instance directory`() {
        val settings = bitTorr(P2pCacheSize.GB_5)
        assertTrue(settings["UseDisk"]!!.jsonPrimitive.boolean)
        assertEquals(5L * 1024 * 1024 * 1024, settings["CacheSize"]!!.jsonPrimitive.long)
        assertEquals(File("C:\\data\\cache").absolutePath, settings["TorrentsSavePath"]!!.jsonPrimitive.content)
        assertTrue(settings["RemoveCacheOnDrop"]!!.jsonPrimitive.boolean, "disk cache must not outlive the torrent")
    }

    @Test fun `no cache keeps a 256 MiB memory cache`() {
        val settings = bitTorr(P2pCacheSize.NONE)
        assertFalse(settings["UseDisk"]!!.jsonPrimitive.boolean)
        assertEquals(256L * 1024 * 1024, settings["CacheSize"]!!.jsonPrimitive.long)
        assertEquals("", settings["TorrentsSavePath"]!!.jsonPrimitive.content)
    }

    @Test fun `uploading follows the user's setting`() {
        fun disableUpload(enableUpload: Boolean) =
            Json.parseToJsonElement(torrServerSettingsJson(P2pCacheSize.GB_2, File("C:\\data\\cache"), enableUpload))
                .jsonObject["BitTorr"]!!.jsonObject["DisableUpload"]!!.jsonPrimitive.boolean
        assertFalse(disableUpload(enableUpload = true))
        assertTrue(disableUpload(enableUpload = false))
        assertFalse(bitTorr(P2pCacheSize.GB_2)["DisableUpload"]!!.jsonPrimitive.boolean, "uploading stays on by default")
    }

    @Test fun `peer limit is raised above TorrServer's default of 25 and the port stays dynamic`() {
        val settings = bitTorr(P2pCacheSize.GB_2)
        assertEquals(200, settings["ConnectionsLimit"]!!.jsonPrimitive.content.toInt())
        assertEquals(0, settings["PeersListenPort"]!!.jsonPrimitive.content.toInt())
        assertEquals(95, settings["ReaderReadAHead"]!!.jsonPrimitive.content.toInt())
    }
}
