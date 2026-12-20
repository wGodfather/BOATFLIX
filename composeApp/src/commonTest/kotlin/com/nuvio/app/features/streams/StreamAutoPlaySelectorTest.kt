package com.nuvio.app.features.streams

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StreamAutoPlaySelectorTest {

    @Test
    fun `bingeGroup-first selects matching stream before first stream mode`() {
        val first = stream(
            addonName = "AddonA",
            url = "https://example.com/first.m3u8",
            name = "1080p",
            bingeGroup = "other-group",
        )
        val preferred = stream(
            addonName = "AddonB",
            url = "https://example.com/preferred.m3u8",
            name = "720p",
            bingeGroup = "same-group",
        )

        val selected = StreamAutoPlaySelector.selectAutoPlayStream(
            streams = listOf(first, preferred),
            mode = StreamAutoPlayMode.FIRST_STREAM,
            regexPattern = "",
            source = StreamAutoPlaySource.ALL_SOURCES,
            installedAddonNames = setOf("AddonA", "AddonB"),
            selectedAddons = emptySet(),
            selectedPlugins = emptySet(),
            preferredBingeGroup = "same-group",
            preferBingeGroupInSelection = true,
        )

        assertEquals(preferred, selected)
    }

    @Test
    fun `falls back to normal mode when no bingeGroup match exists`() {
        val first = stream(
            addonName = "AddonA",
            url = "https://example.com/first.m3u8",
            name = "First",
            bingeGroup = "group-a",
        )
        val second = stream(
            addonName = "AddonB",
            url = "https://example.com/second.m3u8",
            name = "Second",
            bingeGroup = "group-b",
        )

        val selected = StreamAutoPlaySelector.selectAutoPlayStream(
            streams = listOf(first, second),
            mode = StreamAutoPlayMode.FIRST_STREAM,
            regexPattern = "",
            source = StreamAutoPlaySource.ALL_SOURCES,
            installedAddonNames = setOf("AddonA", "AddonB"),
            selectedAddons = emptySet(),
            selectedPlugins = emptySet(),
            preferredBingeGroup = "missing-group",
            preferBingeGroupInSelection = true,
        )

        assertEquals(first, selected)
    }

    @Test
    fun `bingeGroup-first respects source and addon plugin filters`() {
        val filteredOutAddonMatch = stream(
            addonName = "AddonFilteredOut",
            url = "https://example.com/addon-match.m3u8",
            bingeGroup = "same-group",
        )
        val allowedPluginMatch = stream(
            addonName = "PluginAllowed",
            url = "https://example.com/plugin-match.m3u8",
            bingeGroup = "same-group",
        )

        val selected = StreamAutoPlaySelector.selectAutoPlayStream(
            streams = listOf(filteredOutAddonMatch, allowedPluginMatch),
            mode = StreamAutoPlayMode.FIRST_STREAM,
            regexPattern = "",
            source = StreamAutoPlaySource.ENABLED_PLUGINS_ONLY,
            installedAddonNames = setOf("AddonFilteredOut"),
            selectedAddons = emptySet(),
            selectedPlugins = setOf("PluginAllowed"),
            preferredBingeGroup = "same-group",
            preferBingeGroupInSelection = true,
        )

        assertEquals(allowedPluginMatch, selected)
    }

    @Test
    fun `blank preferredBingeGroup behaves as disabled`() {
        val first = stream(
            addonName = "AddonA",
            url = "https://example.com/first.m3u8",
            bingeGroup = "group-a",
        )
        val second = stream(
            addonName = "AddonB",
            url = "https://example.com/second.m3u8",
            bingeGroup = "group-b",
        )

        val selected = StreamAutoPlaySelector.selectAutoPlayStream(
            streams = listOf(first, second),
            mode = StreamAutoPlayMode.FIRST_STREAM,
            regexPattern = "",
            source = StreamAutoPlaySource.ALL_SOURCES,
            installedAddonNames = setOf("AddonA", "AddonB"),
            selectedAddons = emptySet(),
            selectedPlugins = emptySet(),
            preferredBingeGroup = "   ",
            preferBingeGroupInSelection = true,
        )

        assertEquals(first, selected)
    }

    @Test
    fun `manual mode remains manual even with matching bingeGroup`() {
        val matched = stream(
            addonName = "AddonA",
            url = "https://example.com/match.m3u8",
            bingeGroup = "same-group",
        )

        val selected = StreamAutoPlaySelector.selectAutoPlayStream(
            streams = listOf(matched),
            mode = StreamAutoPlayMode.MANUAL,
            regexPattern = "",
            source = StreamAutoPlaySource.ALL_SOURCES,
            installedAddonNames = setOf("AddonA"),
            selectedAddons = emptySet(),
            selectedPlugins = emptySet(),
            preferredBingeGroup = "same-group",
            preferBingeGroupInSelection = true,
        )

        assertNull(selected)
    }

    @Test
    fun `first stream mode can select direct debrid candidate without resolved URL`() {
        val directDebrid = stream(
            addonName = "Torbox Instant",
            url = null,
            name = "TB Instant",
            directDebrid = true,
        )

        val selected = StreamAutoPlaySelector.selectAutoPlayStream(
            streams = listOf(directDebrid),
            mode = StreamAutoPlayMode.FIRST_STREAM,
            regexPattern = "",
            source = StreamAutoPlaySource.ALL_SOURCES,
            installedAddonNames = emptySet(),
            selectedAddons = emptySet(),
            selectedPlugins = emptySet(),
        )

        assertEquals(directDebrid, selected)
    }

    @Test
    fun `first stream mode does not auto select external url browser link`() {
        val external = stream(
            addonName = "External Addon",
            externalUrl = "https://example.com/watch",
            name = "Watch on site",
        )

        val selected = StreamAutoPlaySelector.selectAutoPlayStream(
            streams = listOf(external),
            mode = StreamAutoPlayMode.FIRST_STREAM,
            regexPattern = "",
            source = StreamAutoPlaySource.ALL_SOURCES,
            installedAddonNames = setOf("External Addon"),
            selectedAddons = emptySet(),
            selectedPlugins = emptySet(),
        )

        assertNull(selected)
    }

    @Test
    fun `timeout evaluation keeps pending regex debrid candidate open`() {
        val pending = stream(
            addonName = "Torrentio",
            name = "The Show 1080p",
            infoHash = "hash-pending",
            cacheState = StreamDebridCacheState.CHECKING,
        )

        val evaluation = StreamAutoPlaySelector.evaluateAutoPlayStream(
            streams = listOf(pending),
            mode = StreamAutoPlayMode.REGEX_MATCH,
            regexPattern = "1080p",
            source = StreamAutoPlaySource.ALL_SOURCES,
            installedAddonNames = setOf("Torrentio"),
            selectedAddons = emptySet(),
            selectedPlugins = emptySet(),
            debridEnabled = true,
            activeResolverProviderId = "premiumize",
        )

        assertNull(evaluation.stream)
        assertTrue(evaluation.hasPendingDebridCandidate)
    }

    @Test
    fun `timeout evaluation still selects direct link while debrid candidate is pending`() {
        val pending = stream(
            addonName = "Torrentio",
            name = "The Show 1080p",
            infoHash = "hash-pending",
            cacheState = StreamDebridCacheState.CHECKING,
        )
        val direct = stream(
            addonName = "Direct Addon",
            url = "https://example.com/video.mp4",
            name = "The Show 1080p",
        )

        val evaluation = StreamAutoPlaySelector.evaluateAutoPlayStream(
            streams = listOf(pending, direct),
            mode = StreamAutoPlayMode.REGEX_MATCH,
            regexPattern = "1080p",
            source = StreamAutoPlaySource.ALL_SOURCES,
            installedAddonNames = setOf("Torrentio", "Direct Addon"),
            selectedAddons = emptySet(),
            selectedPlugins = emptySet(),
            debridEnabled = true,
            activeResolverProviderId = "premiumize",
        )

        assertEquals(direct, evaluation.stream)
        assertFalse(evaluation.hasPendingDebridCandidate)
    }

    @Test
    fun `direct debrid candidate must match active resolver`() {
        val torbox = stream(
            addonName = "Comet",
            name = "TB Instant",
            directDebrid = true,
            directDebridService = "torbox",
        )

        val evaluation = StreamAutoPlaySelector.evaluateAutoPlayStream(
            streams = listOf(torbox),
            mode = StreamAutoPlayMode.FIRST_STREAM,
            regexPattern = "",
            source = StreamAutoPlaySource.ALL_SOURCES,
            installedAddonNames = setOf("Comet"),
            selectedAddons = emptySet(),
            selectedPlugins = emptySet(),
            debridEnabled = true,
            activeResolverProviderId = "premiumize",
        )

        assertNull(evaluation.stream)
        assertFalse(evaluation.hasPendingDebridCandidate)
    }

    @Test
    fun `nested exclusions do not crash regex selection`() {
        val stream = stream(
            addonName = "Direct Addon",
            url = "https://example.com/video.mp4",
            name = "Movie 1080p WEB",
        )

        val selected = StreamAutoPlaySelector.selectAutoPlayStream(
            streams = listOf(stream),
            mode = StreamAutoPlayMode.REGEX_MATCH,
            regexPattern = "^(?!.*\\b(CAM(?!RIP)|TS)\\b).*1080p",
            source = StreamAutoPlaySource.ALL_SOURCES,
            installedAddonNames = setOf("Direct Addon"),
            selectedAddons = emptySet(),
            selectedPlugins = emptySet(),
        )

        assertEquals(stream, selected)
    }

    @Test
    fun `first stream mode prefers a well seeded torrent over a larger poorly seeded one`() {
        val huge = torrent(name = "Huge", seeders = 6, gigabytes = 60)
        val healthy = torrent(name = "Healthy", seeders = 120, gigabytes = 15)

        val evaluation = firstStream(listOf(huge, healthy))

        assertEquals(healthy, evaluation.stream)
        assertEquals(listOf(healthy, huge), evaluation.readyStreams)
    }

    @Test
    fun `resolution tier still decides before seeder health between healthy torrents`() {
        val fourK = torrent(name = "4K", seeders = 12, gigabytes = 20, width = 3840)
        val fullHd = torrent(name = "Full HD", seeders = 500, gigabytes = 20)

        assertEquals(fourK, firstStream(listOf(fullHd, fourK)).stream)
    }

    @Test
    fun `a poorly seeded torrent does not outrank a healthy one of a lower resolution tier`() {
        val weakFourK = torrent(name = "4K", seeders = 6, gigabytes = 20, width = 3840)
        val fullHd = torrent(name = "Full HD", seeders = 500, gigabytes = 20)

        val evaluation = firstStream(listOf(weakFourK, fullHd))

        assertEquals(fullHd, evaluation.stream)
        assertEquals(listOf(fullHd, weakFourK), evaluation.readyStreams)
    }

    @Test
    fun `a cam release is tried last`() {
        val cam = torrent(name = "Movie HDCAM", seeders = 900, gigabytes = 20, width = 3840)
        val webDl = torrent(name = "Movie WEB-DL", seeders = 20, gigabytes = 5)

        val evaluation = firstStream(listOf(cam, webDl))

        assertEquals(webDl, evaluation.stream)
        assertEquals(listOf(webDl, cam), evaluation.readyStreams)
        assertEquals(cam, firstStream(listOf(cam)).stream)
    }

    @Test
    fun `a file above the comfortable bitrate is tried after one that fits`() {
        val remux = torrent(name = "Remux", seeders = 60, gigabytes = 60)
        val encode = torrent(name = "Encode", seeders = 60, gigabytes = 20)

        assertEquals(remux, firstStream(listOf(encode, remux)).stream)
        val evaluation = firstStream(listOf(remux, encode), ranking = StreamRanking(runtimeMinutes = 120))
        assertEquals(listOf(encode, remux), evaluation.readyStreams)
    }

    @Test
    fun `size cap skips larger sources and is ignored when every source is larger`() {
        val small = torrent(name = "Small", seeders = 60, gigabytes = 8)
        val large = torrent(name = "Large", seeders = 60, gigabytes = 30)
        val gigabyte = 1_073_741_824L

        assertEquals(large, firstStream(listOf(small, large)).stream)

        val capped = firstStream(listOf(small, large), maxFileBytes = 20 * gigabyte)
        assertEquals(small, capped.stream)
        assertEquals(listOf(small), capped.readyStreams)

        val allAboveCap = firstStream(listOf(small, large), maxFileBytes = 5 * gigabyte)
        assertEquals(large, allAboveCap.stream)
        assertEquals(listOf(large, small), allAboveCap.readyStreams)
    }

    @Test
    fun `torrents stay preferred over non-torrent sources`() {
        val direct = stream(
            addonName = "AddonA",
            url = "https://example.com/direct.m3u8",
            name = "Direct 2160p",
        )
        val weakTorrent = torrent(name = "Weak", seeders = 1, gigabytes = 2)

        assertEquals(weakTorrent, firstStream(listOf(direct, weakTorrent)).stream)
        assertEquals(direct, firstStream(listOf(direct)).stream)
    }

    @Test
    fun `preferred audio language breaks a tie between equally healthy sources`() {
        val plain = torrent(name = "Movie WEB-DL", seeders = 60, gigabytes = 12)
        val dubbed = torrent(name = "Movie TR Dublaj", seeders = 60, gigabytes = 8)
        val weakDub = torrent(name = "Movie TR Dublaj", seeders = 5, gigabytes = 8)

        assertEquals(plain, firstStream(listOf(dubbed, plain)).stream)
        assertEquals(dubbed, firstStream(listOf(plain, dubbed), ranking = StreamRanking(preferredLanguage = "tur")).stream)
        assertEquals(plain, firstStream(listOf(weakDub, plain), ranking = StreamRanking(preferredLanguage = "tur")).stream)
    }

    private fun firstStream(
        streams: List<StreamItem>,
        ranking: StreamRanking = StreamRanking(),
        maxFileBytes: Long? = null,
    ): StreamAutoPlayEvaluation = StreamAutoPlaySelector.evaluateAutoPlayStream(
        streams = streams,
        mode = StreamAutoPlayMode.FIRST_STREAM,
        regexPattern = "",
        source = StreamAutoPlaySource.ALL_SOURCES,
        installedAddonNames = setOf("AddonA"),
        selectedAddons = emptySet(),
        selectedPlugins = emptySet(),
        ranking = ranking,
        maxFileBytes = maxFileBytes,
    )

    // A torrent with a ready link, so it is auto-playable on every platform.
    private fun torrent(
        name: String,
        seeders: Int,
        gigabytes: Long,
        width: Int = 1920,
    ): StreamItem = StreamItem(
        name = name,
        url = "https://example.com/video.mkv",
        infoHash = "hash-$name-$seeders",
        addonName = "AddonA",
        addonId = "addon:AddonA",
        seeders = seeders,
        verifiedMedia = VerifiedStreamMedia(width, 800, "h264", gigabytes * 1_073_741_824L),
    )

    private fun stream(
        addonName: String,
        url: String? = null,
        externalUrl: String? = null,
        name: String? = null,
        bingeGroup: String? = null,
        directDebrid: Boolean = false,
        directDebridService: String = "torbox",
        infoHash: String? = null,
        cacheState: StreamDebridCacheState? = null,
    ): StreamItem = StreamItem(
        name = name,
        url = url,
        externalUrl = externalUrl,
        infoHash = infoHash,
        addonName = addonName,
        addonId = "addon:$addonName",
        clientResolve = if (directDebrid) {
            StreamClientResolve(
                type = "debrid",
                service = directDebridService,
                isCached = true,
                infoHash = "hash",
            )
        } else {
            null
        },
        debridCacheStatus = cacheState?.let { state ->
            StreamDebridCacheStatus(
                providerId = "premiumize",
                providerName = "Premiumize",
                state = state,
            )
        },
        behaviorHints = StreamBehaviorHints(
            bingeGroup = bingeGroup,
        ),
    )
}
