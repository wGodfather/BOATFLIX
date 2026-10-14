package com.nuvio.app.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.Clip

@Composable
internal actual fun rememberPlatformIntroSoundPlayer(): IntroSoundPlayer = remember { DesktopIntroSoundPlayer() }

internal class DesktopIntroSoundPlayer : IntroSoundPlayer {
    private val lock = Any()
    private var closed = false
    private var clip: Clip? = null

    override suspend fun play(wav: ByteArray) = withContext(Dispatchers.IO) {
        if (synchronized(lock) { closed }) return@withContext
        val prepared = AudioSystem.getClip()
        try {
            AudioSystem.getAudioInputStream(ByteArrayInputStream(wav)).use { prepared.open(it) }
            synchronized(lock) {
                if (closed) prepared.close() else {
                    clip?.close()
                    clip = prepared
                    prepared.start()
                }
            }
        } catch (error: Throwable) {
            prepared.close()
            throw error
        }
    }

    override fun close() = synchronized(lock) {
        closed = true
        clip?.stop()
        clip?.close()
        clip = null
    }
}
