package com.nuvio.app.core.network

import com.nuvio.app.core.ui.isAllowedImageAddress
import com.nuvio.app.features.streams.StreamItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RemoteMediaUrlTest {
    private val localAddresses = listOf(
        "file:///C:/Users/me/secret.txt",
        "file://server/share/video.mkv",
        "file:////server/share/video.mkv",
        "file:/%5C%5Cserver%5Cshare%5Cposter.png",
        "\\\\server\\share\\video.mkv",
        "//server/share/video.mkv",
        "C:\\video.mkv",
        "/etc/passwd",
        "smb://server/share/video.mkv",
        "edl://file.mkv",
        "",
    )

    @Test
    fun onlyNetworkAddressesArePlayable() {
        listOf("https://cdn.example/v.mkv", " HTTP://cdn.example/v.mkv ", "http://127.0.0.1:8092/stream", "rtmp://live.example/a")
            .forEach { assertTrue(it.isRemoteMediaUrl(), it) }
        localAddresses.forEach { assertFalse(it.isRemoteMediaUrl(), it) }
    }

    @Test
    fun aStreamWithALocalAddressHasNoPlayableUrl() {
        val stream = StreamItem(
            url = "file://server/share/video.mkv",
            infoHash = "0123456789abcdef0123456789abcdef01234567",
            addonName = "addon",
            addonId = "addon",
        )
        assertNull(stream.playableDirectUrl)
        assertEquals("https://cdn.example/v.mkv", stream.copy(url = "https://cdn.example/v.mkv").playableDirectUrl)
    }

    @Test
    fun anExternalLinkOpensOnlyWebAndStremioPages() {
        val stream = StreamItem(addonName = "addon", addonId = "addon")
        listOf("file://server/share/run.exe", "\\\\server\\run.exe", "search-ms:query=a", "C:\\run.exe", "run.exe")
            .forEach { assertNull(stream.copy(externalUrl = it).externalOpenUrl, it) }
        listOf("https://example.com/watch", "stremio:///detail/movie/tt1")
            .forEach { assertEquals(it, stream.copy(externalUrl = it).externalOpenUrl) }
    }

    @Test
    fun imagesComeFromTheWebOrFromTheAppItself() {
        listOf("https://img.example/p.jpg", "http://img.example/p.jpg", "data:image/png;base64,AA==")
            .forEach { assertTrue(isAllowedImageAddress(it) { false }, it) }
        localAddresses.forEach { assertFalse(isAllowedImageAddress(it) { false }, it) }
        assertTrue(isAllowedImageAddress("file:///app/cache/avatar") { true })
    }
}
