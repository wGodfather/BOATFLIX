package com.nuvio.app.features.player

import android.app.Application
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Looper
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LibmpvAudioFocusTest {
    private val context = RuntimeEnvironment.getApplication()
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val events = mutableListOf<String>()
    private val focus = LibmpvAudioFocus(
        context = context,
        onPause = { forGood -> events += if (forGood) "stopped" else "interrupted" },
        onResume = { events += "resumed" },
    )

    private fun focusChanges(change: Int) =
        shadowOf(audioManager).lastAudioFocusRequest.listener.onAudioFocusChange(change)

    @Test
    fun aCallInterruptsAndTheFilmContinuesAfterIt() {
        assertTrue(focus.play())
        focusChanges(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        focusChanges(AudioManager.AUDIOFOCUS_GAIN)
        assertEquals(listOf("interrupted", "resumed"), events)
    }

    @Test
    fun aFilmPausedDuringTheCallStaysPaused() {
        focus.play()
        focusChanges(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        focus.pause()
        focusChanges(AudioManager.AUDIOFOCUS_GAIN)
        assertEquals(listOf("interrupted"), events)
    }

    @Test
    fun anotherPlayerStopsTheFilm() {
        focus.play()
        focusChanges(AudioManager.AUDIOFOCUS_LOSS)
        focusChanges(AudioManager.AUDIOFOCUS_GAIN)
        assertEquals(listOf("stopped"), events)
    }

    @Test
    fun theFilmDoesNotStartDuringACall() {
        shadowOf(audioManager).setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        assertFalse(focus.play())
    }

    @Test
    fun unpluggedHeadphonesPauseOnlyAPlayingFilm() {
        focus.play()
        unplugHeadphones()
        unplugHeadphones()
        assertEquals(listOf("stopped"), events)
    }

    private fun unplugHeadphones() {
        context.sendBroadcast(Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        shadowOf(Looper.getMainLooper()).idle()
    }
}
