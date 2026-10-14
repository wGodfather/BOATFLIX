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
        val starts = AtomicInteger()
        val closes = AtomicInteger()
        override suspend fun play(wav: ByteArray) {
            assertTrue(wav.size > 1000)
            starts.incrementAndGet()
            if (fail) error("Unavailable fixture sound device")
        }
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
        compose.waitUntil(5000) { sound.starts.get() == 1 }
        compose.mainClock.advanceTimeBy(BoatflixIntroDurationMillis + 500L)
        compose.onNodeWithTag("boatflix_intro").assertDoesNotExist()
        assertTrue(sound.closes.get() >= 1)
    }

    @Test fun aClosedDesktopPlayerNeverStartsALateLoad() = runBlocking {
        val sound = DesktopIntroSoundPlayer()
        sound.close()
        sound.play(byteArrayOf()) // Must return before touching any sound device.
    }

    @Test fun delayedAudioPreparationDoesNotConsumeThePlaybackDuration() {
        val ready = CompletableDeferred<Unit>()
        val entered = AtomicInteger()
        val started = AtomicInteger()
        val closes = AtomicInteger()
        val sound = object : IntroSoundPlayer {
            override suspend fun play(wav: ByteArray) {
                entered.incrementAndGet()
                ready.await()
                started.incrementAndGet()
            }
            override fun close() { closes.incrementAndGet() }
        }
        val finished = mutableStateOf(false)
        compose.mainClock.autoAdvance = false
        compose.setContent { CompositionLocalProvider(LocalIntroSoundPlayer provides sound) {
            if (!finished.value) BoatflixIntro({ finished.value = true })
        } }
        compose.waitUntil(5000) { entered.get() == 1 }
        compose.mainClock.advanceTimeBy(400)
        assertEquals(0, started.get())
        ready.complete(Unit)
        compose.waitUntil(5000) { started.get() == 1 }
        compose.mainClock.advanceTimeBy(2600)
        compose.onNodeWithTag("boatflix_intro").assertExists()
        assertEquals(0, closes.get(), "Preparation must not shorten the full sound")
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithTag("boatflix_intro").assertDoesNotExist()
        assertTrue(closes.get() >= 1)
    }
}
