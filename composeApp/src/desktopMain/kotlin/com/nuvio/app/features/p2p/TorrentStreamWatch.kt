package com.nuvio.app.features.p2p

/**
 * Judges the once-a-second status answers of the torrent that plays. Pure bookkeeping: the caller asks and acts.
 */
internal class TorrentStreamWatch {
    enum class Action { None, EngineStopped, AddAgain }

    private var missed = 0

    /** [answered] is false when the engine gave no status for the torrent; [engineAlive] is whether its process runs. */
    fun onStatus(answered: Boolean, engineAlive: Boolean): Action {
        if (answered) {
            missed = 0
            return Action.None
        }
        missed += 1
        return when {
            !engineAlive && missed >= MISSED_BEFORE_STOPPED -> Action.EngineStopped
            // The engine forgets a torrent nobody reads for 30 s, for example while the computer sleeps, and then
            // refuses its stream address. Added again, a retry finds it.
            engineAlive && missed % ADD_AGAIN_EVERY == MISSED_BEFORE_ADDING -> Action.AddAgain
            else -> Action.None
        }
    }

    private companion object {
        const val MISSED_BEFORE_STOPPED = 2
        const val MISSED_BEFORE_ADDING = 3
        const val ADD_AGAIN_EVERY = 30
    }
}

/**
 * Tells a dead torrent from a network that lets no torrent through: two different torrents in a row without a single
 * peer, and none seen since the application started.
 */
internal class TorrentNetworkSuspicion {
    private val peerless = mutableSetOf<String>()
    private var sawPeers = false

    @Synchronized
    fun onPeersSeen() {
        sawPeers = true
        peerless.clear()
    }

    /** Torrent [hash] gave up without a peer. Returns whether the network is the likelier reason. */
    @Synchronized
    fun onNoPeers(hash: String): Boolean {
        if (!sawPeers) peerless += hash
        return peerless.size >= 2
    }
}
