package com.nuvio.app.features.addons

import kotlin.test.Test
import kotlin.test.assertEquals

class AddonTransportUrlsTest {

    @Test
    fun `unsafe characters in manifest path are encoded for resource urls`() {
        val manifestUrl = "https://torrentio.strem.fun/realdebrid=abc|premiumize=xyz/manifest.json"

        val streamUrl = buildAddonResourceUrl(
            manifestUrl = manifestUrl,
            resource = "stream",
            type = "movie",
            id = "tt0111161",
        )

        assertEquals(
            "https://torrentio.strem.fun/realdebrid=abc%7Cpremiumize=xyz/stream/movie/tt0111161.json",
            streamUrl,
        )
    }

    @Test
    fun `a pasted address leads to the manifest`() {
        val expected = "https://addon.example/cfg=1/manifest.json"
        for (pasted in listOf(
            "https://addon.example/cfg=1/manifest.json", "https://addon.example/cfg=1", "addon.example/cfg=1/",
            "stremio://addon.example/cfg=1/manifest.json", "HTTPS://addon.example/cfg=1/manifest.json",
            // What the browser shows on the addon's settings page.
            "https://addon.example/cfg=1/configure", " https://addon.example/cfg=1/configure/ ",
        )) assertEquals(expected, normalizeManifestUrl(pasted), pasted)
        assertEquals("http://192.168.1.5:7000/manifest.json", normalizeManifestUrl("Http://192.168.1.5:7000/configure"))
        assertEquals("https://addon.example/manifest.json?key=a", normalizeManifestUrl("https://addon.example/configure?key=a"))
    }

    @Test
    fun `unsafe url encoding does not double encode existing escapes`() {
        val manifestUrl = "https://torrentio.strem.fun/realdebrid=abc%7Cpremiumize=xyz/manifest.json"

        assertEquals(
            manifestUrl,
            manifestUrl.encodeUnsafeHttpUrlCharacters(),
        )
    }

    @Test
    fun `unsafe characters in manifest query are encoded`() {
        val manifestUrl = "https://example.test/addon/manifest.json?config=one|two"

        val catalogUrl = buildAddonResourceUrl(
            manifestUrl = manifestUrl,
            resource = "catalog",
            type = "movie",
            id = "popular",
            extraPathSegment = "skip=0",
        )

        assertEquals(
            "https://example.test/addon/catalog/movie/popular/skip=0.json?config=one%7Ctwo",
            catalogUrl,
        )
    }
}
