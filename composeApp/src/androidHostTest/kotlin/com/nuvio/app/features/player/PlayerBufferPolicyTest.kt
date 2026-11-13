package com.nuvio.app.features.player

import android.app.Application
import androidx.media3.exoplayer.DefaultLoadControl
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PlayerBufferPolicyTest {
    private val mib = 1024L * 1024L

    @Test
    fun targetBytesIsAThirdOfTheHeapOnSmallTvHeaps() {
        assertEquals((64 * mib).toInt(), playerBufferPolicy(192 * mib, isP2p = true, isLowRamDevice = true).targetBufferBytes)
        assertEquals((256 * mib / 3).toInt(), playerBufferPolicy(256 * mib, isP2p = true, isLowRamDevice = false).targetBufferBytes)
        assertEquals((128 * mib).toInt(), playerBufferPolicy(384 * mib, isP2p = false, isLowRamDevice = false).targetBufferBytes)
    }

    @Test
    fun targetBytesNeverExceedsTheLibraryDefaultBudget() {
        assertEquals(
            DefaultLoadControl.DEFAULT_MUXED_BUFFER_SIZE,
            playerBufferPolicy(512 * mib, isP2p = true, isLowRamDevice = false).targetBufferBytes,
        )
        assertEquals(
            DefaultLoadControl.DEFAULT_MUXED_BUFFER_SIZE,
            playerBufferPolicy(Long.MAX_VALUE, isP2p = false, isLowRamDevice = false).targetBufferBytes,
        )
    }

    @Test
    fun noBackBufferIsRetained() {
        val policy = playerBufferPolicy(256 * mib, isP2p = false, isLowRamDevice = false)
        assertEquals(0, policy.backBufferMs)
    }

    @Test
    fun p2pSourcesWaitLongerBeforeStartingAndResuming() {
        val p2p = playerBufferPolicy(256 * mib, isP2p = true, isLowRamDevice = false)
        assertEquals(5_000, p2p.bufferForPlaybackMs)
        assertEquals(10_000, p2p.bufferForPlaybackAfterRebufferMs)
    }

    @Test
    fun otherSourcesKeepTheLibraryStartThresholds() {
        val http = playerBufferPolicy(256 * mib, isP2p = false, isLowRamDevice = false)
        assertEquals(DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS, http.bufferForPlaybackMs)
        assertEquals(DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS, http.bufferForPlaybackAfterRebufferMs)
    }

    @Test
    fun bufferDurationsKeepTheExistingLowRamBranch() {
        val lowRam = playerBufferPolicy(192 * mib, isP2p = false, isLowRamDevice = true)
        val normal = playerBufferPolicy(512 * mib, isP2p = false, isLowRamDevice = false)
        assertEquals(DefaultLoadControl.DEFAULT_MIN_BUFFER_MS, lowRam.minBufferMs)
        assertEquals(70_000, lowRam.maxBufferMs)
        assertEquals(DefaultLoadControl.DEFAULT_MIN_BUFFER_MS, normal.minBufferMs)
        assertEquals(120_000, normal.maxBufferMs)
    }

    @Test
    fun everyCombinationSatisfiesTheLoadControlBuilderInvariants() {
        for (heap in listOf(192 * mib, 256 * mib, 512 * mib)) {
            for (isP2p in listOf(true, false)) {
                for (lowRam in listOf(true, false)) {
                    val policy = playerBufferPolicy(heap, isP2p, lowRam)
                    assertTrue(policy.bufferForPlaybackMs <= policy.minBufferMs)
                    assertTrue(policy.bufferForPlaybackAfterRebufferMs <= policy.minBufferMs)
                    assertTrue(policy.minBufferMs <= policy.maxBufferMs)
                    assertTrue(policy.targetBufferBytes > 0)
                    // Builder.build() throws if any invariant is violated.
                    policy.toLoadControl()
                }
            }
        }
    }
}
