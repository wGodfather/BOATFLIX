package com.nuvio.app.core.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
internal actual fun rememberPlatformIntroSoundPlayer(): IntroSoundPlayer {
    val context = LocalContext.current.applicationContext
    return remember(context) { AndroidIntroSoundPlayer(context) }
}

private class AndroidIntroSoundPlayer(private val context: Context) : IntroSoundPlayer {
    private val lock = Any()
    private var closed = false
    private var player: MediaPlayer? = null

    override suspend fun prepare(wav: ByteArray) {
        withContext(Dispatchers.IO) {
            if (synchronized(lock) { closed }) return@withContext
            val file = File.createTempFile("boatflix-intro-", ".wav", context.cacheDir)
            val prepared = MediaPlayer()
            try {
                file.writeBytes(wav)
                prepared.setAudioAttributes(AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                prepared.setDataSource(file.absolutePath)
                prepared.prepare()
                synchronized(lock) {
                    if (closed) prepared.release() else {
                        player?.release()
                        player = prepared
                    }
                }
            } catch (error: Throwable) {
                prepared.release()
                throw error
            } finally {
                file.delete()
            }
        }
    }

    override fun start(offsetMillis: Long) = synchronized(lock) {
        val prepared = player ?: return@synchronized
        if (closed) return@synchronized
        if (offsetMillis > 0) prepared.seekTo(offsetMillis.toInt())
        prepared.start()
    }

    override fun close() = synchronized(lock) {
        closed = true
        player?.release()
        player = null
    }
}
