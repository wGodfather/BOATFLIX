package com.nuvio.app.core.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CompletableDeferred
import nuvio.composeapp.generated.resources.Res
import org.junit.Rule
import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicInteger
import javax.sound.sampled.AudioSystem
import kotlin.test.*

class IntroSoundLifecycleTest {
    @get:Rule val compose = createComposeRule()

    private class FakeSound(private val fail: Boolean = false) : IntroSoundPlayer {
        val prepares = AtomicInteger()
        val starts = AtomicInteger()
        val closes = AtomicInteger()
        override suspend fun prepare(wav: ByteArray) {
            assertTrue(wav.size > 1000)
            prepares.incrementAndGet()
            if (fail) error("Unavailable fixture sound device")
        }
        override fun start(offsetMillis: Long) { starts.incrementAndGet() }
        override fun close() { closes.incrementAndGet() }
    }

    @Test fun suppliedSoundIsBundledAsDecodablePcmWithItsOriginalDuration() = runBlocking {
        val bytes = Res.readBytes("files/boatflix_intro.wav")
        AudioSystem.getAudioInputStream(ByteArrayInputStream(bytes)).use { audio ->
            assertEquals(2, audio.format.channels)
            assertEquals(16, audio.format.sampleSizeInBits)
            assertEquals(44100f, audio.format.sampleRate)
            assertTrue(audio.frameLength / audio.format.frameRate in 2.79f..2.83f)
        }
    }

    @Test fun skipStopsTheSoundAndRemovesTheIntroOnce() {
        val sound = FakeSound()
        val finished = mutableStateOf(false)
        val finishes = AtomicInteger()
        compose.mainClock.autoAdvance = false
        compose.setContent { CompositionLocalProvider(LocalIntroSoundPlayer provides sound) {
            if (!finished.value) BoatflixIntro({ finishes.incrementAndGet(); finished.value = true })
        } }
        compose.waitUntil(5000) { sound.starts.get() == 1 }
        compose.onNodeWithTag("boatflix_intro").performClick()
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithTag("boatflix_intro").assertDoesNotExist()
        assertEquals(1, finishes.get())
        assertTrue(sound.closes.get() >= 1)
    }

    @Test fun unavailableAudioNeverPreventsTheMainScreenTransition() {
        val sound = FakeSound(fail = true)
        val finished = mutableStateOf(false)
        compose.mainClock.autoAdvance = false
        compose.setContent { CompositionLocalProvider(LocalIntroSoundPlayer provides sound) {
            if (!finished.value) BoatflixIntro({ finished.value = true })
        } }
        compose.waitUntil(5000) { sound.prepares.get() == 1 }
        compose.mainClock.advanceTimeBy(BoatflixIntroTiming.TotalMillis + 100L)
        compose.onNodeWithTag("boatflix_intro").assertDoesNotExist()
        assertEquals(0, sound.starts.get())
        assertTrue(sound.closes.get() >= 1)
    }

    @Test fun aClosedDesktopPlayerNeverStartsALateLoad() = runBlocking {
        val sound = DesktopIntroSoundPlayer()
        sound.close()
        sound.prepare(byteArrayOf()) // Must return before touching any sound device.
        sound.start(0) // Nothing prepared: must do nothing.
    }

    /** A sound whose preparation the test releases by hand, recording where playback would start. */
    private class GatedSound : IntroSoundPlayer {
        val ready = CompletableDeferred<Unit>()
        val entered = AtomicInteger()
        val prepared = AtomicInteger()
        val startOffsets = java.util.concurrent.CopyOnWriteArrayList<Long>()
        val closes = AtomicInteger()
        override suspend fun prepare(wav: ByteArray) {
            entered.incrementAndGet()
            ready.await()
            prepared.incrementAndGet()
        }
        override fun start(offsetMillis: Long) { startOffsets += offsetMillis }
        override fun close() { closes.incrementAndGet() }
    }

    @Test fun aSlowSoundDeviceNeverDelaysTheAnimation() {
        val sound = GatedSound()
        val finished = mutableStateOf(false)
        compose.mainClock.autoAdvance = false
        compose.setContent { CompositionLocalProvider(LocalIntroSoundPlayer provides sound) {
            if (!finished.value) BoatflixIntro({ finished.value = true })
        } }
        compose.waitUntil(5000) { sound.entered.get() == 1 }
        // The device never becomes ready, and the intro still ends on time.
        compose.mainClock.advanceTimeBy(BoatflixIntroTiming.TotalMillis + 100L)
        compose.onNodeWithTag("boatflix_intro").assertDoesNotExist()
        assertTrue(sound.startOffsets.isEmpty())
        assertTrue(sound.closes.get() >= 1)
    }

    @Test fun aSoundReadySoonJoinsInStepWithTheAnimation() {
        val sound = GatedSound()
        val finished = mutableStateOf(false)
        compose.mainClock.autoAdvance = false
        compose.setContent { CompositionLocalProvider(LocalIntroSoundPlayer provides sound) {
            if (!finished.value) BoatflixIntro({ finished.value = true })
        } }
        compose.waitUntil(5000) { sound.entered.get() == 1 }
        compose.mainClock.advanceTimeBy(200)
        sound.ready.complete(Unit)
        compose.waitUntil(5000) { sound.startOffsets.isNotEmpty() }
        val offset = sound.startOffsets.single()
        // Started where the animation is, so sound and picture end together.
        assertTrue(offset in 150L..BoatflixIntroTiming.SoundStartBudgetMillis, "offset $offset")
        assertEquals(0, sound.closes.get())
        compose.mainClock.advanceTimeBy(BoatflixIntroTiming.TotalMillis)
        compose.onNodeWithTag("boatflix_intro").assertDoesNotExist()
        assertTrue(sound.closes.get() >= 1)
    }

    @Test fun aSoundReadyLateIsSkippedInsteadOfCutOff() {
        val sound = GatedSound()
        val finished = mutableStateOf(false)
        compose.mainClock.autoAdvance = false
        compose.setContent { CompositionLocalProvider(LocalIntroSoundPlayer provides sound) {
            if (!finished.value) BoatflixIntro({ finished.value = true })
        } }
        compose.waitUntil(5000) { sound.entered.get() == 1 }
        compose.mainClock.advanceTimeBy(BoatflixIntroTiming.SoundStartBudgetMillis + 300L)
        sound.ready.complete(Unit)
        compose.waitUntil(5000) { sound.closes.get() >= 1 }
        assertTrue(sound.startOffsets.isEmpty())
        compose.onNodeWithTag("boatflix_intro").assertExists()
    }
}
