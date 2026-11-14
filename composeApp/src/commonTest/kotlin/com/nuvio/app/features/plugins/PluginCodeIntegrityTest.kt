package com.nuvio.app.features.plugins

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PluginCodeIntegrityTest {
    private val boatManifest = "https://raw.githubusercontent.com/wGodfather/BOAT/main/manifest.json"
    private val digest = "a".repeat(64)

    @Test
    fun relativeCodeFilesStayOnTheManifestOrigin() {
        assertEquals(
            "https://raw.githubusercontent.com/wGodfather/BOAT/main/providers/boat.js",
            resolvePluginCodeUrl(boatManifest, "providers/boat.js"),
        )
        assertEquals(
            "https://raw.githubusercontent.com/wGodfather/BOAT/main/providers/boat.js",
            resolvePluginCodeUrl("$boatManifest?v=2", "/providers/boat.js"),
        )
        assertEquals(
            "http://plugins.example/repo/scraper.js",
            resolvePluginCodeUrl("http://plugins.example/repo/manifest.json", "scraper.js"),
        )
    }

    @Test
    fun absoluteCodeUrlsMustNotDowngradeOrLeaveAnHttpHost() {
        assertEquals("https://cdn.example/a.js", resolvePluginCodeUrl(boatManifest, "https://cdn.example/a.js"))
        assertNull(resolvePluginCodeUrl(boatManifest, "http://raw.githubusercontent.com/wGodfather/BOAT/main/a.js"))
        assertEquals(
            "http://plugins.example:8080/a.js",
            resolvePluginCodeUrl("http://plugins.example/manifest.json", "http://plugins.example:8080/a.js"),
        )
        assertNull(resolvePluginCodeUrl("http://plugins.example/manifest.json", "http://other.example/a.js"))
        assertNull(resolvePluginCodeUrl("http://plugins.example/manifest.json", "http://plugins.example@other.example/a.js"))
    }

    @Test
    fun codeIsCheckedOnlyAgainstAPublishedDigest() {
        assertTrue(isPluginCodeDigestAccepted(null, digest))
        assertTrue(isPluginCodeDigestAccepted(" ${digest.uppercase()} ", digest))
        assertFalse(isPluginCodeDigestAccepted("b".repeat(64), digest))
        assertFalse(isPluginCodeDigestAccepted("", digest))
    }

    @Test
    fun manifestEntriesCarryAnOptionalSha256() {
        val manifest = Json { ignoreUnknownKeys = true }.decodeFromString(
            PluginManifest.serializer(),
            """{"name":"R","version":"1","scrapers":[
                {"id":"a","name":"A","version":"1","filename":"a.js","sha256":"$digest"},
                {"id":"b","name":"B","version":"1","filename":"b.js"}]}""",
        )

        assertEquals(listOf(digest, null), manifest.scrapers.map { it.sha256 })
    }

    @Test
    fun refreshWithScraperFailuresIsRetriedSooner() {
        val now = 10 * PLUGIN_REPOSITORY_REFRESH_INTERVAL_MS

        assertEquals(now, pluginRepositoryLastUpdated(now, hadScraperFailures = false))
        val failed = pluginRepositoryLastUpdated(now, hadScraperFailures = true)
        assertFalse(isPluginRepositoryRefreshDue(failed, now))
        assertFalse(isPluginRepositoryRefreshDue(failed, now + PLUGIN_REPOSITORY_RETRY_INTERVAL_MS - 1))
        assertTrue(isPluginRepositoryRefreshDue(failed, now + PLUGIN_REPOSITORY_RETRY_INTERVAL_MS))
    }
}
