package com.nuvio.app.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import platform.AVFAudio.AVAudioPlayer
import platform.Foundation.NSData
import platform.Foundation.create

@Composable
internal actual fun rememberPlatformIntroSoundPlayer(): IntroSoundPlayer = remember { IosIntroSoundPlayer() }

// prepare(), start() and close() are called from the UI thread; only decoding moves away from it.
@OptIn(ExperimentalForeignApi::class)
private class IosIntroSoundPlayer : IntroSoundPlayer {
    private var closed = false
    private var player: AVAudioPlayer? = null

    override suspend fun prepare(wav: ByteArray) {
        if (closed || wav.isEmpty()) return
        val prepared = withContext(Dispatchers.Default) {
            val data = wav.usePinned { NSData.create(bytes = it.addressOf(0), length = wav.size.toULong()) }
            AVAudioPlayer(data = data, error = null).also { it.prepareToPlay() }
        }
        if (closed) return
        player = prepared
    }

    override fun start(offsetMillis: Long) {
        val prepared = player ?: return
        if (closed) return
        if (offsetMillis > 0) prepared.currentTime = offsetMillis / 1000.0
        prepared.play()
    }

    override fun close() {
        closed = true
        player?.stop()
        player = null
    }
}
