package com.nuvio.app.features.player

import kotlin.math.abs

/**
 * Notices a video that this device decodes too slowly. libmpv reports no error for it: the picture stutters and falls
 * behind the sound. Fed once a second; [tick] is true once, when most of the last [windowSeconds] seconds were slow.
 */
internal class SlowVideoMonitor(private val windowSeconds: Int = 10) {
    private val recent = ArrayDeque<Boolean>()
    private var lastDropped: Int? = null
    private var reported = false

    /**
     * [droppedFrames] counts from the start of the video, [behindSoundSeconds] is the distance between picture and sound.
     * [steady] is false while paused, buffering, seeking or playing faster than normal: such seconds say nothing.
     */
    fun tick(steady: Boolean, droppedFrames: Int?, framesPerSecond: Double?, behindSoundSeconds: Double?): Boolean {
        val dropped = droppedFrames?.let { total -> lastDropped?.let { (total - it).coerceAtLeast(0) } } ?: 0
        lastDropped = droppedFrames
        if (reported) return false
        if (!steady) {
            recent.clear()
            return false
        }
        val fps = framesPerSecond?.takeIf { it.isFinite() && it > 1.0 } ?: 24.0
        val behind = behindSoundSeconds?.takeIf(Double::isFinite) ?: 0.0
        recent += dropped > fps / 4 || abs(behind) > 1.0
        if (recent.size > windowSeconds) recent.removeFirst()
        reported = recent.size == windowSeconds && recent.count { it } > windowSeconds * 3 / 4
        return reported
    }
}
