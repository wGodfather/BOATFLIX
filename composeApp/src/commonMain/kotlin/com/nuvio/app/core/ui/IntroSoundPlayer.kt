package com.nuvio.app.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf

internal const val IntroSoundResource = "files/boatflix_intro.wav"

/**
 * The intro sound in two steps, so the animation never waits for the sound device:
 * [prepare] opens the device and decodes away from the UI thread, [start] only begins playback.
 */
internal interface IntroSoundPlayer {
    /** Opens the sound device and decodes [wav]; must not block the calling (UI) thread. */
    suspend fun prepare(wav: ByteArray)

    /** Starts the prepared sound [offsetMillis] into it, in step with the animation. */
    fun start(offsetMillis: Long)

    fun close()
}

internal val LocalIntroSoundPlayer = staticCompositionLocalOf<IntroSoundPlayer?> { null }

@Composable
internal expect fun rememberPlatformIntroSoundPlayer(): IntroSoundPlayer
