package com.nuvio.app.features.player

import com.nuvio.app.features.p2p.P2pStreamingState
import com.nuvio.app.isDesktop
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.player_start_no_peers
import nuvio.composeapp.generated.resources.player_start_slow
import org.jetbrains.compose.resources.StringResource

/** A torrent that has not started playing and gets no data: when the opening screen offers a way out. */
internal const val START_STALL_OFFER_MS = 25_000L

/** The same while data is arriving: the start is only slow, so the offer comes much later. */
internal const val START_STALL_OFFER_WITH_DATA_MS = 90_000L

/** Auto-play moves on to its next source when no data at all arrived for this long. */
internal const val START_STALL_NEXT_SOURCE_MS = 45_000L

/** Data counts as arriving until it has been quiet for this long. */
internal const val START_STALL_QUIET_MS = 10_000L

internal const val START_STALL_TICK_MS = 1_000L

internal enum class StartStallAction { None, Offer, NextSource }

/**
 * What to do about a torrent that has been starting for [waitedMs]. [lastDataAtMs] is when data last arrived and
 * [keptWaitingAtMs] when the user last chose to keep waiting, both on the clock of [waitedMs]. [canTryNextSource]
 * is true only while auto-play may still switch on its own.
 */
internal fun startStallAction(
    waitedMs: Long,
    lastDataAtMs: Long?,
    keptWaitingAtMs: Long,
    canTryNextSource: Boolean,
): StartStallAction {
    if (canTryNextSource && lastDataAtMs == null && waitedMs >= START_STALL_NEXT_SOURCE_MS) {
        return StartStallAction.NextSource
    }
    val dataArriving = lastDataAtMs != null && waitedMs - lastDataAtMs < START_STALL_QUIET_MS
    val offerAfterMs = if (dataArriving) START_STALL_OFFER_WITH_DATA_MS else START_STALL_OFFER_MS
    return if (waitedMs - keptWaitingAtMs >= offerAfterMs) StartStallAction.Offer else StartStallAction.None
}

/** Video data received so far. While connecting there is none: the speed shown then is only protocol traffic. */
internal fun P2pStreamingState.receivedVideoBytes(): Long =
    (this as? P2pStreamingState.Streaming)?.let { maxOf(it.downloadedBytes, it.verifiedBytes, it.deliveredBytes) } ?: 0L

internal fun startStallMessage(state: P2pStreamingState): StringResource {
    val noPeers = when (state) {
        is P2pStreamingState.Streaming -> state.peers == 0 && state.seeds == 0
        // The desktop engine does not report peers before the torrent is ready.
        is P2pStreamingState.Connecting -> !isDesktop && state.peers == 0 && state.seeds == 0
        else -> false
    }
    return if (noPeers) Res.string.player_start_no_peers else Res.string.player_start_slow
}

internal fun PlayerScreenRuntime.keepWaitingForStart() {
    startStallAnswered = true
    startKeptWaitingAtMs = startWaitedMs
    startStallOffered = false
}
