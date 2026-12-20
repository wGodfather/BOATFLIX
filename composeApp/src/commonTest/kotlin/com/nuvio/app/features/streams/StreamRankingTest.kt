package com.nuvio.app.features.streams

import com.nuvio.app.features.player.PlayerSettingsUiState
import com.nuvio.app.features.player.STREAM_AUTO_PLAY_MAX_SIZE_GB_VALUES
import com.nuvio.app.features.player.STREAM_LISTING_DEFAULT_MIN_SEEDERS
import com.nuvio.app.features.player.STREAM_LISTING_DEFAULT_MIN_SIZE_MB
import com.nuvio.app.features.player.STREAM_LISTING_DEFAULT_MIN_WIDTH
import com.nuvio.app.features.player.STREAM_LISTING_MIN_SEEDERS_VALUES
import com.nuvio.app.features.player.STREAM_LISTING_MIN_SIZE_MB_VALUES
import com.nuvio.app.features.player.STREAM_LISTING_MIN_WIDTH_VALUES
import kotlin.test.*

class StreamRankingTest {
    private val gigabyte = 1_073_741_824L
    private val turkish = StreamRanking(preferredLanguage = "tur")

    private fun torrent(name: String, seeders: Int?, bytes: Long, width: Int = 1920, durationSeconds: Double? = null) =
        StreamItem(name = name, addonName = "Example", addonId = "addon:example", seeders = seeders,
            infoHash = "0123456789012345678901234567890123456789",
            verifiedMedia = VerifiedStreamMedia(width, 800, "h264", bytes, durationSeconds))

    @Test fun `seeder health has three buckets and unknown counts as the lowest`() {
        assertEquals(listOf(0, 0, 0), listOf(null, 0, 9).map(::seederHealthBucket))
        assertEquals(listOf(1, 1), listOf(10, 49).map(::seederHealthBucket))
        assertEquals(listOf(2, 2), listOf(50, 5000).map(::seederHealthBucket))
    }

    @Test fun `resolution tiers follow the standard widths`() {
        assertEquals(listOf(0, 0, 1, 1, 2, 3, 4, 5), listOf(0, 1279, 1280, 1919, 1920, 2560, 3840, 7680).map(::resolutionTier))
    }

    @Test fun `a well seeded source beats a larger poorly seeded one of the same tier`() {
        val huge = torrent("Huge", seeders = 6, bytes = 60 * gigabyte)
        val healthy = torrent("Healthy", seeders = 120, bytes = 15 * gigabyte)
        assertEquals(listOf(healthy, huge), listOf(huge, healthy).sortedForSourceListing())
    }

    @Test fun `between healthy sources the resolution tier outranks seeder health`() {
        val fourK = torrent("4K", seeders = 12, bytes = 20 * gigabyte, width = 3840)
        val fullHd = torrent("Full HD", seeders = 500, bytes = 20 * gigabyte)
        assertEquals(listOf(fourK, fullHd), listOf(fullHd, fourK).sortedForSourceListing())
    }

    @Test fun `a poorly seeded source is below a healthy one of a lower resolution tier`() {
        val weakFourK = torrent("Weak 4K", seeders = 9, bytes = 20 * gigabyte, width = 3840)
        val fullHd = torrent("Full HD", seeders = 10, bytes = 8 * gigabyte)
        val hd = torrent("HD", seeders = 60, bytes = 4 * gigabyte, width = 1280)
        assertEquals(listOf(fullHd, hd, weakFourK), listOf(weakFourK, hd, fullHd).sortedForSourceListing())
        // Among poorly seeded sources the resolution tier decides as before.
        val weakFullHd = torrent("Weak Full HD", seeders = 9, bytes = 30 * gigabyte)
        assertEquals(listOf(weakFourK, weakFullHd), listOf(weakFullHd, weakFourK).sortedForSourceListing())
    }

    @Test fun `a cam release is last among playable sources`() {
        val cam = torrent("Movie 2024 HDCAM", seeders = 900, bytes = 20 * gigabyte, width = 3840)
        val weak = torrent("Movie 2024 WEB-DL", seeders = 3, bytes = 2 * gigabyte, width = 1280)
        val direct = StreamItem(name = "Direct", addonName = "Example", addonId = "addon:example", url = "https://example.invalid/video.m3u8")
        assertEquals(listOf(weak, direct, cam), listOf(cam, direct, weak).sortedForSourceListing())
    }

    @Test fun `a bitrate above the comfortable ceiling ranks below one that fits`() {
        // 120 minutes: the ceiling of 60 Mbit/s is a file of about 50 GiB.
        val twoHours = StreamRanking(runtimeMinutes = 120)
        val remux = torrent("Remux", seeders = 80, bytes = 60 * gigabyte, width = 3840)
        val heavierRemux = torrent("Heavier remux", seeders = 80, bytes = 80 * gigabyte, width = 3840)
        val encode = torrent("Encode", seeders = 80, bytes = 40 * gigabyte, width = 3840)
        val webDl = torrent("WEB-DL", seeders = 80, bytes = 20 * gigabyte, width = 3840)
        val sources = listOf(heavierRemux, webDl, remux, encode)
        // Under the ceiling the larger one first, above it the lighter one first.
        assertEquals(listOf(encode, webDl, remux, heavierRemux), sources.sortedForSourceListing(twoHours))
        // Without a runtime a size is not a rate: the larger file wins as before. A runtime that cannot be one neither.
        assertEquals(listOf(heavierRemux, remux, encode, webDl), sources.sortedForSourceListing())
        assertEquals(listOf(heavierRemux, remux, encode, webDl), sources.sortedForSourceListing(StreamRanking(runtimeMinutes = 2)))
        // The ceiling decides inside a resolution tier and a health bucket only.
        val fullHd = torrent("Full HD", seeders = 80, bytes = 10 * gigabyte)
        val lessSeeded = torrent("Less seeded", seeders = 20, bytes = 20 * gigabyte, width = 3840)
        assertEquals(listOf(remux, lessSeeded, fullHd), listOf(fullHd, lessSeeded, remux).sortedForSourceListing(twoHours))

        assertEquals(COMFORTABLE_BITRATE_BYTES_PER_SECOND, bitrateRank(COMFORTABLE_BITRATE_BYTES_PER_SECOND, isBytesPerSecond = true))
        assertEquals(-9_000_000.0, bitrateRank(9_000_000.0, isBytesPerSecond = true))
        assertEquals(9_000_000.0, bitrateRank(9_000_000.0, isBytesPerSecond = false))
    }

    @Test fun `inside a health bucket the larger bitrate wins and seeders break the tie`() {
        val small = torrent("Small", seeders = 60, bytes = 10 * gigabyte)
        val large = torrent("Large", seeders = 80, bytes = 20 * gigabyte)
        val smallMoreSeeders = torrent("Small, more seeders", seeders = 90, bytes = 10 * gigabyte)
        assertEquals(listOf(large, smallMoreSeeders, small), listOf(small, large, smallMoreSeeders).sortedForSourceListing())
    }

    @Test fun `bitrate is size per second when the runtime is known and the size otherwise`() {
        val source = torrent("Source", seeders = 50, bytes = 3_600_000_000)
        assertEquals(3_600_000_000.0, source.estimatedBitrate(null))
        assertEquals(3_600_000_000.0, source.estimatedBitrate(0))
        assertEquals(1_000_000.0, source.estimatedBitrate(60))
        // A measured duration is more exact than the catalogue runtime, but is only used together with it.
        val measured = torrent("Measured", seeders = 50, bytes = 3_600_000_000, durationSeconds = 1800.0)
        assertEquals(2_000_000.0, measured.estimatedBitrate(60))
        assertEquals(3_600_000_000.0, measured.estimatedBitrate(null))

        val extended = torrent("Extended", seeders = 50, bytes = 12 * gigabyte, durationSeconds = 9000.0)
        val theatrical = torrent("Theatrical", seeders = 50, bytes = 10 * gigabyte, durationSeconds = 6000.0)
        assertEquals(listOf(extended, theatrical), listOf(theatrical, extended).sortedForSourceListing())
        assertEquals(listOf(theatrical, extended),
            listOf(extended, theatrical).sortedForSourceListing(StreamRanking(runtimeMinutes = 100)))
    }

    @Test fun `the preferred language ranks audio first and a subtitle next`() {
        val plain = torrent("Movie 1080p WEB-DL", seeders = 80, bytes = 12 * gigabyte)
        val subtitled = torrent("Movie 1080p TR Altyazi", seeders = 80, bytes = 10 * gigabyte)
        val dubbed = torrent("Movie 1080p TR Dublaj", seeders = 80, bytes = 8 * gigabyte)
        assertEquals(listOf(2, 1, 0), listOf(dubbed, subtitled, plain).map { it.languageMatch("tur") })
        assertEquals(listOf(dubbed, subtitled, plain), listOf(plain, subtitled, dubbed).sortedForSourceListing(turkish))
        // Without a known language nothing changes: the order is the bitrate order.
        assertEquals(listOf(0, 0, 0), listOf(dubbed, subtitled, plain).map { it.languageMatch(null) })
        assertEquals(listOf(plain, subtitled, dubbed), listOf(dubbed, subtitled, plain).sortedForSourceListing())
    }

    @Test fun `probed languages and addon subtitles count like release name markers`() {
        val source = torrent("Movie 1080p", seeders = 80, bytes = 8 * gigabyte)
        fun probed(audio: List<String>, subtitles: List<String>) = source.copy(
            verifiedMedia = source.verifiedMedia!!.copy(audioLanguages = audio, subtitleLanguages = subtitles))
        assertEquals(2, probed(listOf("eng", "tur"), emptyList()).languageMatch("tur"))
        assertEquals(1, probed(listOf("eng"), listOf("tur")).languageMatch("tur"))
        assertEquals(0, probed(listOf("eng"), listOf("eng")).languageMatch("tur"))
        assertEquals(1, source.copy(externalSubtitles = listOf(StreamSubtitle("https://example.invalid/tr.srt", "tr"))).languageMatch("tur"))
        // A multi-audio release does not confirm any one language.
        assertEquals(0, torrent("Movie 1080p MULTi", seeders = 80, bytes = 8 * gigabyte).languageMatch("tur"))
    }

    @Test fun `the preferred language never outranks resolution tier or seeder health`() {
        val weakDub = torrent("Movie 1080p TR Dublaj", seeders = 5, bytes = 8 * gigabyte)
        val healthyPlain = torrent("Movie 1080p WEB-DL", seeders = 80, bytes = 8 * gigabyte)
        assertEquals(listOf(healthyPlain, weakDub), listOf(weakDub, healthyPlain).sortedForSourceListing(turkish))
        val healthyDub = weakDub.copy(seeders = 80)
        val fourK = torrent("Movie 2160p WEB-DL", seeders = 12, bytes = 8 * gigabyte, width = 3840)
        assertEquals(listOf(fourK, healthyDub), listOf(healthyDub, fourK).sortedForSourceListing(turkish))
    }

    @Test fun `a source in another or an unknown language is not penalised`() {
        val unknown = torrent("Movie 1080p WEB-DL", seeders = 80, bytes = 12 * gigabyte)
        val english = torrent("Movie 1080p English", seeders = 80, bytes = 8 * gigabyte)
        val largerEnglish = torrent("Movie 1080p English BluRay", seeders = 80, bytes = 20 * gigabyte)
        val sources = listOf(english, unknown, largerEnglish)
        assertEquals(listOf(largerEnglish, unknown, english), sources.sortedForSourceListing())
        assertEquals(sources.sortedForSourceListing(), sources.sortedForSourceListing(turkish))
    }

    @Test fun `the favoured language is the audio preference then the app language then the device language`() {
        assertEquals("tur", preferredSourceLanguage("tr", "en", listOf("de-DE")))
        assertEquals("tur", preferredSourceLanguage("device", "tr", listOf("en-US")))
        assertEquals("tur", preferredSourceLanguage("original", "TR"))
        assertEquals("eng", preferredSourceLanguage("device", "device", listOf("en-US", "en")))
        assertEquals("por", preferredSourceLanguage("pt-br", "device"))
        assertNull(preferredSourceLanguage("default", "device"))
        assertNull(preferredSourceLanguage(null, null))
    }

    @Test fun `the auto-play size cap skips larger sources and is ignored when every source is larger`() {
        val small = torrent("Small", seeders = 50, bytes = 8 * gigabyte)
        val large = torrent("Large", seeders = 50, bytes = 30 * gigabyte)
        val unknownSize = StreamItem(name = "Unknown", addonName = "Example", addonId = "addon:example", url = "https://example.invalid/video.m3u8")
        val sources = listOf(large, small, unknownSize)
        assertEquals(listOf(small, unknownSize), sources.withinAutoPlaySizeCap(20 * gigabyte))
        assertEquals(sources, sources.withinAutoPlaySizeCap(null))
        assertEquals(sources, sources.withinAutoPlaySizeCap(0L))
        assertEquals(listOf(large), listOf(large).withinAutoPlaySizeCap(20 * gigabyte))
        // While sources are still loading the cap holds, so a smaller one can still win.
        assertEquals(emptyList(), listOf(large).withinAutoPlaySizeCap(20 * gigabyte, ignoreCapWhenAllLarger = false))
    }

    @Test fun `default settings keep the thresholds that used to be fixed`() {
        val defaults = PlayerSettingsUiState()
        assertEquals(StreamListingThresholds(minimumWidth = 1920, minimumBytes = 1_073_741_824L, minimumSeeders = 5, showNonTorrent = false),
            defaults.streamListingThresholds())
        assertEquals(StreamListingThresholds(), defaults.streamListingThresholds())
        assertNull(defaults.streamAutoPlayMaxBytes())
        assertTrue(STREAM_LISTING_DEFAULT_MIN_WIDTH in STREAM_LISTING_MIN_WIDTH_VALUES)
        assertTrue(STREAM_LISTING_DEFAULT_MIN_SIZE_MB in STREAM_LISTING_MIN_SIZE_MB_VALUES)
        assertTrue(STREAM_LISTING_DEFAULT_MIN_SEEDERS in STREAM_LISTING_MIN_SEEDERS_VALUES)
        assertEquals(0, STREAM_AUTO_PLAY_MAX_SIZE_GB_VALUES.first())
    }

    @Test fun `changed settings become thresholds and an auto-play cap`() {
        val settings = PlayerSettingsUiState(streamListingMinWidth = 1280, streamListingMinSizeMb = 500,
            streamListingMinSeeders = 1, streamShowNonTorrentSources = true, streamAutoPlayMaxSizeGb = 20)
        assertEquals(StreamListingThresholds(minimumWidth = 1280, minimumBytes = 524_288_000L, minimumSeeders = 1, showNonTorrent = true),
            settings.streamListingThresholds())
        assertEquals(20 * gigabyte, settings.streamAutoPlayMaxBytes())
    }

    @Test fun `threshold labels name the value in force`() {
        assertEquals(listOf("720p", "1080p", "2160p"), listOf(1280, 1920, 3840).map(::streamResolutionLabel))
        assertEquals(listOf("500 MB", "1 GB", "2 GB", "5 GB"), listOf(500, 1024, 2048, 5120).map(::streamSizeLabel))
    }
}
