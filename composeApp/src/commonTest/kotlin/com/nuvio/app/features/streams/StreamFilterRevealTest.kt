package com.nuvio.app.features.streams

import kotlinx.coroutines.runBlocking
import kotlin.test.*

class StreamFilterRevealTest {
    private fun source(name: String = "Example 1080p", torrent: Boolean = true, seeders: Int? = 5,
                       bytes: Long? = StreamListingPolicy.minimumTorrentBytes, width: Int? = 1920) =
        StreamItem(name = name, addonName = "Example", addonId = "addon:example", seeders = seeders,
            url = if (torrent) "magnet:?xt=urn:btih:0123456789012345678901234567890123456789" else "https://example.invalid/video.m3u8",
            verifiedMedia = width?.let { VerifiedStreamMedia(it, 800, "h264", bytes) })

    @Test fun `each policy rejection maps to one filter reason`() {
        assertNull(StreamListingPolicy.rejectionBeforeVerification(source()))
        assertEquals(StreamFilterReason.NotTorrent, StreamListingPolicy.rejectionBeforeVerification(source(torrent = false)))
        assertEquals(StreamFilterReason.TooFewSeeders, StreamListingPolicy.rejectionBeforeVerification(source(seeders = 4)))
        assertEquals(StreamFilterReason.TooFewSeeders, StreamListingPolicy.rejectionBeforeVerification(source(seeders = null)))
        assertEquals(StreamFilterReason.TooSmall, StreamListingPolicy.rejectionBeforeVerification(source(bytes = 500_000_000)))
        assertEquals(StreamFilterReason.BelowFullHd, StreamListingPolicy.rejectionBeforeVerification(source(width = 1280)))
        // Unknown size and resolution are measured by verification, not rejected up front ...
        val unmeasured = source(name = "Example", width = null)
        assertNull(StreamListingPolicy.rejectionBeforeVerification(unmeasured))
        // ... but are not listed when still unknown afterwards.
        assertEquals(StreamFilterReason.TooSmall, StreamListingPolicy.rejectionAfterVerification(unmeasured))
        assertEquals(StreamFilterReason.BelowFullHd,
            StreamListingPolicy.rejectionAfterVerification(unmeasured.copy(behaviorHints = StreamBehaviorHints(videoSize = 2_000_000_000))))
        assertNull(StreamListingPolicy.rejectionAfterVerification(source()))
        assertTrue(StreamFilterReason.entries.filter { it.isQualityThreshold }.toSet() ==
            setOf(StreamFilterReason.TooFewSeeders, StreamFilterReason.BelowFullHd, StreamFilterReason.TooSmall))
    }

    @Test fun `filtered sources are reported with their reason and counted`() = runBlocking {
        val good = source(name = "Good 1080p")
        val wrongFile = source(name = "Wrong file 1080p")
        val measuredSmall = source(name = "Measured small", width = null)
        val published = mutableListOf<StreamItem>()
        val filtered = mutableListOf<FilteredStream>()
        publishEligibleStreams(
            listOf(good, wrongFile, measuredSmall, source(torrent = false), source(seeders = 1), source(seeders = null),
                source(bytes = 100_000_000), source(width = 854)),
            verify = { stream ->
                when (stream) {
                    wrongFile -> null
                    measuredSmall -> stream.copy(verifiedMedia = VerifiedStreamMedia(1920, 800, "h264", 300_000_000))
                    else -> stream
                }
            },
            publish = { published += it },
            onFiltered = { filtered += it },
        )
        assertEquals(listOf(good), published)
        assertEquals(mapOf(
            StreamFilterReason.NotTorrent to 1, StreamFilterReason.TooFewSeeders to 2, StreamFilterReason.TooSmall to 2,
            StreamFilterReason.BelowFullHd to 1, StreamFilterReason.FailedVerification to 1,
        ), filtered.countsByReason())
        assertEquals(5, filtered.qualityThresholdCount())
        // Skipped before verification -> must still be verified when revealed; measured afterwards -> already verified.
        assertTrue(filtered.single { it.reason == StreamFilterReason.TooFewSeeders && it.stream.seeders == 1 }.needsVerification)
        assertFalse(filtered.single { it.stream.name == "Measured small" }.needsVerification)
        assertEquals(StreamFilterReason.FailedVerification, filtered.single { it.stream == wrongFile }.reason)
    }

    @Test fun `all filtered sources give a distinct empty state`() {
        val groups = listOf(AddonStreamGroup("Example", "addon:example", emptyList()))
        assertEquals(StreamsEmptyStateReason.AllStreamsFiltered, groups.toEmptyStateReason(anyLoading = false, filteredCount = 3))
        assertEquals(StreamsEmptyStateReason.NoStreamsFound, groups.toEmptyStateReason(anyLoading = false))
        assertNull(groups.toEmptyStateReason(anyLoading = true, filteredCount = 3))
        assertNull(listOf(AddonStreamGroup("Example", "addon:example", listOf(source()))).toEmptyStateReason(false, 3))
    }

    @Test fun `show anyway reveals only threshold-filtered sources and verifies skipped ones`() = runBlocking {
        val lowSeeds = FilteredStream(source(name = "Low seeds", seeders = 1), StreamFilterReason.TooFewSeeders, needsVerification = true)
        val lowSeedsWrongFile = FilteredStream(source(name = "Low seeds wrong", seeders = 2), StreamFilterReason.TooFewSeeders, needsVerification = true)
        val small = FilteredStream(source(name = "Small", bytes = 200_000_000), StreamFilterReason.TooSmall, needsVerification = false)
        val lowRes = FilteredStream(source(name = "720p", width = 1280), StreamFilterReason.BelowFullHd, needsVerification = false)
        val direct = FilteredStream(source(name = "Direct", torrent = false), StreamFilterReason.NotTorrent, needsVerification = true)
        val failed = FilteredStream(source(name = "Failed"), StreamFilterReason.FailedVerification, needsVerification = false)
        val verified = mutableListOf<String?>()
        val revealed = mutableListOf<StreamItem>()
        revealQualityFilteredStreams(listOf(lowSeeds, lowSeedsWrongFile, small, lowRes, direct, failed), verify = { stream ->
            verified += stream.name
            stream.takeIf { it.name != "Low seeds wrong" }
        }) { revealed += it }
        assertEquals(setOf("Low seeds", "Low seeds wrong"), verified.toSet())
        assertEquals(setOf("Low seeds", "Small", "720p"), revealed.map { it.name }.toSet())
    }

    @Test fun `revealed sources are never auto-played`() {
        val listed = source(name = "Listed", torrent = false).copy(url = "https://example.invalid/listed.m3u8")
        val revealed = source(name = "Revealed", torrent = false).copy(url = "https://example.invalid/revealed.m3u8")
        fun firstStream(streams: List<StreamItem>) = StreamAutoPlaySelector.selectAutoPlayStream(
            streams = streams, mode = StreamAutoPlayMode.FIRST_STREAM, regexPattern = "",
            source = StreamAutoPlaySource.ALL_SOURCES, installedAddonNames = setOf("Example"),
            selectedAddons = emptySet(), selectedPlugins = emptySet(),
        )
        assertEquals(revealed, firstStream(listOf(revealed))) // would be playable if it were offered
        val onlyRevealed = StreamsUiState(groups = listOf(AddonStreamGroup("Example", "addon:example", emptyList())),
            revealedStreams = listOf(revealed))
        assertEquals(emptyList(), onlyRevealed.autoPlayStreams())
        assertNull(firstStream(onlyRevealed.autoPlayStreams()))
        val both = onlyRevealed.copy(groups = listOf(AddonStreamGroup("Example", "addon:example", listOf(listed))),
            revealedStreams = listOf(revealed))
        assertEquals(listOf(listed), both.autoPlayStreams())
        assertEquals(listed, firstStream(both.autoPlayStreams()))
    }
}
