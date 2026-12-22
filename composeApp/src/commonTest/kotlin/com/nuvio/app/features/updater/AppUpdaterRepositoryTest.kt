package com.nuvio.app.features.updater

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppUpdaterRepositoryTest {
    @Test
    fun channelsUseTheSameReleaseEndpointsAsTv() {
        assertEquals("releases/latest", AppUpdaterRepository.releasePath(UpdateChannel.STABLE))
        assertEquals("releases?per_page=100", AppUpdaterRepository.releasePath(UpdateChannel.BETA))
        assertEquals("releases?per_page=20", AppUpdaterRepository.releasePath(UpdateChannel.ALL_RELEASES))
    }

    @Test
    fun stableAcceptsReleasesFromAnyBranch() {
        listOf("main", "master", "cmp-rewrite", "1234567").forEach { branch ->
            val response = """{
                "tag_name": "v1.1.0", "target_commitish": "$branch",
                "assets": [{"name": "app.apk", "browser_download_url": "https://example.com/app.apk"}]
            }"""
            assertEquals("v1.1.0", select(response, UpdateChannel.STABLE)?.tag)
        }
    }

    @Test
    fun stableRejectsLegacyBetaNamesEvenIfGithubMarksThemStable() {
        val response = """{
            "tag_name": "1.1.0", "name": "Beta 1.1.0 Hotfix",
            "assets": [{"name": "app.apk", "browser_download_url": "https://example.com/app.apk"}]
        }"""
        assertNull(select(response, UpdateChannel.STABLE))
    }

    @Test
    fun betaSkipsReleasesWithoutAnApkAndSortsByVersion() {
        val response = """[
            {"tag_name": "1.1.0-beta.9", "assets": [
                {"name": "app.apk", "browser_download_url": "https://example.com/beta9.apk"}]},
            {"tag_name": "1.2.0", "assets": [
                {"name": "app.ipa", "browser_download_url": "https://example.com/app.ipa"}]},
            {"tag_name": "1.1.0-beta.10", "assets": [
                {"name": "app.apk", "browser_download_url": "https://example.com/beta10.apk"}]}
        ]"""
        assertEquals("1.1.0-beta.10", select(response, UpdateChannel.BETA)?.tag)
    }

    @Test
    fun betaReceivesFinalPromotion() {
        val response = """[
            {"tag_name": "1.1.0-beta.10", "prerelease": true, "assets": [
                {"name": "app.apk", "browser_download_url": "https://example.com/beta.apk"}]},
            {"tag_name": "1.1.0", "assets": [
                {"name": "app.apk", "browser_download_url": "https://example.com/stable.apk"}]}
        ]"""
        assertEquals("1.1.0", select(response, UpdateChannel.BETA)?.tag)
    }

    @Test
    fun desktopSelectsFirstPublishedReleaseInGithubOrderWithoutChannelOrSemverFiltering() {
        val response = """[
            {"tag_name": "desktop-preview", "name": "Desktop Preview", "prerelease": true, "assets": [
                {"name": "Nuvio.dmg", "browser_download_url": "https://example.com/preview.dmg"}]},
            {"tag_name": "2.0.0", "assets": [
                {"name": "Nuvio.dmg", "browser_download_url": "https://example.com/stable.dmg"}]}
        ]"""

        val update = AppUpdaterRepository.selectUpdate(
            responseBody = response,
            channel = UpdateChannel.ALL_RELEASES,
            supportedAbis = emptyList(),
            selector = AppUpdateAssetSelector(fileExtensions = listOf(".dmg")),
        )

        assertEquals("desktop-preview", update?.tag)
        assertEquals("https://example.com/preview.dmg", update?.assetUrl)
    }

    @Test
    fun apkSelectionPreservesDeviceAbiPreference() {
        val response = """{
            "tag_name": "1.1.0", "assets": [
                {"name": "app-universal.apk", "browser_download_url": "https://example.com/universal.apk"},
                {"name": "app-arm64-v8a.apk", "browser_download_url": "https://example.com/arm64.apk"},
                {"name": "app-x86_64.apk", "browser_download_url": "https://example.com/x86.apk"}
            ]
        }"""
        assertEquals("app-arm64-v8a.apk", select(response, UpdateChannel.STABLE)?.assetName)
        assertEquals(
            "app-universal.apk",
            AppUpdaterRepository.selectUpdate(response, UpdateChannel.STABLE, listOf("armeabi-v7a"))?.assetName,
        )
    }

    @Test
    fun updateCarriesTheChecksumFileAndSizeOfItsOwnRelease() {
        val response = """[
            {"tag_name": "1.44", "prerelease": true, "assets": [
                {"name": "BOATFLIX-Windows-x64-1.44.msi", "size": 123,
                 "browser_download_url": "https://example.com/1.44/BOATFLIX-Windows-x64-1.44.msi"},
                {"name": "BOATFLIX-Windows-x64-1.44.msi.sha256",
                 "browser_download_url": "https://example.com/1.44/BOATFLIX-Windows-x64-1.44.msi.sha256"},
                {"name": "SHA256SUMS.txt", "browser_download_url": "https://example.com/1.44/SHA256SUMS.txt"},
                {"name": "SHA256SUMS.txt.sig", "browser_download_url": "https://example.com/1.44/SHA256SUMS.txt.sig"}]},
            {"tag_name": "1.43", "assets": [
                {"name": "SHA256SUMS.txt", "browser_download_url": "https://example.com/1.43/SHA256SUMS.txt"},
                {"name": "SHA256SUMS.txt.sig", "browser_download_url": "https://example.com/1.43/SHA256SUMS.txt.sig"}]}
        ]"""

        val update = AppUpdaterRepository.selectUpdate(
            responseBody = response,
            channel = UpdateChannel.ALL_RELEASES,
            supportedAbis = emptyList(),
            selector = AppUpdateAssetSelector(fileExtensions = listOf(".msi", ".exe")),
        )

        assertEquals("BOATFLIX-Windows-x64-1.44.msi", update?.assetName)
        assertEquals("https://example.com/1.44/SHA256SUMS.txt", update?.checksumsUrl)
        assertEquals("https://example.com/1.44/SHA256SUMS.txt.sig", update?.checksumsSignatureUrl)
        assertEquals(123L, update?.assetSizeBytes)
    }

    @Test
    fun releaseWithoutChecksumFileHasNoChecksumsUrl() {
        val response = """{
            "tag_name": "1.1.0", "assets": [
                {"name": "app.apk", "browser_download_url": "https://example.com/app.apk"},
                {"name": "SHA256SUMS-Linux.txt", "browser_download_url": "https://example.com/SHA256SUMS-Linux.txt"},
                {"name": "SHA256SUMS-Linux.txt.sig", "browser_download_url": "https://example.com/SHA256SUMS-Linux.txt.sig"}]
        }"""

        assertNull(select(response, UpdateChannel.STABLE)?.checksumsUrl)
        assertNull(select(response, UpdateChannel.STABLE)?.checksumsSignatureUrl)
        assertEquals("app.apk", select(response, UpdateChannel.STABLE)?.assetName)
    }

    @Test
    fun linuxSelectorUsesOnlyTheLinuxChecksumPair() {
        val response = """[
            {"tag_name": "1.46", "prerelease": true, "assets": [
                {"name": "BOATFLIX-Linux-x86_64-1.46.deb", "browser_download_url": "https://example.com/1.46/BOATFLIX-Linux-x86_64-1.46.deb"},
                {"name": "SHA256SUMS.txt", "browser_download_url": "https://example.com/1.46/SHA256SUMS.txt"},
                {"name": "SHA256SUMS.txt.sig", "browser_download_url": "https://example.com/1.46/SHA256SUMS.txt.sig"},
                {"name": "SHA256SUMS-Linux.txt", "browser_download_url": "https://example.com/1.46/SHA256SUMS-Linux.txt"},
                {"name": "SHA256SUMS-Linux.txt.sig", "browser_download_url": "https://example.com/1.46/SHA256SUMS-Linux.txt.sig"}]}
        ]"""

        val update = AppUpdaterRepository.selectUpdate(response, UpdateChannel.ALL_RELEASES, emptyList(), linuxSelector)

        assertEquals("BOATFLIX-Linux-x86_64-1.46.deb", update?.assetName)
        assertEquals("https://example.com/1.46/SHA256SUMS-Linux.txt", update?.checksumsUrl)
        assertEquals("https://example.com/1.46/SHA256SUMS-Linux.txt.sig", update?.checksumsSignatureUrl)
    }

    @Test
    fun linuxSelectorNeverFallsBackToTheMainSignature() {
        val response = """[
            {"tag_name": "1.46", "prerelease": true, "assets": [
                {"name": "BOATFLIX-Linux-x86_64-1.46.deb", "browser_download_url": "https://example.com/1.46/BOATFLIX-Linux-x86_64-1.46.deb"},
                {"name": "SHA256SUMS.txt", "browser_download_url": "https://example.com/1.46/SHA256SUMS.txt"},
                {"name": "SHA256SUMS.txt.sig", "browser_download_url": "https://example.com/1.46/SHA256SUMS.txt.sig"},
                {"name": "SHA256SUMS-Linux.txt", "browser_download_url": "https://example.com/1.46/SHA256SUMS-Linux.txt"}]}
        ]"""

        val update = AppUpdaterRepository.selectUpdate(response, UpdateChannel.ALL_RELEASES, emptyList(), linuxSelector)

        assertEquals("https://example.com/1.46/SHA256SUMS-Linux.txt", update?.checksumsUrl)
        assertNull(update?.checksumsSignatureUrl)
    }

    @Test
    fun onlyAnExhaustedRequestLimitCountsAsRateLimited() {
        assertTrue(isGitHubRateLimited(429, emptyMap()))
        assertTrue(isGitHubRateLimited(403, mapOf("x-ratelimit-remaining" to "0")))
        assertTrue(isGitHubRateLimited(403, mapOf("Retry-After" to "60")))
        assertFalse(isGitHubRateLimited(403, mapOf("X-RateLimit-Remaining" to "41")))
        assertFalse(isGitHubRateLimited(200, mapOf("x-ratelimit-remaining" to "0")))
    }

    private val linuxSelector = AppUpdateAssetSelector(
        fileExtensions = listOf(".deb"),
        checksumsAssetName = linuxUpdateChecksumsAssetName,
        checksumsSignatureAssetName = linuxUpdateChecksumsSignatureAssetName,
    )

    private fun select(response: String, channel: UpdateChannel): AppUpdate? =
        AppUpdaterRepository.selectUpdate(response, channel, listOf("arm64-v8a"))
}
