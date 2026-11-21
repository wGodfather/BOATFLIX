package com.nuvio.app.features.p2p

import com.nuvio.engine.NuvioUploadMode
import com.nuvio.engine.NuvioTorrentProfile
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class P2pStreamingEngineAndroidTest {
    @Test
    fun appOwnedRoutesDisableAutomaticInactivityExpiry() {
        val stateDirectory = File("state")
        val cacheDirectory = File("cache")

        val uploading = buildNuvioEngineConfig(
            stateDirectory = stateDirectory,
            cacheDirectory = cacheDirectory,
            uploadEnabled = true,
            torrentProfile = P2pTorrentProfile.FAST,
            diskCacheCapacityBytes = P2pCacheSize.GB_5.bytes,
        )
        val downloadOnly = buildNuvioEngineConfig(
            stateDirectory = stateDirectory,
            cacheDirectory = cacheDirectory,
            uploadEnabled = false,
            torrentProfile = P2pTorrentProfile.SOFT,
            diskCacheCapacityBytes = P2pCacheSize.NONE.bytes,
        )

        assertEquals(0, uploading.streamInactivityTimeoutMilliseconds)
        assertEquals(256L * 1024 * 1024, uploading.memoryCacheCapacityBytes)
        assertEquals(NuvioUploadMode.Unlimited, uploading.uploadMode)
        assertEquals(NuvioTorrentProfile.Fast, uploading.torrentProfile)
        assertEquals(P2pCacheSize.GB_5.bytes, uploading.diskCacheCapacityBytes)
        assertEquals(0, downloadOnly.streamInactivityTimeoutMilliseconds)
        assertEquals(NuvioUploadMode.Disabled, downloadOnly.uploadMode)
        assertEquals(NuvioTorrentProfile.Soft, downloadOnly.torrentProfile)
        assertEquals(0L, downloadOnly.diskCacheCapacityBytes)
    }

    @Test
    fun engineMemoryCacheScalesWithDeviceRam() {
        val mib = 1024L * 1024
        val gib = 1024L * mib

        assertEquals(64 * mib, engineMemoryCacheBytes(2 * gib))
        assertEquals(96 * mib, engineMemoryCacheBytes(3 * gib))
        assertEquals(128 * mib, engineMemoryCacheBytes(4 * gib))
        assertEquals(192 * mib, engineMemoryCacheBytes(6 * gib))
        assertEquals(256 * mib, engineMemoryCacheBytes(8 * gib))
        // A "4 GB" tablet reports about 3.6 GiB; before this it got the full 256 MiB like any non-Go device.
        assertEquals(116 * mib, engineMemoryCacheBytes(3712 * mib))
        // Never above 256 MiB, never below the engine default; unknown RAM (0) gets the engine default.
        assertEquals(256 * mib, engineMemoryCacheBytes(12 * gib))
        assertEquals(64 * mib, engineMemoryCacheBytes(gib / 2))
        assertEquals(64 * mib, engineMemoryCacheBytes(0L))
    }

    @Test
    fun matchingUnsolicitedStopBecomesTerminalError() {
        val error = unexpectedStreamStopError(
            requestId = 0L,
            eventStreamId = "stream",
            currentStreamId = "stream",
            message = "stream expired after inactivity",
            fallbackMessage = "unknown",
        )

        assertEquals(
            P2pStreamingState.Error("stream expired after inactivity"),
            error,
        )
    }

    @Test
    fun explicitAndStaleStopsAreIgnored() {
        assertNull(
            unexpectedStreamStopError(
                requestId = 7L,
                eventStreamId = "stream",
                currentStreamId = "stream",
                message = "stopped",
                fallbackMessage = "unknown",
            )
        )
        assertNull(
            unexpectedStreamStopError(
                requestId = 0L,
                eventStreamId = "old-stream",
                currentStreamId = "stream",
                message = "stopped",
                fallbackMessage = "unknown",
            )
        )
    }

    @Test
    fun blankStopMessageUsesFallback() {
        assertEquals(
            P2pStreamingState.Error("unknown"),
            unexpectedStreamStopError(
                requestId = 0L,
                eventStreamId = "stream",
                currentStreamId = "stream",
                message = "  ",
                fallbackMessage = "unknown",
            ),
        )
    }

    @Test
    fun globalCachePressureDoesNotBecomeTerminalError() {
        assertNull(
            unexpectedTorrentError(
                requestId = 0L,
                eventTorrentId = null,
                currentTorrentId = "torrent",
                message = "disk cache budget is exceeded by protected torrent data",
                fallbackMessage = "unknown",
            )
        )
    }

    @Test
    fun matchingUnsolicitedTorrentFailureBecomesTerminalError() {
        assertEquals(
            P2pStreamingState.Error("file write failed"),
            unexpectedTorrentError(
                requestId = 0L,
                eventTorrentId = "torrent",
                currentTorrentId = "torrent",
                message = "file write failed",
                fallbackMessage = "unknown",
            ),
        )
    }

    @Test
    fun commandAndStaleTorrentFailuresAreIgnored() {
        assertNull(
            unexpectedTorrentError(
                requestId = 9L,
                eventTorrentId = "torrent",
                currentTorrentId = "torrent",
                message = "failed",
                fallbackMessage = "unknown",
            )
        )
        assertNull(
            unexpectedTorrentError(
                requestId = 0L,
                eventTorrentId = "old-torrent",
                currentTorrentId = "torrent",
                message = "failed",
                fallbackMessage = "unknown",
            )
        )
    }
}
