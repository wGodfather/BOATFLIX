package com.nuvio.app.features.downloads

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class DownloadAttemptRegistryTest {
    private class Handle : DownloadsTaskHandle {
        var cancelled = 0
        override fun cancel() { cancelled++ }
    }

    private fun item(id: String = "dl", status: DownloadStatus = DownloadStatus.Downloading) = DownloadItem(
        id = id, contentType = "series", parentMetaId = "crown", parentMetaType = "series", videoId = "crown:1:1",
        title = "The Crown", streamTitle = "The.Crown.S01", providerName = "BOAT", sourceUrl = "magnet:?xt=urn:btih:${"a".repeat(40)}",
        fileName = "crown.mkv", status = status, createdAtEpochMs = 1, updatedAtEpochMs = 1, p2pInfoHash = "a".repeat(40),
    )

    @Test fun resumeWaitsForThePausedAttemptToUnwindAndThenStartsOnce() {
        val registry = DownloadAttemptRegistry()
        val paused = assertNotNull(registry.reserve(item()))
        val handle = Handle()
        assertFalse(registry.register(paused, handle))
        assertTrue(registry.isCurrent(paused))

        // Pause: the handle is cancelled, but the attempt keeps unwinding on its IO thread.
        assertSame(handle, registry.detach("dl"))
        assertFalse(registry.isCurrent(paused))
        assertEquals(emptySet(), registry.currentIds())

        // Resume before it finished: queued, nothing starts, no second writer on the partial file.
        val resumed = item()
        assertNull(registry.reserve(resumed))

        // The paused attempt's late onPaused must neither flip the item nor be mistaken for current.
        val completion = registry.finish(paused)
        assertFalse(completion.wasCurrent)
        assertSame(resumed, completion.next)

        // Now the resume may start, and it is the only live attempt.
        val next = assertNotNull(registry.reserve(resumed))
        assertTrue(registry.isCurrent(next))
        assertEquals(setOf("dl"), registry.currentIds())
        assertFalse(registry.register(next, Handle()))
        assertTrue(registry.finish(next).wasCurrent)
        assertNull(registry.finish(next).next)
    }

    @Test fun aSecondPauseForgetsTheQueuedResume() {
        val registry = DownloadAttemptRegistry()
        val first = assertNotNull(registry.reserve(item()))
        registry.register(first, Handle())
        registry.detach("dl")
        assertNull(registry.reserve(item()))
        assertNull(registry.detach("dl"))
        assertNull(registry.finish(first).next)
        assertNotNull(registry.reserve(item()))
    }

    @Test fun pauseBeforeTheHandleArrivesCancelsItOnRegistration() {
        val registry = DownloadAttemptRegistry()
        val attempt = assertNotNull(registry.reserve(item()))
        assertNull(registry.detach("dl"))
        assertTrue(registry.register(attempt, Handle()))
        assertFalse(registry.isCurrent(attempt))
    }

    @Test fun callbacksOfAFinishedOrUnknownAttemptAreFenced() {
        val registry = DownloadAttemptRegistry()
        val attempt = assertNotNull(registry.reserve(item()))
        registry.register(attempt, Handle())
        assertTrue(registry.finish(attempt).wasCurrent)
        assertFalse(registry.isCurrent(attempt))
        assertFalse(registry.finish(attempt).wasCurrent)
        assertTrue(registry.register(attempt, Handle()))
        assertFalse(registry.isCurrent(DownloadAttempt("dl")))
    }

    @Test fun detachAllCancelsEveryRunningAttemptAndDropsTheQueue() {
        val registry = DownloadAttemptRegistry()
        val a = assertNotNull(registry.reserve(item("a")))
        val b = assertNotNull(registry.reserve(item("b")))
        val handleA = Handle()
        registry.register(a, handleA)
        registry.detach("b")
        assertNull(registry.reserve(item("b")))
        assertEquals(listOf<DownloadsTaskHandle>(handleA), registry.detachAll())
        assertNull(registry.finish(b).next)
        assertFalse(registry.finish(a).wasCurrent)
    }

    @Test fun removingARunningDownloadHandsItBackWhenTheTransferHasStopped() {
        val registry = DownloadAttemptRegistry()
        val removedItem = item()
        val attempt = assertNotNull(registry.reserve(removedItem))
        val handle = Handle()
        registry.register(attempt, handle)
        assertTrue(registry.isLive("dl"))

        // Cancel: the transfer is stopped, but it still holds the partial file until it unwinds.
        assertSame(handle, registry.remove(removedItem))
        assertFalse(registry.isCurrent(attempt))
        assertTrue(registry.isLive("dl"))

        // Its last callback (any of them) carries the removal, so the files are deleted after it closed them.
        val completion = registry.finish(attempt)
        assertFalse(completion.wasCurrent)
        assertSame(removedItem, completion.removed)
        assertFalse(registry.isLive("dl"))
        assertNull(registry.finish(attempt).removed)
    }

    @Test fun removingAPausedDownloadWhoseAttemptStillUnwindsAlsoDefersTheCleanup() {
        val registry = DownloadAttemptRegistry()
        val attempt = assertNotNull(registry.reserve(item()))
        registry.register(attempt, Handle())
        registry.detach("dl")
        assertNull(registry.reserve(item()))
        val removedItem = item(status = DownloadStatus.Paused)
        assertNull(registry.remove(removedItem), "the pause already cancelled the handle")
        val completion = registry.finish(attempt)
        assertSame(removedItem, completion.removed)
        assertNull(completion.next, "the queued resume of a removed download must not start")
    }

    @Test fun removingAnIdleDownloadLeavesNothingBehind() {
        val registry = DownloadAttemptRegistry()
        assertNull(registry.remove(item(status = DownloadStatus.Paused)))
        assertFalse(registry.isLive("dl"))
        val next = assertNotNull(registry.reserve(item()))
        assertNull(registry.finish(next).removed)
    }

    @Test fun pausedAndResumedItemsMeasureAgainInsteadOfShowingZero() {
        val stale = item().copy(totalBytes = 6_706_879_304, downloadedBytes = 40_467_128,
            downloadSpeedBytesPerSecond = 146_432, speedUpdatedAtEpochMs = 10_000)
        assertEquals(0L, stale.currentSpeed(20_000))
        assertNull(stale.etaSeconds(stale.currentSpeed(20_000)))
        val resumed = stale.withoutSpeedSample()
        assertNull(resumed.downloadSpeedBytesPerSecond)
        assertNull(resumed.currentSpeed(20_000))
        assertEquals(stale.downloadedBytes, resumed.downloadedBytes)
        assertSame(resumed, resumed.withoutSpeedSample())
    }
}
