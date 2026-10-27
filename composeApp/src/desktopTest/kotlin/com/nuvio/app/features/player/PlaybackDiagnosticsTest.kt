package com.nuvio.app.features.player

import com.nuvio.app.features.p2p.P2pStreamingState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PlaybackDiagnosticsTest {
    private val lines = mutableListOf<String>()
    private var nowMs = 1_000_000L
    private var p2p: P2pStreamingState = P2pStreamingState.Streaming(
        localUrl = "http://127.0.0.1:1/stream", downloadSpeed = 2_500_000L, uploadSpeed = 0L,
        peers = 12, seeds = 40, bufferProgress = 0.1f, totalProgress = 0.05f, deliveredBytes = 67_108_864L,
    )
    private val diagnostics = PlaybackDiagnostics(clockMs = { nowMs }, p2pState = { p2p }, sink = { lines += it })

    private fun playing(positionMs: Long, bufferedMs: Long, loading: Boolean = false) = PlayerPlaybackSnapshot(
        isLoading = loading, isPlaying = !loading, positionMs = positionMs, bufferedPositionMs = bufferedMs, durationMs = 3_600_000L,
    )

    @Test fun `first snapshot and loading transitions are logged with buffer and swarm figures`() {
        diagnostics.record(playing(10_000L, 40_000L))
        diagnostics.record(playing(12_000L, 13_000L, loading = true))
        diagnostics.record(playing(12_000L, 25_000L, loading = false))
        assertEquals(3, lines.size)
        assertTrue(lines[0].startsWith("start"), lines[0])
        assertTrue(lines[1].startsWith("stall"), lines[1])
        assertTrue(lines[2].startsWith("resume"), lines[2])
        // position, seconds buffered ahead, torrent speed/peers/seeds and delivered bytes are present
        assertTrue("pos=12.0s" in lines[1] && "ahead=1.0s" in lines[1], lines[1])
        assertTrue("down=2.5MB/s" in lines[1] && "peers=12" in lines[1] && "seeds=40" in lines[1], lines[1])
        assertTrue("preloaded=67.1MB" in lines[1], lines[1])
    }

    @Test fun `steady playback is sampled every five seconds and reports how far the position advanced`() {
        diagnostics.record(playing(0L, 30_000L))
        nowMs += 4_000L
        diagnostics.record(playing(4_000L, 34_000L))
        assertEquals(1, lines.size, "no sample before five seconds")
        nowMs += 1_000L
        diagnostics.record(playing(5_000L, 35_000L))
        assertEquals(2, lines.size)
        assertTrue(lines[1].startsWith("sample"), lines[1])
        // 5.0 s of wall clock, 5.0 s of media: no hidden stall
        assertTrue("advanced=5.0s/5.0s" in lines[1], lines[1])
        nowMs += 5_000L
        diagnostics.record(playing(6_000L, 36_000L))
        // the position moved only 1 s in 5 s while nothing reported loading: a decode/render stall shows here
        assertTrue("advanced=1.0s/5.0s" in lines[2], lines[2])
    }

    @Test fun `paused playback is not sampled`() {
        diagnostics.record(playing(0L, 30_000L))
        nowMs += 10_000L
        diagnostics.record(PlayerPlaybackSnapshot(isLoading = false, isPlaying = false, positionMs = 0L, bufferedPositionMs = 30_000L))
        assertEquals(1, lines.size)
    }

    @Test fun `non torrent playback logs without swarm figures`() {
        p2p = P2pStreamingState.Idle
        diagnostics.record(playing(0L, 5_000L))
        assertTrue("p2p=idle" in lines[0] && "peers=" !in lines[0], lines[0])
    }
}
