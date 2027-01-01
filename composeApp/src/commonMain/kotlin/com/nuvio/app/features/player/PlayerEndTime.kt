package com.nuvio.app.features.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.nuvio.app.core.format.formatLocalTime
import com.nuvio.app.features.watchprogress.WatchProgressClock
import kotlinx.coroutines.delay
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.v151_player_ends_at
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs

private const val PlayerEndTimeRefreshMs = 10_000L

/** Position reports and the clock are never read at the same instant; smaller changes than this are that noise. */
private const val PlayerEndTimeToleranceMs = 3_000L

/** When the video will be over if it keeps playing at [speed]; null without a known length or after its end. */
internal fun playbackEndEpochMs(nowEpochMs: Long, positionMs: Long, durationMs: Long, speed: Float): Long? {
    if (durationMs <= 0L || positionMs >= durationMs) return null
    val rate = speed.takeIf { it.isFinite() && it > 0f } ?: 1f
    return nowEpochMs + ((durationMs - positionMs.coerceAtLeast(0L)) / rate.toDouble()).toLong()
}

/** Keeps [shownEpochMs] while [currentEpochMs] only wobbles around it, so that the minute does not flicker. */
internal fun steadyEndEpochMs(shownEpochMs: Long, currentEpochMs: Long): Long =
    if (abs(currentEpochMs - shownEpochMs) < PlayerEndTimeToleranceMs) shownEpochMs else currentEpochMs

/** "Ends at 23:41" for the rest of the video at its current speed; null while that is not known. */
@Composable
internal fun playbackEndLabel(snapshot: PlayerPlaybackSnapshot, positionMs: Long): String? {
    // A paused video reports nothing new, but its end moves on with the clock.
    var refresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(PlayerEndTimeRefreshMs)
            refresh += 1
        }
    }
    val shown = remember { LongArray(1) }
    val nowEpochMs = remember(refresh, snapshot, positionMs) { WatchProgressClock.nowEpochMs() }
    val endEpochMs = playbackEndEpochMs(nowEpochMs, positionMs, snapshot.durationMs, snapshot.playbackSpeed)
        ?.takeUnless { snapshot.isEnded }
        ?: return null
    shown[0] = steadyEndEpochMs(shown[0], endEpochMs)
    val time = remember(shown[0]) { formatLocalTime(shown[0]) }
    return stringResource(Res.string.v151_player_ends_at, time)
}
