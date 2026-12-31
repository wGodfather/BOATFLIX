package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TorrentReadAheadPlanTest {
    private val mib = 1024L * 1024
    private val gib = 1024L * mib

    @Test
    fun `the distance is seventy five seconds of film at the average bitrate`() {
        // 9 GB in two hours is 1.25 MB a second.
        val lead = torrentReadAheadLeadBytes(fileBytes = 9_000_000_000L, durationMs = 7_200_000L, metered = false)
        assertEquals(93_750_000L, lead)
    }

    @Test
    fun `a high bitrate is capped and a low one gets the minimum`() {
        assertEquals(
            TORRENT_READ_AHEAD_MAX_BYTES,
            torrentReadAheadLeadBytes(fileBytes = 80 * gib, durationMs = 7_200_000L, metered = false),
        )
        assertEquals(
            TORRENT_READ_AHEAD_MIN_BYTES,
            torrentReadAheadLeadBytes(fileBytes = 700 * mib, durationMs = 2_700_000L, metered = false),
        )
    }

    @Test
    fun `an hour and a half is assumed until the duration is known`() {
        val lead = torrentReadAheadLeadBytes(fileBytes = 10_800_000_000L, durationMs = -1L, metered = false)
        assertEquals(150_000_000L, lead)
    }

    @Test
    fun `a metered network pulls in only the minimum`() {
        assertEquals(
            TORRENT_READ_AHEAD_MIN_BYTES,
            torrentReadAheadLeadBytes(fileBytes = 80 * gib, durationMs = 7_200_000L, metered = true),
        )
    }

    @Test
    fun `an unknown file size gives no distance and no target`() {
        assertEquals(0L, torrentReadAheadLeadBytes(fileBytes = -1L, durationMs = 7_200_000L, metered = false))
        assertNull(torrentReadAheadTarget(readerPosition = 0L, pilotPosition = null, fileBytes = -1L, leadBytes = 0L))
    }

    @Test
    fun `it starts where the player reads`() {
        assertEquals(
            TorrentReadAheadTarget(position = 5 * mib, readUntil = 5 * mib + 200 * mib),
            torrentReadAheadTarget(readerPosition = 5 * mib, pilotPosition = null, fileBytes = 10 * gib, leadBytes = 200 * mib),
        )
    }

    @Test
    fun `it keeps its place between the player and the goal`() {
        assertEquals(
            TorrentReadAheadTarget(position = 150 * mib, readUntil = 300 * mib),
            torrentReadAheadTarget(readerPosition = 100 * mib, pilotPosition = 150 * mib, fileBytes = 10 * gib, leadBytes = 200 * mib),
        )
    }

    @Test
    fun `at the goal it has nothing to read`() {
        val target = torrentReadAheadTarget(
            readerPosition = 100 * mib, pilotPosition = 300 * mib, fileBytes = 10 * gib, leadBytes = 200 * mib,
        )
        assertEquals(TorrentReadAheadTarget(position = 300 * mib, readUntil = 300 * mib), target)
    }

    @Test
    fun `a player that overtook it is where it starts again`() {
        assertEquals(
            TorrentReadAheadTarget(position = 400 * mib, readUntil = 600 * mib),
            torrentReadAheadTarget(readerPosition = 400 * mib, pilotPosition = 350 * mib, fileBytes = 10 * gib, leadBytes = 200 * mib),
        )
    }

    @Test
    fun `after a jump back it starts again at the player`() {
        assertEquals(
            TorrentReadAheadTarget(position = 100 * mib, readUntil = 300 * mib),
            torrentReadAheadTarget(readerPosition = 100 * mib, pilotPosition = 2 * gib, fileBytes = 10 * gib, leadBytes = 200 * mib),
        )
    }

    @Test
    fun `a little beyond the goal is not a jump`() {
        val target = torrentReadAheadTarget(
            readerPosition = 100 * mib, pilotPosition = 310 * mib, fileBytes = 10 * gib, leadBytes = 200 * mib,
        )
        assertEquals(TorrentReadAheadTarget(position = 310 * mib, readUntil = 300 * mib), target)
    }

    @Test
    fun `it never reads beyond the end of the file`() {
        assertEquals(
            TorrentReadAheadTarget(position = 9 * gib, readUntil = 10 * gib),
            torrentReadAheadTarget(readerPosition = 9 * gib, pilotPosition = null, fileBytes = 10 * gib, leadBytes = 2 * gib),
        )
    }

    @Test
    fun `a player reading the index at the end of the file pulls nothing in`() {
        // The last sixty-fourth of the file, and at least 8 MiB.
        assertNull(
            torrentReadAheadTarget(readerPosition = 64 * gib - 900 * mib, pilotPosition = null, fileBytes = 64 * gib, leadBytes = 200 * mib),
        )
        assertNull(
            torrentReadAheadTarget(readerPosition = 95 * mib, pilotPosition = null, fileBytes = 100 * mib, leadBytes = 64 * mib),
        )
    }
}
