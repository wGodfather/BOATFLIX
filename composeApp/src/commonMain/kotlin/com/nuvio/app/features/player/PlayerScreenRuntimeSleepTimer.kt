package com.nuvio.app.features.player

import com.nuvio.app.features.tracking.TrackingScrobbleAction
import com.nuvio.app.features.watchprogress.WatchProgressClock
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val PlayerSleepTimerTickMs = 1_000L

/** Sleep timer button: moves to the next option and counts it from now. Runs in the player's scope. */
internal fun PlayerScreenRuntime.cycleSleepTimer() {
    val now = WatchProgressClock.nowEpochMs()
    sleepTimer = sleepTimer.next(now)
    sleepTimerRemainingMs = sleepTimer.remainingMs(now)
    if (sleepTimer.blocksAutomaticNextEpisode && nextEpisodeAutoPlayAutomatic) cancelNextEpisodeAutoPlay()
    sleepTimerJob?.cancel()
    sleepTimerJob = if (sleepTimer.isActive) scope.launch { runSleepTimer() } else null
    controlsVisible = true
}

private suspend fun PlayerScreenRuntime.runSleepTimer() {
    while (true) {
        delay(PlayerSleepTimerTickMs)
        val now = WatchProgressClock.nowEpochMs()
        sleepTimerRemainingMs = sleepTimer.remainingMs(now)
        if (sleepTimer.isExpired(now, playbackEnded = playbackSnapshot.isEnded)) {
            onSleepTimerExpired()
            return
        }
    }
}

private fun PlayerScreenRuntime.onSleepTimerExpired() {
    sleepTimer = PlayerSleepTimer()
    sleepTimerRemainingMs = null
    sleepTimerJob = null
    cancelNextEpisodeAutoPlay()
    shouldPlay = false
    playerController?.pause()
    // An ended item already saved its progress (and sent its stop scrobble) when it ended.
    if (!playbackSnapshot.isEnded) flushWatchProgress(TrackingScrobbleAction.PAUSE)
    controlsVisible = !playerControlsLocked
}
