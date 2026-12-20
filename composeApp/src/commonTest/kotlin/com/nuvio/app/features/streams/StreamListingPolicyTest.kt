package com.nuvio.app.features.streams

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.awaitCancellation
import kotlin.test.*

class StreamListingPolicyTest {
    private fun source(torrent: Boolean = true, seeders: Int? = 5, bytes: Long? = StreamListingPolicy.minimumTorrentBytes, width: Int = 1920) =
        StreamItem(name = "Example 1080p", addonName = "Example", addonId = "addon:example", seeders = seeders,
            url = if (torrent) "magnet:?xt=urn:btih:0123456789012345678901234567890123456789" else "https://example.invalid/video.m3u8",
            verifiedMedia = VerifiedStreamMedia(width, 800, "h264", bytes))

    @Test fun `torrent thresholds are inclusive and unknown seeders are hidden`() {
        assertTrue(StreamListingPolicy.isVisible(source()))
        assertFalse(StreamListingPolicy.isVisible(source(seeders = 4)))
        assertFalse(StreamListingPolicy.isVisible(source(seeders = null)))
        assertFalse(StreamListingPolicy.isVisible(source(bytes = StreamListingPolicy.minimumTorrentBytes - 1)))
        assertFalse(StreamListingPolicy.isVisible(source(bytes = null)))
        assertFalse(StreamListingPolicy.isVisible(source(width = 1280)))
    }

    @Test fun `direct HLS is excluded from listing and never starts verification`() {
        assertFalse(StreamListingPolicy.isVisible(source(false, null, null)))
        assertFalse(StreamListingPolicy.isVisible(source(false, null, 10)))
        assertFalse(StreamListingPolicy.isVisible(source(false, null, null, 1280)))
        assertFalse(StreamListingPolicy.isVisible(source(false).copy(name = "Unknown", verifiedMedia = null)))
    }

    @Test fun `thresholds chosen in settings replace the fixed ones`() {
        val modest = source(seeders = 1, bytes = 600_000_000, width = 1280)
        val relaxed = StreamListingThresholds(minimumWidth = 1280, minimumBytes = 524_288_000, minimumSeeders = 1)
        assertEquals(StreamFilterReason.TooFewSeeders, StreamListingPolicy.rejectionBeforeVerification(modest))
        assertNull(StreamListingPolicy.rejectionBeforeVerification(modest, relaxed))
        assertNull(StreamListingPolicy.rejectionAfterVerification(modest, relaxed))
        assertEquals(StreamFilterReason.TooFewSeeders, StreamListingPolicy.rejectionAfterVerification(modest.copy(seeders = 0), relaxed))
        // Stricter than the defaults.
        val strict = StreamListingThresholds(minimumWidth = 3840, minimumBytes = 5_368_709_120, minimumSeeders = 25)
        assertEquals(StreamFilterReason.TooFewSeeders, StreamListingPolicy.rejectionAfterVerification(source(seeders = 24), strict))
        assertEquals(StreamFilterReason.TooSmall, StreamListingPolicy.rejectionAfterVerification(source(seeders = 25), strict))
        assertEquals(StreamFilterReason.BelowFullHd,
            StreamListingPolicy.rejectionAfterVerification(source(seeders = 25, bytes = 6_000_000_000), strict))
        assertNull(StreamListingPolicy.rejectionAfterVerification(source(seeders = 25, bytes = 6_000_000_000, width = 3840), strict))
    }

    @Test fun `an episode request uses a quarter of the size threshold`() {
        val settings = StreamListingThresholds()
        assertEquals(settings, settings.forRequest())
        assertEquals(settings, settings.forRequest(isEpisode = false))
        val episode = settings.forRequest(isEpisode = true)
        assertEquals(268_435_456L, episode.minimumBytes)
        assertEquals(settings.copy(minimumBytes = 268_435_456L), episode) // Nothing else changes.
        // A normal 1080p episode: too small for a film, listed for an episode.
        val normalEpisode = source(bytes = 400_000_000)
        assertEquals(StreamFilterReason.TooSmall, StreamListingPolicy.rejectionBeforeVerification(normalEpisode, settings))
        assertEquals(StreamFilterReason.TooSmall, StreamListingPolicy.rejectionAfterVerification(normalEpisode, settings))
        assertNull(StreamListingPolicy.rejectionBeforeVerification(normalEpisode, episode))
        assertNull(StreamListingPolicy.rejectionAfterVerification(normalEpisode, episode))
        assertNull(StreamListingPolicy.rejectionAfterVerification(source(bytes = 268_435_456), episode))
        assertEquals(StreamFilterReason.TooSmall, StreamListingPolicy.rejectionAfterVerification(source(bytes = 268_435_455), episode))
        // A chosen threshold is quartered too; one that is switched off stays off.
        assertEquals(524_288_000L, StreamListingThresholds(minimumBytes = 2_097_152_000).forRequest(isEpisode = true).minimumBytes)
        assertEquals(0L, StreamListingThresholds(minimumBytes = 0).forRequest(isEpisode = true).minimumBytes)
    }

    @Test fun `a threshold that is switched off lets unknown values through`() {
        val unknown = source(seeders = null, bytes = null, width = 0)
        val off = StreamListingThresholds(minimumWidth = 0, minimumBytes = 0, minimumSeeders = 0)
        assertNull(StreamListingPolicy.rejectionBeforeVerification(unknown, off))
        assertNull(StreamListingPolicy.rejectionAfterVerification(unknown, off))
        assertEquals(StreamFilterReason.TooFewSeeders, StreamListingPolicy.rejectionAfterVerification(unknown, off.copy(minimumSeeders = 1)))
        assertEquals(StreamFilterReason.NotTorrent, StreamListingPolicy.rejectionAfterVerification(source(false), off))
    }

    @Test fun `non-torrent sources are listed on request and skip the seed and size thresholds`() {
        val shown = StreamListingThresholds(showNonTorrent = true)
        val direct = source(false, null, null)
        assertEquals(StreamFilterReason.NotTorrent, StreamListingPolicy.rejectionBeforeVerification(direct))
        assertNull(StreamListingPolicy.rejectionBeforeVerification(direct, shown))
        assertNull(StreamListingPolicy.rejectionAfterVerification(direct, shown))
        assertNull(StreamListingPolicy.rejectionAfterVerification(direct.copy(name = "Unknown", verifiedMedia = null), shown))
        // Only a resolution that is known to be below the minimum still hides one.
        assertEquals(StreamFilterReason.BelowFullHd, StreamListingPolicy.rejectionAfterVerification(source(false, null, null, 1280), shown))
        // The torrent thresholds are unchanged by the switch.
        assertEquals(StreamFilterReason.TooFewSeeders, StreamListingPolicy.rejectionAfterVerification(source(seeders = 4), shown))
    }

    @Test fun `publishing follows the thresholds it is given`() = runBlocking {
        val direct = source(false, null, null)
        val lowSeeds = source(seeders = 2)
        val published = mutableListOf<StreamItem>()
        val filtered = mutableListOf<FilteredStream>()
        publishEligibleStreams(listOf(direct, lowSeeds), verify = { it }, publish = { published += it }, onFiltered = { filtered += it },
            thresholds = StreamListingThresholds(minimumSeeders = 1, showNonTorrent = true))
        assertEquals(setOf(direct, lowSeeds), published.toSet())
        assertEquals(emptyList(), filtered)
    }

    @Test fun `measured selected episode size overrides whole torrent pack labels`() {
        val episode = source(bytes = 500_000_000).copy(name = "Complete season 1080p [30 GB]", behaviorHints = StreamBehaviorHints(videoSize = 30_000_000_000))
        assertFalse(StreamListingPolicy.isVisible(episode))
        assertTrue(StreamListingPolicy.isVisible(episode.copy(verifiedMedia = episode.verifiedMedia!!.copy(sizeBytes = 2_000_000_000))))
    }

    @Test fun `seed metadata survives parsing and zero never falls back to a label`() {
        val parsed = StreamParser.parse("""{"streams":[{"url":"magnet:?x","seeders":5},{"url":"magnet:?y","seeders":0,"name":"[👤 99]"}]}""", "B.O.A.T", "addon:boat")
        assertEquals(5, StreamListingPolicy.seedCount(parsed[0]))
        assertEquals(0, StreamListingPolicy.seedCount(parsed[1]))
        val labeled = source(seeders = null).copy(name = "1080p [👤 44]", addonName = "B.O.A.T")
        assertEquals(44, StreamListingPolicy.seedCount(labeled))
        assertNull(StreamListingPolicy.seedCount(labeled.copy(addonName = "Unrelated provider")))
        assertNull(StreamListingPolicy.seedCount(labeled.copy(name = "1080p peers: 44")))
    }

    @Test fun `torrents are above direct sources then resolution tier then size decide`() {
        val small = source(bytes = 2_000_000_000)
        val big = source(bytes = 3_000_000_000)
        val fourK = big.copy(verifiedMedia = big.verifiedMedia!!.copy(width = 3840))
        val smallFourK = small.copy(verifiedMedia = small.verifiedMedia!!.copy(width = 3840))
        val direct = source(false, bytes = 100_000_000_000)
        assertEquals(listOf(fourK, big, small, direct), listOf(direct, small, big, fourK).sortedForSourceListing())
        assertEquals(listOf(smallFourK, big), listOf(big, smallFourK).sortedForSourceListing())
    }

    @Test fun `fast torrent is published while another torrent in the same addon is blocked`() = runBlocking {
        val torrent = source()
        val direct = source().copy(name = "Fast torrent")
        val releaseTorrent = CompletableDeferred<Unit>()
        val directPublished = CompletableDeferred<Unit>()
        val published = mutableListOf<StreamItem>()
        val job = launch {
            publishEligibleStreams(listOf(torrent, direct), verify = {
                if (it.name != "Fast torrent") releaseTorrent.await()
                it
            }, publish = {
                published += it
                if (it.name == "Fast torrent") directPublished.complete(Unit)
            })
        }
        try {
            withTimeout(2000) { directPublished.await() }
            assertEquals(listOf(direct), published)
            releaseTorrent.complete(Unit)
            withTimeout(2000) { job.join() }
            assertEquals(listOf(direct, torrent), published)
        } finally { job.cancelAndJoin() }
    }

    @Test fun `ineligible torrents never start expensive verification`() = runBlocking {
        var checks = 0
        publishEligibleStreams(listOf(source(false), source(seeders = 4), source(seeders = null), source(width = 1280)),
            verify = { checks++; it }, publish = { fail("No source should be visible") })
        assertEquals(0, checks)
    }

    @Test fun `leaving the source request cancels pending verification and runs cleanup`() = runBlocking {
        val started = CompletableDeferred<Unit>()
        var cleaned = false
        val job = launch {
            publishEligibleStreams(listOf(source()), verify = {
                try { started.complete(Unit); awaitCancellation() }
                finally { cleaned = true }
            }, publish = { fail("Cancelled source must not be published") })
        }
        try {
            withTimeout(2000) { started.await() }
        } finally { job.cancelAndJoin() }
        assertTrue(cleaned)
    }

    @Test fun `download capability allows HLS only on a supporting platform`() {
        assertTrue(source(false).supportsDownloadButton(supportsHls = true))
        assertFalse(source(false).supportsDownloadButton(supportsHls = false))
        assertTrue(source().supportsDownloadButton(supportsHls = false))
        assertFalse(source(false).copy(url = "https://example.invalid/video.mpd").supportsDownloadButton(true))
    }
}
