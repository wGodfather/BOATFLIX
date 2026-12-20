package com.nuvio.app.features.streams

import kotlin.test.*

class StreamSourceAvailabilityTest {
    private val thresholds = StreamListingThresholds()

    private fun listed(addonId: String) = StreamItem(
        name = "Example 1080p", addonName = addonId, addonId = addonId, seeders = 50,
        url = "magnet:?xt=urn:btih:0123456789012345678901234567890123456789",
        verifiedMedia = VerifiedStreamMedia(1920, 800, "h264", StreamListingPolicy.minimumTorrentBytes),
    )

    private fun group(id: String, streams: List<StreamItem> = emptyList(), loading: Boolean = false, error: String? = null) =
        AddonStreamGroup(addonName = id.uppercase(), addonId = id, streams = streams, isLoading = loading, error = error)

    @Test fun `failed addons are listed once and empty answers are not`() {
        val groups = listOf(
            group("a", error = "timeout"),
            group("b"),
            group("c", streams = listOf(listed("c"))),
            group("d", error = "boom", loading = true),
            group("a", error = "timeout"),
        )
        assertEquals(listOf("A"), groups.failedAddonNames())
        assertTrue(listOf(group("b")).failedAddonNames().isEmpty())
    }

    @Test fun `empty auto selected provider falls back to all when another provider has sources`() {
        val groups = listOf(group("a"), group("b", streams = listOf(listed("b"))))
        assertTrue(shouldFallBackToAllProviders(groups, "a", "a", isAnyLoading = false, thresholds = thresholds))
    }

    @Test fun `fallback waits for loading and keeps a provider with sources`() {
        val groups = listOf(group("a"), group("b", streams = listOf(listed("b"))))
        assertFalse(shouldFallBackToAllProviders(groups, "a", "a", isAnyLoading = true, thresholds = thresholds))
        assertFalse(shouldFallBackToAllProviders(groups.map { if (it.addonId == "a") it.copy(isLoading = true) else it }, "a", "a", false, thresholds))
        val withSources = listOf(group("a", streams = listOf(listed("a"))), group("b", streams = listOf(listed("b"))))
        assertFalse(shouldFallBackToAllProviders(withSources, "a", "a", isAnyLoading = false, thresholds = thresholds))
    }

    @Test fun `a provider the user picked stays selected and nothing falls back when all are empty`() {
        val groups = listOf(group("a"), group("b", streams = listOf(listed("b"))))
        assertFalse(shouldFallBackToAllProviders(groups, "a", "b", isAnyLoading = false, thresholds = thresholds))
        assertFalse(shouldFallBackToAllProviders(groups, null, "a", isAnyLoading = false, thresholds = thresholds))
        assertFalse(shouldFallBackToAllProviders(listOf(group("a"), group("b")), "a", "a", isAnyLoading = false, thresholds = thresholds))
    }
}
