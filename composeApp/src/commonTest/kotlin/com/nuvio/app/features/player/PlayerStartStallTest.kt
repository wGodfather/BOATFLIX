package com.nuvio.app.features.player

import com.nuvio.app.features.p2p.P2pStreamingState
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.player_start_no_peers
import nuvio.composeapp.generated.resources.player_start_slow
import kotlin.test.Test
import kotlin.test.assertEquals

class PlayerStartStallTest {
    private fun action(
        waitedMs: Long,
        lastDataAtMs: Long? = null,
        keptWaitingAtMs: Long = 0L,
        canTryNextSource: Boolean = false,
    ) = startStallAction(waitedMs, lastDataAtMs, keptWaitingAtMs, canTryNextSource)

    private fun streaming(peers: Int = 0, seeds: Int = 0, downloaded: Long = 0L, delivered: Long = 0L) =
        P2pStreamingState.Streaming(
            localUrl = "http://127.0.0.1:1/stream",
            downloadSpeed = 0L,
            uploadSpeed = 0L,
            peers = peers,
            seeds = seeds,
            bufferProgress = 0f,
            totalProgress = 0f,
            downloadedBytes = downloaded,
            deliveredBytes = delivered,
        )

    @Test
    fun aStartWithoutDataOffersAWayOutAfter25Seconds() {
        assertEquals(StartStallAction.None, action(24_000L))
        assertEquals(StartStallAction.Offer, action(25_000L))
    }

    @Test
    fun arrivingDataPostponesTheOffer() {
        assertEquals(StartStallAction.None, action(60_000L, lastDataAtMs = 59_000L))
        assertEquals(StartStallAction.Offer, action(90_000L, lastDataAtMs = 89_000L))
    }

    @Test
    fun dataThatStoppedNoLongerPostponesTheOffer() {
        assertEquals(StartStallAction.None, action(30_000L, lastDataAtMs = 21_000L))
        assertEquals(StartStallAction.Offer, action(31_000L, lastDataAtMs = 21_000L))
    }

    @Test
    fun keepWaitingAsksAgainOnlyAfterAnotherFullWait() {
        assertEquals(StartStallAction.None, action(54_000L, keptWaitingAtMs = 30_000L))
        assertEquals(StartStallAction.Offer, action(55_000L, keptWaitingAtMs = 30_000L))
    }

    @Test
    fun autoPlayMovesOnOnlyWhenNoDataEverArrived() {
        assertEquals(StartStallAction.Offer, action(44_000L, canTryNextSource = true))
        assertEquals(StartStallAction.NextSource, action(45_000L, canTryNextSource = true))
        assertEquals(StartStallAction.Offer, action(45_000L, canTryNextSource = false))
        assertEquals(StartStallAction.Offer, action(45_000L, lastDataAtMs = 5_000L, canTryNextSource = true))
    }

    @Test
    fun protocolTrafficWhileConnectingIsNotVideoData() {
        assertEquals(0L, P2pStreamingState.Connecting(downloadSpeed = 4_096L, peers = 3).receivedVideoBytes())
        assertEquals(700L, streaming(downloaded = 500L, delivered = 700L).receivedVideoBytes())
    }

    @Test
    fun theReasonNamesMissingPeersOnlyWhenThereAreNone() {
        assertEquals(Res.string.player_start_no_peers, startStallMessage(streaming()))
        assertEquals(Res.string.player_start_slow, startStallMessage(streaming(seeds = 1)))
        assertEquals(Res.string.player_start_slow, startStallMessage(P2pStreamingState.Idle))
    }
}
