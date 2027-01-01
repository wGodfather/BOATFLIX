package com.nuvio.app.features.p2p

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TorrentStorageGuardTest {
    private val gib = 1024L * 1024 * 1024
    private val mib = 1024L * 1024

    @Test
    fun `a film that fits with the reserve is not held back`() {
        assertNull(torrentStorageShortage(fileBytes = 4 * gib, storedBytes = 0L, freeBytes = 4 * gib + 256 * mib))
    }

    @Test
    fun `a film larger than the free space is refused with both sizes`() {
        assertEquals(
            TorrentStorageShortage(neededBytes = 60 * gib, freeBytes = 3 * gib),
            torrentStorageShortage(fileBytes = 60 * gib, storedBytes = 0L, freeBytes = 3 * gib),
        )
    }

    @Test
    fun `the reserve is kept free beyond the file`() {
        assertEquals(
            TorrentStorageShortage(neededBytes = 4 * gib, freeBytes = 4 * gib + 255 * mib),
            torrentStorageShortage(fileBytes = 4 * gib, storedBytes = 0L, freeBytes = 4 * gib + 255 * mib),
        )
    }

    @Test
    fun `what is on storage already does not have to fit again`() {
        assertNull(torrentStorageShortage(fileBytes = 8 * gib, storedBytes = 6 * gib, freeBytes = 3 * gib))
        assertEquals(
            TorrentStorageShortage(neededBytes = 2 * gib, freeBytes = gib),
            torrentStorageShortage(fileBytes = 8 * gib, storedBytes = 6 * gib, freeBytes = gib),
        )
    }

    @Test
    fun `resuming near the end needs room for the rest only`() {
        assertNull(torrentStorageShortage(fileBytes = 20 * gib, storedBytes = 0L, freeBytes = 4 * gib, startFraction = 0.9f))
        assertEquals(
            TorrentStorageShortage(neededBytes = 20 * gib, freeBytes = 4 * gib),
            torrentStorageShortage(fileBytes = 20 * gib, storedBytes = 0L, freeBytes = 4 * gib, startFraction = 0f),
        )
    }

    @Test
    fun `the stored part and the skipped part are not counted twice`() {
        // Half is stored and playback starts in the middle: the stored half may well be the one before the start.
        assertEquals(
            TorrentStorageShortage(neededBytes = 10 * gib, freeBytes = 4 * gib),
            torrentStorageShortage(fileBytes = 20 * gib, storedBytes = 10 * gib, freeBytes = 4 * gib, startFraction = 0.5f),
        )
    }

    @Test
    fun `a stored size beyond the file counts as the whole file`() {
        assertNull(torrentStorageShortage(fileBytes = 2 * gib, storedBytes = 3 * gib, freeBytes = 300 * mib))
    }

    @Test
    fun `unknown sizes never block playback`() {
        assertNull(torrentStorageShortage(fileBytes = 0L, storedBytes = 0L, freeBytes = 0L))
        assertNull(torrentStorageShortage(fileBytes = 60 * gib, storedBytes = 0L, freeBytes = -1L))
    }

    @Test
    fun `a running stream stops shortly before storage is full`() {
        assertTrue(torrentStorageExhausted(remainingBytes = 10 * gib, freeBytes = 95 * mib))
        assertFalse(torrentStorageExhausted(remainingBytes = 10 * gib, freeBytes = 96 * mib))
    }

    @Test
    fun `a stream whose rest still fits is left alone`() {
        assertFalse(torrentStorageExhausted(remainingBytes = 40 * mib, freeBytes = 60 * mib))
        assertFalse(torrentStorageExhausted(remainingBytes = 0L, freeBytes = 0L))
    }

    @Test
    fun `unknown free space does not stop a running stream`() {
        assertFalse(torrentStorageExhausted(remainingBytes = 10 * gib, freeBytes = -1L))
    }
}
