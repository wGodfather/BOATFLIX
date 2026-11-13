package com.nuvio.app.features.player.desktop

/**
 * Decides when a P2P (TorrServer) stream is held paused so mpv can buffer ahead.
 *
 * mpv resumes after about one second of cache, which on a warming swarm gives a loop of 1-3 s of
 * playback and a new stall. Instead, a stall (and the initial start, and a seek) holds playback until
 * [targetMs] is buffered ahead. mpv's demuxer keeps reading while paused, which is what fills it.
 * The target starts at 10 s, doubles (capped at 30 s, well inside mpv's 512 MiB forward cache) when a
 * stall follows the previous release within a minute, and returns to 10 s after two quiet minutes.
 * A hold also ends when the buffer reaches the end of the file or stops growing for 10 s, so it can
 * never wait for data that will not come. Pure logic: the caller pauses and resumes the player.
 */
internal class P2pBufferingHold {
    enum class Action(val releases: Boolean) {
        None(false),
        Hold(false),
        ReleaseAtTarget(true),
        ReleaseAtEnd(true),
        ReleaseNoGrowth(true),
        ReleaseByUser(true),
    }

    var isHolding: Boolean = false
        private set
    var targetMs: Long = INITIAL_TARGET_MS
        private set

    private var armed = true
    private var seekPending = false
    private var holdIsForSeek = false
    private var lastReleaseAtMs: Long? = null
    private var bestAheadMs = 0L
    private var lastGrowthAtMs = 0L

    /** Called on every player poll. [stalled] is mpv's loading signal; [userPaused] the user's intent. */
    fun update(
        nowMs: Long,
        positionMs: Long,
        bufferedPositionMs: Long,
        durationMs: Long,
        stalled: Boolean,
        userPaused: Boolean,
    ): Action {
        val aheadMs = (bufferedPositionMs - positionMs).coerceAtLeast(0L)
        if (!isHolding) {
            if (!stalled) {
                // Playing again: the next stall is a new one.
                armed = true
                seekPending = false
                return Action.None
            }
            if (userPaused || !armed) return Action.None
            startHold(nowMs, aheadMs)
            return Action.Hold
        }
        if (userPaused) {
            onUserPause()
            return Action.None
        }
        if (durationMs > 0L && bufferedPositionMs >= durationMs - END_TOLERANCE_MS) {
            return release(nowMs, Action.ReleaseAtEnd)
        }
        if (aheadMs >= targetMs) return release(nowMs, Action.ReleaseAtTarget)
        // Opening the file is not "not growing": the clock starts once the duration is known.
        if (durationMs <= 0L || aheadMs > bestAheadMs) {
            bestAheadMs = maxOf(bestAheadMs, aheadMs)
            lastGrowthAtMs = nowMs
        } else if (nowMs - lastGrowthAtMs >= NO_GROWTH_TIMEOUT_MS) {
            return release(nowMs, Action.ReleaseNoGrowth)
        }
        return Action.None
    }

    /** The user explicitly pressed play: a running hold ends now and this stall is left to mpv. */
    fun onUserPlay(nowMs: Long): Action =
        if (isHolding) release(nowMs, Action.ReleaseByUser) else Action.None

    /** The user paused: a running hold ends and the player stays paused. A later play leaves this stall to mpv. */
    fun onUserPause() {
        if (!isHolding) return
        isHolding = false
        armed = false
    }

    /** A seek holds again if it has to wait for data, without escalating the target. */
    fun onSeek() {
        if (isHolding) {
            // Buffered-ahead is measured again from the new position.
            bestAheadMs = -1L
        } else {
            armed = true
            seekPending = true
        }
    }

    fun reset() {
        isHolding = false
        targetMs = INITIAL_TARGET_MS
        armed = true
        seekPending = false
        lastReleaseAtMs = null
    }

    private fun startHold(nowMs: Long, aheadMs: Long) {
        val sinceRelease = lastReleaseAtMs?.let { nowMs - it }
        targetMs = when {
            sinceRelease == null -> targetMs
            sinceRelease >= QUIET_RESET_MS -> INITIAL_TARGET_MS
            !seekPending && sinceRelease < ESCALATION_WINDOW_MS -> (targetMs * 2).coerceAtMost(MAX_TARGET_MS)
            else -> targetMs
        }
        isHolding = true
        holdIsForSeek = seekPending
        seekPending = false
        bestAheadMs = aheadMs
        lastGrowthAtMs = nowMs
    }

    private fun release(nowMs: Long, action: Action): Action {
        isHolding = false
        armed = false
        // A seek is the user's doing, not the swarm's: its hold does not count towards escalation.
        if (!holdIsForSeek) lastReleaseAtMs = nowMs
        return action
    }

    private companion object {
        const val INITIAL_TARGET_MS = 10_000L
        const val MAX_TARGET_MS = 30_000L
        const val ESCALATION_WINDOW_MS = 60_000L
        const val QUIET_RESET_MS = 120_000L
        const val NO_GROWTH_TIMEOUT_MS = 10_000L
        const val END_TOLERANCE_MS = 1_000L
    }
}
