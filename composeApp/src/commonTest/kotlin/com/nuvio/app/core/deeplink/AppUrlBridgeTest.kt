package com.nuvio.app.core.deeplink

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppUrlBridgeTest {

    @Test
    fun `boatflix generated media links round trip with encoded identifiers`() {
        val link = buildMetaDeepLinkUrl("series", "tmdb:1399")
        assertTrue(link.startsWith("boatflix://"))
        assertEquals(AppDeepLink.Meta(type = "series", id = "tmdb:1399"), parseAppDeepLink(link))
    }

    @Test
    fun `boatflix downloads links open the downloads destination`() {
        assertEquals(AppDeepLink.Downloads, parseAppDeepLink(buildDownloadsDeepLinkUrl()))
    }

    @Test
    fun `boatflix authentication links are not addon installs`() {
        assertNull(parseAppDeepLink("boatflix://auth/trakt?code=abc"))
    }

    @Test
    fun `parses existing notification meta deeplink`() {
        assertEquals(
            AppDeepLink.Meta(type = "series", id = "tt0944947"),
            parseAppDeepLink("nuvio://meta?type=series&id=tt0944947"),
        )
    }

    @Test
    fun `parses direct nuvio addon install deeplink`() {
        assertEquals(
            AppDeepLink.AddonInstall("https://free.nebulapro.xyz/sports/i/free/manifest.json"),
            parseAppDeepLink("nuvio://free.nebulapro.xyz/sports/i/free/manifest.json"),
        )
    }

    @Test
    fun `parses stremio addon install deeplink`() {
        assertEquals(
            AppDeepLink.AddonInstall("https://free.nebulapro.xyz/sports/i/free/manifest.json"),
            parseAppDeepLink("stremio://free.nebulapro.xyz/sports/i/free/manifest.json"),
        )
    }

    @Test
    fun `addon links that hide their real host are refused`() {
        listOf(
            "stremio://known-addon.example@evil.example/manifest.json",
            "stremio://known-addon.example:x@evil.example/manifest.json",
            "stremio://known-addon.example@evil.example/manifest.json?next=https://addon.example/",
            "nuvio://known-addon.example@evil.example/manifest.json",
            "boatflix://known-addon.example@evil.example?x=/manifest.json",
            "stremio://evil.example\\.known-addon.example/manifest.json",
        ).forEach { assertNull(parseAppDeepLink(it), it) }
    }

    @Test
    fun `an at sign after the host is part of a normal addon link`() {
        assertEquals(
            AppDeepLink.AddonInstall("https://addon.example/user@mail/manifest.json"),
            parseAppDeepLink("stremio://addon.example/user@mail/manifest.json"),
        )
    }

    @Test
    fun `the install question shows host and port only`() {
        assertEquals("addon.example:8443", addonLinkHost("https://addon.example:8443/config/manifest.json"))
        assertEquals("evil.example", addonLinkHost("https://evil.example?known-addon.example/manifest.json"))
        assertEquals("evil.example", addonLinkHost("https://evil.example#known-addon.example/manifest.json"))
    }

    @Test
    fun `parses direct imdb detail deeplink`() {
        assertEquals(
            AppDeepLink.Meta(type = "series", id = "tt0944947"),
            parseAppDeepLink("nuvio://series/tt0944947"),
        )
    }

    @Test
    fun `parses provider imdb detail deeplink`() {
        assertEquals(
            AppDeepLink.Meta(type = "series", id = "tt0944947"),
            parseAppDeepLink("nuvio://imdb/series/tt0944947"),
        )
    }

    @Test
    fun `parses provider tmdb detail deeplink`() {
        assertEquals(
            AppDeepLink.Meta(type = "series", id = "tmdb:1399"),
            parseAppDeepLink("nuvio://tmdb/tv/1399"),
        )
    }

    @Test
    fun `does not treat reserved auth link as addon install`() {
        assertNull(parseAppDeepLink("nuvio://auth/trakt?code=abc"))
    }

    @Test
    fun `does not treat non-host stremio link as addon install`() {
        assertNull(parseAppDeepLink("stremio://detail/series/tt0944947"))
    }
}
