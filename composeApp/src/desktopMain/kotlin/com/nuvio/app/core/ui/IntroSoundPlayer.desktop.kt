package com.nuvio.app.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import nuvio.composeapp.generated.resources.Res
import java.io.ByteArrayInputStream
import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.AtomicBoolean
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.Clip
import kotlin.concurrent.thread

@Composable
internal actual fun rememberPlatformIntroSoundPlayer(): IntroSoundPlayer = remember { DesktopIntroSoundPlayer() }

/**
 * Opening the Java Sound device the first time takes from a few hundred milliseconds to seconds
 * (DirectSound on Windows, ALSA/PulseAudio on Linux, Core Audio on macOS). [start] does it on a
 * background thread before the window exists, so the sound is usually ready when the intro begins.
 */
internal object DesktopIntroSoundPreload {
    private val started = AtomicBoolean(false)
    private val taken = AtomicBoolean(false)
    private val clip = CompletableFuture<Clip?>()
    private const val UNCLAIMED_CLIP_TIMEOUT_MS = 15_000L

    fun start() {
        if (!started.compareAndSet(false, true)) return
        thread(isDaemon = true, name = "boatflix-intro-sound") {
            clip.complete(runCatching { openIntroClip(runBlocking { Res.readBytes(IntroSoundResource) }) }.getOrNull())
            // A start without the intro (deep link, restored route) never takes the clip: do not hold the device.
            runCatching { Thread.sleep(UNCLAIMED_CLIP_TIMEOUT_MS) }
            release()
        }
    }

    /**
     * The preloaded clip, handed out once; waits for the preload to finish. Null when nothing was
     * preloaded or it was already taken; throws when preloading found no usable sound device.
     */
    fun take(): Clip? {
        if (!started.get() || !taken.compareAndSet(false, true)) return null
        return clip.join() ?: throw IllegalStateException("Intro sound device unavailable")
    }

    /** Closes a preloaded clip nobody took (intro skipped early), so it does not hold the device. */
    fun release() {
        if (!started.get() || !taken.compareAndSet(false, true)) return
        clip.thenAccept { open -> if (open != null) closeInBackground(open) }
    }
}

private fun openIntroClip(wav: ByteArray): Clip {
    val prepared = AudioSystem.getClip()
    try {
        AudioSystem.getAudioInputStream(ByteArrayInputStream(wav)).use { prepared.open(it) }
    } catch (error: Throwable) {
        prepared.close()
        throw error
    }
    return prepared
}

internal class DesktopIntroSoundPlayer : IntroSoundPlayer {
    private val lock = Any()
    private var closed = false
    private var clip: Clip? = null

    override suspend fun prepare(wav: ByteArray) {
        withContext(Dispatchers.IO) {
            if (synchronized(lock) { closed }) return@withContext
            val prepared = DesktopIntroSoundPreload.take() ?: openIntroClip(wav)
            val stale = synchronized(lock) {
                if (closed) prepared else {
                    val previous = clip
                    clip = prepared
                    previous
                }
            }
            if (stale != null) closeInBackground(stale)
        }
    }

    override fun start(offsetMillis: Long) = synchronized(lock) {
        val prepared = clip ?: return@synchronized
        if (closed) return@synchronized
        if (offsetMillis > 0) prepared.setMicrosecondPosition(offsetMillis * 1000)
        prepared.start()
    }

    override fun close() {
        val open = synchronized(lock) {
            closed = true
            clip.also { clip = null }
        }
        // Closing a line can block for a while on some audio stacks; keep it off the UI thread
        // so the end of the intro does not stall the first app frame.
        if (open != null) closeInBackground(open)
        DesktopIntroSoundPreload.release()
    }
}

private fun closeInBackground(clip: Clip) {
    thread(isDaemon = true, name = "boatflix-intro-sound-close") {
        runCatching { clip.stop(); clip.close() }
    }
}
