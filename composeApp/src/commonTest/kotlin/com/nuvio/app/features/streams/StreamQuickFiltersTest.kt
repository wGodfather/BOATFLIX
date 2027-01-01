package com.nuvio.app.features.streams

import com.nuvio.app.features.debrid.DebridProviders
import kotlin.test.*

class StreamQuickFiltersTest {
    private fun source(name: String, group: String? = null) = StreamItem(name = name, addonName = "Example", addonId = "addon:example",
        infoHash = "0123456789012345678901234567890123456789", seeders = 100, behaviorHints = StreamBehaviorHints(bingeGroup = group))

    @Test fun `only filters that split the list are offered`() {
        val fourK = source("Movie 2160p WEB-DL [20 GB]")
        val fullHd = source("Movie 1080p WEB-DL [8 GB]")
        val turkish = source("Movie 1080p TR Dublaj [8 GB]")
        assertEquals(listOf(StreamQuickFilter.UltraHd, StreamQuickFilter.FullHd, StreamQuickFilter.Language),
            quickFiltersFor(listOf(fourK, fullHd, turkish), "tur"))
        assertEquals(listOf(StreamQuickFilter.Language), quickFiltersFor(listOf(fullHd, turkish), "tur"))
        assertEquals(emptyList(), quickFiltersFor(listOf(fullHd, turkish), language = null))
        assertEquals(emptyList(), quickFiltersFor(listOf(turkish), "tur"))
        assertEquals(emptyList(), quickFiltersFor(emptyList(), "tur"))
        assertEquals(listOf(turkish), listOf(fourK, fullHd, turkish).filter { it.matches(StreamQuickFilter.Language, "tur") })
    }

    @Test fun `the release watched last is first within its resolution`() {
        val same = source("Same 1080p [6 GB]", group = "release-a")
        val other = source("Other 1080p [9 GB]", group = "release-b")
        val fourK = source("Other 2160p [20 GB]")
        val sources = listOf(other, fourK, same)
        assertEquals(listOf(fourK, other, same), sources.sortedForSourceListing())
        assertEquals(listOf(fourK, same, other), sources.sortedForSourceListing(StreamRanking(lastReleaseGroup = "release-a")))
        assertFalse(source("No group").isSameReleaseAs(null))
        assertFalse(source("No group").isSameReleaseAs(""))
    }

    @Test fun `the labels of a source are read once and do not change what it equals`() {
        val stream = source("Movie 1080p WEB-DL TR Dublaj [8 GB]")
        assertSame(stream.facts, stream.facts)
        assertSame(stream.facts.languages, stream.facts.languages)
        assertEquals(source("Movie 1080p WEB-DL TR Dublaj [8 GB]"), stream)
        // A changed copy is read anew.
        assertEquals(1920, stream.displayResolution())
        assertEquals(3840, stream.copy(name = "Movie 2160p").displayResolution())
        assertEquals(7, stream.copy(seeders = 7).facts.seedCount)
    }

    @Test fun `torrents the debrid service does not have are accounted for and can be listed`() {
        fun status(state: StreamDebridCacheState) = StreamDebridCacheStatus(DebridProviders.TORBOX_ID, "Torbox", state)
        val cached = source("Cached 1080p").copy(debridCacheStatus = status(StreamDebridCacheState.CACHED))
        val uncached = source("Uncached 1080p").copy(debridCacheStatus = status(StreamDebridCacheState.NOT_CACHED))
        val removed = AddonStreamGroup("Example", "addon:example", listOf(cached, uncached)).uncachedDebridStreams()
        assertEquals(listOf(uncached), removed.map { it.stream })
        assertEquals(mapOf(StreamFilterReason.NotCached to 1), removed.countsByReason())
        assertEquals(1, removed.qualityThresholdCount())
        assertEquals(StreamsEmptyStateReason.AllStreamsFiltered,
            listOf(AddonStreamGroup("Example", "addon:example", emptyList())).toEmptyStateReason(anyLoading = false, filteredCount = removed.size))
    }
}
