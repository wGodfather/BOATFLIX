package com.nuvio.app.features.player

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ExternalTorrentPlaybackTest {
    private val placeholder = "torrent://abc?index=1"
    private val engineUrl = "http://127.0.0.1:8090/stream/1"

    @Test
    fun aTorrentHonoursTheExternalPlayerChoice() {
        fun opens(servesOtherApps: Boolean = true, external: Boolean = false, internal: Boolean = false, setting: Boolean = false) =
            opensTorrentExternally(servesOtherApps, external, internal, setting)

        assertFalse(opens())
        assertTrue(opens(external = true))
        assertTrue(opens(setting = true))
        assertFalse(opens(internal = true, setting = true))
        assertFalse(opens(servesOtherApps = false, external = true, setting = true))
    }

    @Test
    fun theExternalPlayerNeverGetsTheTorrentPlaceholder() {
        assertEquals(engineUrl, externalPlayerSourceUrl(placeholder, true, engineUrl, servesOtherApps = true))
        assertNull(externalPlayerSourceUrl(placeholder, true, null, servesOtherApps = true))
        assertNull(externalPlayerSourceUrl(placeholder, true, engineUrl, servesOtherApps = false))
        val direct = "https://example.com/movie.mkv"
        assertEquals(direct, externalPlayerSourceUrl(direct, false, null, servesOtherApps = false))
    }

    @Test
    fun aStartReportsItsUrlItsErrorOrTheTimeout() = runTest {
        assertEquals(ExternalTorrentStart.Ready(engineUrl), startTorrentForExternalPlayer { engineUrl })
        val error = IllegalStateException("no metadata")
        // Coroutines copy an exception that crosses a scope, so the instance differs on the JVM.
        val failed = startTorrentForExternalPlayer { throw error } as ExternalTorrentStart.Failed
        assertEquals(error.message, failed.error.message)
        assertEquals(ExternalTorrentStart.TimedOut, startTorrentForExternalPlayer { awaitCancellation() })
    }

    @Test
    fun leavingTheScreenCancelsTheStartInsteadOfReportingAnError() = runTest {
        val started = CompletableDeferred<Unit>()
        var result: ExternalTorrentStart? = null
        val job = launch {
            result = startTorrentForExternalPlayer {
                started.complete(Unit)
                awaitCancellation()
            }
        }
        started.await()
        job.cancelAndJoin()
        assertTrue(job.isCancelled)
        assertNull(result)
    }

    @Test
    fun theTorrentIsReleasedOnceWhenTheUserComesBack() {
        var released = 0
        val session = ExternalTorrentSession { released++ }
        session.begin()
        // Leaving and coming back while the torrent still starts keeps it.
        session.onAppPaused()
        session.onAppResumed()
        assertEquals(0, released)

        session.onPlayerOpened(appInFront = true)
        // A resume that belongs to opening the screen, not to coming back.
        session.onAppResumed()
        assertEquals(0, released)

        session.onAppPaused()
        assertEquals(0, released)
        session.onAppResumed()
        session.onAppResumed()
        session.end()
        assertEquals(1, released)
    }

    @Test
    fun aPlayerOpenedAfterTheUserLeftEndsTheSessionOnReturn() {
        var released = 0
        val session = ExternalTorrentSession { released++ }
        session.begin()
        session.onAppPaused()
        session.onPlayerOpened(appInFront = false)
        session.onAppResumed()
        assertEquals(1, released)
    }

    @Test
    fun aScreenThatServesNothingReleasesNothing() {
        var released = 0
        val session = ExternalTorrentSession { released++ }
        session.onPlayerOpened(appInFront = true)
        session.onAppPaused()
        session.onAppResumed()
        session.end()
        assertEquals(0, released)
    }
}
