package com.nuvio.app.features.downloads

import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class DesktopPlaybackPriorityTest {
    private suspend fun waitUntil(condition: () -> Boolean) {
        while (!condition()) delay(10)
    }

    @Test fun aTorrentDownloadYieldsWhilePlaybackRunsAndResumesAfterwards() = runBlocking {
        withTimeout(10_000) {
            val playing = MutableStateFlow(false)
            val waiting = mutableListOf<Boolean>()
            val passes = Channel<Int>(Channel.UNLIMITED)
            val cancelledPasses = AtomicInteger()
            val passCount = AtomicInteger()
            val finish = CompletableDeferred<Unit>()
            val download = launch(Dispatchers.Default) {
                runYieldingToPlayback(playing, { synchronized(waiting) { waiting += it } }) {
                    val pass = passCount.incrementAndGet()
                    passes.send(pass)
                    try {
                        if (pass == 1) awaitCancellation() else finish.await()
                    } catch (error: CancellationException) {
                        cancelledPasses.incrementAndGet()
                        throw error
                    }
                }
            }
            assertEquals(1, passes.receive())

            playing.value = true
            waitUntil { synchronized(waiting) { waiting.toList() } == listOf(true) }
            assertEquals(1, cancelledPasses.get(), "the running pass released the torrent")
            delay(100)
            assertTrue(passes.tryReceive().isFailure, "no transfer while the film plays")

            playing.value = false
            assertEquals(2, passes.receive())
            finish.complete(Unit)
            download.join()
            assertEquals(listOf(true, false), synchronized(waiting) { waiting.toList() })
            assertEquals(2, passCount.get())
        }
    }

    @Test fun aDownloadStartedDuringPlaybackWaitsFirst() = runBlocking {
        withTimeout(10_000) {
            val playing = MutableStateFlow(true)
            val waiting = mutableListOf<Boolean>()
            val passCount = AtomicInteger()
            val download = launch(Dispatchers.Default) {
                runYieldingToPlayback(playing, { synchronized(waiting) { waiting += it } }) { passCount.incrementAndGet() }
            }
            waitUntil { synchronized(waiting) { waiting.isNotEmpty() } }
            delay(100)
            assertEquals(0, passCount.get())
            playing.value = false
            download.join()
            assertEquals(1, passCount.get())
        }
    }

    @Test fun aRealFailureIsNotMistakenForAYield() = runBlocking {
        val failure = assertFailsWith<IllegalStateException> {
            runYieldingToPlayback(MutableStateFlow(false), {}) { error("HTTP 500") }
        }
        assertEquals("HTTP 500", failure.message)
    }

    @Test fun pausingWhileWaitingIsNotSwallowed() = runBlocking {
        withTimeout(10_000) {
            val waiting = CompletableDeferred<Unit>()
            val passCount = AtomicInteger()
            val download = launch(Dispatchers.Default) {
                runYieldingToPlayback(MutableStateFlow(true), { if (it) waiting.complete(Unit) }) { passCount.incrementAndGet() }
            }
            waiting.await()
            download.cancel()
            download.join()
            assertTrue(download.isCancelled)
            assertEquals(0, passCount.get())
        }
    }

    @Test fun aFinishedPassIsNeverRepeatedWhenPlaybackStartsAtTheSameMoment() = runBlocking {
        withTimeout(10_000) {
            repeat(50) {
                val playing = MutableStateFlow(false)
                val passCount = AtomicInteger()
                val waiting = AtomicInteger()
                runYieldingToPlayback(playing, { waiting.incrementAndGet() }) {
                    passCount.incrementAndGet()
                    playing.value = true
                }
                assertEquals(1, passCount.get())
                assertEquals(0, waiting.get())
            }
        }
    }
}
