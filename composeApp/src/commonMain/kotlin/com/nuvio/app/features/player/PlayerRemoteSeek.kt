package com.nuvio.app.features.player

import androidx.compose.ui.input.key.Key
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Seek step for one remote seek key event: 10 s per press, growing while the key is held down.
 * A held key repeats about 20 times a second, so the thresholds are roughly 1 s and 3 s of holding;
 * larger steps at that rate would cross a film in a few seconds and be impossible to stop on a scene.
 */
internal fun remoteSeekStepMs(repeatCount: Int): Long = when {
    repeatCount >= 60 -> 30_000L
    repeatCount >= 20 -> 20_000L
    else -> 10_000L
}

/**
 * Counts the auto-repeat KeyDown events of a held key. Compose common key events carry no repeat count,
 * so consecutive KeyDowns of the same key without a KeyUp in between are counted here.
 */
internal class HeldKeyRepeatCounter<K : Any> {
    private var heldKey: K? = null

    /** Repeat count of the latest KeyDown: 0 for a fresh press, 1+ while the key is held. */
    var repeatCount: Int = 0
        private set

    fun onKeyDown(key: K): Int {
        if (key == heldKey) {
            repeatCount += 1
        } else {
            heldKey = key
            repeatCount = 0
        }
        return repeatCount
    }

    fun onKeyUp(key: K) {
        if (key != heldKey) return
        heldKey = null
        repeatCount = 0
    }
}

/** The presses belong together until none came for this long; then the player gets one seek. */
internal const val RemoteSeekCommitDelayMs = 450L

/** For this long after the seek the next press continues from its target: the player may still report the old position. */
internal const val RemoteSeekSettleMs = 1_000L

/** Holding Right stops this far before the end, so that it cannot finish the film. */
internal const val RemoteSeekEndMarginMs = 5_000L

/** A seek aimed with the remote: [targetMs] is shown at once and [sent] to the player when the presses stop. */
internal data class RemoteSeek(val fromMs: Long, val targetMs: Long, val sent: Boolean = false)

internal fun remoteSeekTargetMs(fromMs: Long, offsetMs: Long, durationMs: Long): Long {
    val from = fromMs.coerceAtLeast(0L)
    return (from + offsetMs).coerceIn(0L, maxOf(durationMs - RemoteSeekEndMarginMs, from))
}

/** A tenth of the video, but never the 90 % that count as watched: a slip of the finger must not finish the film. */
internal fun remoteSeekTenthTargetMs(tenth: Int, durationMs: Long): Long =
    minOf(durationMs / 10L * tenth.coerceIn(0, 9), durationMs / 100L * 89L)

/** 0 to 9 for a number key, which stands for that tenth of the video. */
internal fun remoteSeekTenth(key: Key): Int? = when (key) {
    Key.Zero, Key.NumPad0 -> 0
    Key.One, Key.NumPad1 -> 1
    Key.Two, Key.NumPad2 -> 2
    Key.Three, Key.NumPad3 -> 3
    Key.Four, Key.NumPad4 -> 4
    Key.Five, Key.NumPad5 -> 5
    Key.Six, Key.NumPad6 -> 6
    Key.Seven, Key.NumPad7 -> 7
    Key.Eight, Key.NumPad8 -> 8
    Key.Nine, Key.NumPad9 -> 9
    else -> null
}

/** One Left/Right or FF/RW key event. The controls stay as they are; the seek feedback shows where it leads. */
internal fun PlayerScreenRuntime.remoteSeekBy(offsetMs: Long) {
    if (!canAimRemoteSeek) return
    val durationMs = playbackSnapshot.durationMs
    if (durationMs <= 0L) {
        // A live stream has no length to aim in: every key event moves by its step.
        val wasVisible = controlsVisible
        seekBy(offsetMs)
        controlsVisible = wasVisible
        return
    }
    val fromMs = remoteSeek?.targetMs ?: scrubbingPositionMs ?: playbackSnapshot.positionMs
    aimRemoteSeek(remoteSeekTargetMs(fromMs, offsetMs, durationMs), fromMs)
}

internal fun PlayerScreenRuntime.remoteSeekToTenth(tenth: Int) {
    if (!canAimRemoteSeek) return
    val durationMs = playbackSnapshot.durationMs.takeIf { it > 0L } ?: return
    val fromMs = remoteSeek?.targetMs ?: scrubbingPositionMs ?: playbackSnapshot.positionMs
    aimRemoteSeek(remoteSeekTenthTargetMs(tenth, durationMs), fromMs)
}

/** Drops a seek that was not sent yet. Returns whether there was one. */
internal fun PlayerScreenRuntime.cancelRemoteSeek(): Boolean {
    val pending = remoteSeek?.sent == false
    remoteSeekJob?.cancel()
    remoteSeekJob = null
    remoteSeek = null
    if (pending) {
        isScrubbingTimeline = false
        scrubbingPositionMs = null
        liveGestureFeedback = null
    }
    return pending
}

private val PlayerScreenRuntime.canAimRemoteSeek: Boolean
    get() = playerController != null && errorMessage == null && initialLoadCompleted

private fun PlayerScreenRuntime.aimRemoteSeek(targetMs: Long, fromMs: Long) {
    val pending = remoteSeek?.takeIf { !it.sent }
    val seek = RemoteSeek(fromMs = pending?.fromMs ?: fromMs, targetMs = targetMs)
    remoteSeek = seek
    isScrubbingTimeline = true
    scrubbingPositionMs = targetMs
    showHorizontalSeekPreview(seek.targetMs, seek.fromMs)
    // Only the timer ends the scrubbing: focus changes and lost key releases cannot leave it open.
    remoteSeekJob?.cancel()
    remoteSeekJob = scope.launch {
        delay(RemoteSeekCommitDelayMs)
        sendRemoteSeek(seek)
        delay(RemoteSeekSettleMs)
        remoteSeek = null
    }
}

private fun PlayerScreenRuntime.sendRemoteSeek(seek: RemoteSeek) {
    remoteSeek = seek.copy(sent = true)
    liveGestureFeedback?.let { feedback -> showGestureFeedback(feedback) }
    liveGestureFeedback = null
    if (seek.targetMs == seek.fromMs) {
        // Back where it started: nothing to seek, and the video has played on meanwhile.
        remoteSeek = null
        isScrubbingTimeline = false
        scrubbingPositionMs = null
        return
    }
    finishTimelineScrub(seek.targetMs)
    playerController?.seekTo(seek.targetMs)
    scheduleProgressSyncAfterSeek()
}
