package com.nuvio.app.features.streams

import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.test.*

class DevicePlaybackTest {
    private val gigabyte = 1_073_741_824L

    /** Hardware H.264 and H.265 in 8-bit up to 1080p; 10-bit H.265 and AV1 only in software. */
    private val tablet = listOf(
        DeclaredVideoDecoder(StreamVideoCodec.H264, hardware = true, tenBit = false, maxWidth = 1920),
        DeclaredVideoDecoder(StreamVideoCodec.H265, hardware = true, tenBit = false, maxWidth = 1920),
        DeclaredVideoDecoder(StreamVideoCodec.H265, hardware = false, tenBit = true, maxWidth = 3840),
        DeclaredVideoDecoder(StreamVideoCodec.AV1, hardware = false, tenBit = true, maxWidth = 3840),
    )
    private val fullTv = listOf(StreamVideoCodec.H264, StreamVideoCodec.H265, StreamVideoCodec.AV1, StreamVideoCodec.VP9)
        .map { DeclaredVideoDecoder(it, hardware = true, tenBit = it != StreamVideoCodec.H264, maxWidth = 3840) }

    private fun torrent(name: String, seeders: Int = 80, gigabytes: Int = 10) =
        StreamItem(name = name, addonName = "Example", addonId = "addon:example", seeders = seeders,
            infoHash = "0123456789012345678901234567890123456789",
            behaviorHints = StreamBehaviorHints(videoSize = gigabytes * gigabyte))

    private fun playback(name: String, decoders: List<DeclaredVideoDecoder>? = tablet) = torrent(name).devicePlayback(decoders)

    @Test fun `a label states its codec as a word of its own`() {
        listOf("Movie.1080p.x264-GRP", "Movie H264", "Movie.1080p.H.264.AAC", "Movie 1080p AVC REMUX", "Movie h 264")
            .forEach { assertEquals(StreamVideoCodec.H264, labelVideoCodec(it), it) }
        listOf("Movie.1080p.x265.10bit", "Movie_H265_1080p", "Movie.H.265", "Movie [HEVC]", "Movie HEVC x265")
            .forEach { assertEquals(StreamVideoCodec.H265, labelVideoCodec(it), it) }
        assertEquals(StreamVideoCodec.AV1, labelVideoCodec("Movie.2160p.AV1.Opus"))
        assertEquals(StreamVideoCodec.VP9, labelVideoCodec("Movie 1080p VP9"))
    }

    @Test fun `an unknown or contradicting codec stays unknown`() {
        listOf(
            "Movie 2019 1080p", "Movie 264", "Movie.265.1080p", "Route 264 S01E265", "MAVC 1080p", "Savchenko 264", "NAV1 1080p",
            "Movie.XviD", "Movie x264 and x265", "",
        ).forEach { assertNull(labelVideoCodec(it), it) }
        assertNull(torrent("Movie 2160p HDR").videoFormat())
    }

    @Test fun `10-bit is read from the bit depth the profile and HDR`() {
        listOf(
            "x265 10bit", "x265.10-bit", "x265 10 bit", "x264 Hi10P", "HEVC Main10", "HEVC Main 10", "HEVC HDR", "HEVC HDR10",
            "HEVC HDR10+", "HEVC DV", "HEVC DoVi", "HEVC Dolby Vision",
        ).forEach { assertTrue(labelStatesTenBit(it), it) }
        listOf(
            "Movie x265", "Movie 8bit x265", "Movie HDRip x264", "Movie DVDRip", "Movie HDTV", "Movie 10 x265", "Big Bit 10",
            "movie dv x265", "Movie Dolby Digital", "The Main 1080p",
        ).forEach { assertFalse(labelStatesTenBit(it), it) }
    }

    @Test fun `the format is read across the name the description and the file name`() {
        val source = torrent("BOAT 1080p").copy(description = "Movie 10bit",
            behaviorHints = StreamBehaviorHints(filename = "Movie.2019.x265.mkv"))
        assertEquals(StreamVideoFormat(StreamVideoCodec.H265, tenBit = true, width = 1920), source.videoFormat())
        // Nothing stated: 8-bit is not claimed either, tenBit only says that no label mentions it.
        assertEquals(StreamVideoFormat(StreamVideoCodec.H265, tenBit = false, width = 0), torrent("Movie x265").videoFormat())
    }

    @Test fun `only a format without a hardware decoder is reported`() {
        assertEquals(DevicePlayback.Software, playback("Movie 1080p x265 10bit"))
        assertEquals(DevicePlayback.Software, playback("Movie 1080p x264 Hi10P"))
        assertEquals(DevicePlayback.Software, playback("Movie 1080p AV1"))
        assertEquals(DevicePlayback.Software, playback("Movie AV1")) // no resolution stated
        assertEquals(DevicePlayback.Fine, playback("Movie 1080p x265"))
        assertEquals(DevicePlayback.Fine, playback("Movie 1080p x264"))
        assertEquals(DevicePlayback.Fine, playback("Movie x265"))
    }

    @Test fun `2160p without a fitting hardware decoder may stutter`() {
        assertEquals(DevicePlayback.MayStutter, playback("Movie 2160p x265 HDR"))
        // The format is decoded in hardware, the size is above what the decoder declares.
        assertEquals(DevicePlayback.MayStutter, playback("Movie 2160p x265"))
        assertEquals(DevicePlayback.Fine, playback("Movie 2160p x265 HDR", fullTv))
        assertEquals(DevicePlayback.Fine, playback("Movie 2160p AV1 10bit", fullTv))
    }

    @Test fun `an unknown format or a silent platform is never reported`() {
        assertEquals(DevicePlayback.Fine, playback("Movie 2160p HDR"))
        assertEquals(DevicePlayback.Fine, playback("Movie 1080p XviD"))
        assertEquals(DevicePlayback.Fine, playback("Movie 2160p x265 HDR", decoders = null))
    }

    @Test fun `hardware playback decides between otherwise equal sources`() {
        val ranking = StreamRanking(deviceDecoders = MutableStateFlow(tablet))
        val software = torrent("Movie 1080p x265 10bit", gigabytes = 12)
        val hardware = torrent("Movie 1080p x264", gigabytes = 10)
        val unknown = torrent("Movie 1080p WEB-DL", gigabytes = 11)
        val order = listOf(unknown, hardware, software)
        listOf(listOf(software, hardware, unknown), listOf(hardware, unknown, software), listOf(unknown, software, hardware))
            .forEach { assertEquals(order, it.sortedForSourceListing(ranking)) }
        // Without the device's answer the order is the bitrate order, as before.
        assertEquals(listOf(software, unknown, hardware), order.sortedForSourceListing())
        assertEquals(listOf(software, unknown, hardware),
            order.sortedForSourceListing(StreamRanking(deviceDecoders = MutableStateFlow(null))))
    }

    @Test fun `hardware playback never outranks a proper release a healthy swarm the resolution or the language`() {
        val ranking = StreamRanking(preferredLanguage = "tur", deviceDecoders = MutableStateFlow(tablet))
        val software = torrent("Movie 1080p x265 10bit WEB-DL")
        val cam = torrent("Movie 1080p x264 HDCAM")
        val weak = torrent("Movie 1080p x264 WEB-DL", seeders = 5)
        val lowResolution = torrent("Movie 720p x264 WEB-DL")
        assertEquals(listOf(software, lowResolution, weak, cam),
            listOf(cam, weak, lowResolution, software).sortedForSourceListing(ranking))
        val dubbed = torrent("Movie 1080p x265 10bit TR Dublaj")
        val hardware = torrent("Movie 1080p x264 WEB-DL")
        assertEquals(listOf(dubbed, hardware, software), listOf(software, hardware, dubbed).sortedForSourceListing(ranking))
    }
}
