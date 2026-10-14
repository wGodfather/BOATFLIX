package com.nuvio.app.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.AVFAudio.AVAudioPlayer
import platform.Foundation.NSData
import platform.Foundation.create

@Composable
internal actual fun rememberPlatformIntroSoundPlayer(): IntroSoundPlayer = remember { IosIntroSoundPlayer() }

@OptIn(ExperimentalForeignApi::class)
private class IosIntroSoundPlayer : IntroSoundPlayer {
    private var closed = false
    private var player: AVAudioPlayer? = null

    override suspend fun play(wav: ByteArray) {
        if (closed || wav.isEmpty()) return
        val data = wav.usePinned { NSData.create(bytes = it.addressOf(0), length = wav.size.toULong()) }
        val prepared = AVAudioPlayer(data = data, error = null)
        if (closed) return
        player = prepared
        prepared.prepareToPlay()
        prepared.play()
    }

    override fun close() {
        closed = true
        player?.stop()
        player = null
    }
}
