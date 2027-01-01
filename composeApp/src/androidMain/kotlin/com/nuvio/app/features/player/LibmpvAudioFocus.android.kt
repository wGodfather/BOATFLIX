package com.nuvio.app.features.player

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import androidx.core.content.ContextCompat

/**
 * Calls, other apps with sound and unplugged headphones for libmpv, which knows none of them (ExoPlayer brings its own).
 * Used on the main thread only.
 */
internal class LibmpvAudioFocus(
    context: Context,
    /** Silence the player. [forGood]: the viewer has to start it again. */
    private val onPause: (forGood: Boolean) -> Unit,
    private val onResume: () -> Unit,
) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val focusListener = AudioManager.OnAudioFocusChangeListener(::onFocusChange)
    private var playing = false
    private var interrupted = false

    private val headphonesUnplugged = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (!playing) return
            pause()
            onPause(true)
        }
    }

    /** Playback was asked for. False while the sound belongs to somebody who does not give it up, such as a call. */
    fun play(): Boolean {
        interrupted = false
        if (playing) return true
        @Suppress("DEPRECATION") // One call for every Android version; the newer one does the same.
        val granted = audioManager?.requestAudioFocus(
            focusListener,
            AudioManager.STREAM_MUSIC,
            AudioManager.AUDIOFOCUS_GAIN,
        ) != AudioManager.AUDIOFOCUS_REQUEST_FAILED
        if (!granted) return false
        playing = true
        ContextCompat.registerReceiver(
            appContext,
            headphonesUnplugged,
            IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        return true
    }

    /** Playback was stopped on purpose: nothing may start it again but the viewer. */
    fun pause() {
        interrupted = false
        if (!playing) return
        playing = false
        runCatching { appContext.unregisterReceiver(headphonesUnplugged) }
        @Suppress("DEPRECATION")
        audioManager?.abandonAudioFocus(focusListener)
    }

    private fun onFocusChange(change: Int) {
        if (!playing) return
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                pause()
                onPause(true)
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                interrupted = true
                onPause(false)
            }
            AudioManager.AUDIOFOCUS_GAIN -> if (interrupted) {
                interrupted = false
                onResume()
            }
        }
    }
}
