package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PlayerStatsTest {
    private val labels = PlayerStatsLabels(
        resolution = "Resolution",
        videoCodec = "Video codec",
        audioCodec = "Audio codec",
        audioTrack = "Audio",
        subtitles = "Subtitles",
        buffer = "Buffer",
        droppedFrames = "Dropped frames",
        speed = "Speed",
        torrent = "Torrent",
    )

    @Test
    fun `full engine stats give every line in order`() {
        val lines = buildPlayerStatsLines(
            PlayerStatsInput(
                engine = PlayerEngineStats(
                    videoWidth = 1920,
                    videoHeight = 1080,
                    videoFrameRate = 23.976f,
                    videoCodec = "H.264 (avc1.640028)",
                    audioCodec = "E-AC-3",
                    audioChannels = 6,
                    droppedFrames = 3,
                    bufferedAheadMs = 12_340L,
                ),
                playbackSpeed = 1.25f,
                audioTrackName = "English",
                subtitleName = "Off",
                torrentStatus = "45.0 MB downloaded",
            ),
            labels,
        )
        assertEquals(
            listOf(
                "Resolution: 1920x1080 @ 23.976 fps",
                "Video codec: H.264 (avc1.640028)",
                "Audio codec: E-AC-3 · 5.1",
                "Audio: English",
                "Subtitles: Off",
                "Buffer: 12.3 s",
                "Dropped frames: 3",
                "Speed: 1.25x",
                "Torrent: 45.0 MB downloaded",
            ),
            lines,
        )
    }

    @Test
    fun `without engine stats the snapshot values are used and unknown lines are left out`() {
        val lines = buildPlayerStatsLines(
            PlayerStatsInput(
                engine = null,
                snapshotVideoWidth = 0,
                snapshotVideoHeight = 0,
                snapshotBufferedAheadMs = 4_000L,
                playbackSpeed = 1f,
                audioTrackName = "  ",
                subtitleName = null,
                torrentStatus = null,
            ),
            labels,
        )
        assertEquals(listOf("Buffer: 4.0 s", "Speed: 1x"), lines)
    }

    @Test
    fun `snapshot resolution is the fallback when the engine has none`() {
        val lines = buildPlayerStatsLines(
            PlayerStatsInput(
                engine = PlayerEngineStats(videoWidth = 0, videoHeight = null, bufferedAheadMs = 0L),
                snapshotVideoWidth = 1280,
                snapshotVideoHeight = 720,
            ),
            labels,
        )
        assertEquals("Resolution: 1280x720", lines.first())
    }

    @Test
    fun `seconds are rounded to a tenth`() {
        assertEquals("0.0 s", formatStatsSeconds(-500L))
        assertEquals("0.0 s", formatStatsSeconds(49L))
        assertEquals("0.1 s", formatStatsSeconds(50L))
        assertEquals("12.3 s", formatStatsSeconds(12_340L))
        assertEquals("60.0 s", formatStatsSeconds(59_960L))
    }

    @Test
    fun `frame rates drop trailing zeros`() {
        assertEquals("24", formatStatsFrameRate(24f))
        assertEquals("23.976", formatStatsFrameRate(23.976f))
        assertEquals("29.97", formatStatsFrameRate(29.97f))
        assertEquals("25.5", formatStatsFrameRate(25.5f))
    }

    @Test
    fun `channel counts use the usual layouts`() {
        assertEquals("2.0", formatAudioChannels(2))
        assertEquals("5.1", formatAudioChannels(6))
        assertEquals("7.1", formatAudioChannels(8))
        assertEquals("3 ch", formatAudioChannels(3))
    }

    @Test
    fun `codec names come from the mime type with the codecs string`() {
        assertEquals("H.264 (avc1.640028)", playerCodecDisplayName("video/avc", "avc1.640028"))
        assertEquals("HEVC", playerCodecDisplayName("video/hevc", null))
        assertEquals("AAC (mp4a.40.2)", playerCodecDisplayName("audio/mp4a-latm", "mp4a.40.2"))
        assertEquals("E-AC-3", playerCodecDisplayName("AUDIO/EAC3", " "))
        assertEquals("x-unknown", playerCodecDisplayName("video/x-unknown", null))
        assertEquals("opus", playerCodecDisplayName(null, "opus"))
        assertNull(playerCodecDisplayName(null, null))
        assertNull(playerCodecDisplayName("", ""))
    }
}
