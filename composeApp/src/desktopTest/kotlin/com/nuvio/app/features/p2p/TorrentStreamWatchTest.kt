package com.nuvio.app.features.p2p

import com.nuvio.app.features.p2p.TorrentStreamWatch.Action
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TorrentStreamWatchTest {
    private val watch = TorrentStreamWatch()

    @Test fun `a dead engine is reported, one missed answer is not`() {
        assertEquals(Action.None, watch.onStatus(answered = true, engineAlive = true))
        assertEquals(Action.None, watch.onStatus(answered = false, engineAlive = false))
        assertEquals(Action.EngineStopped, watch.onStatus(answered = false, engineAlive = false))
    }

    @Test fun `a torrent the living engine has forgotten is added again once`() {
        val actions = List(20) { watch.onStatus(answered = false, engineAlive = true) }
        assertEquals(listOf(Action.AddAgain), actions.filter { it != Action.None })
        assertEquals(Action.AddAgain, actions[2])
    }

    @Test fun `an answer starts the count over`() {
        repeat(2) { watch.onStatus(answered = false, engineAlive = true) }
        watch.onStatus(answered = true, engineAlive = true)
        assertEquals(List(2) { Action.None }, List(2) { watch.onStatus(answered = false, engineAlive = true) })
    }

    @Test fun `two different torrents without a peer point at the network`() {
        val suspicion = TorrentNetworkSuspicion()
        assertFalse(suspicion.onNoPeers("a"))
        assertFalse(suspicion.onNoPeers("a"), "the same torrent tried again says nothing new")
        assertTrue(suspicion.onNoPeers("b"))
    }

    @Test fun `a network that has let peers through is not blamed`() {
        val suspicion = TorrentNetworkSuspicion()
        suspicion.onNoPeers("a")
        suspicion.onPeersSeen()
        assertFalse(suspicion.onNoPeers("b"))
        assertFalse(suspicion.onNoPeers("c"))
    }
}
