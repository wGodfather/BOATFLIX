package com.nuvio.app.core.diagnostics

import com.nuvio.app.core.storage.DesktopStorage
import com.nuvio.app.features.p2p.P2pSettingsRepository
import com.nuvio.app.features.p2p.P2pStreamingEngine
import com.nuvio.app.features.p2p.P2pStreamingState
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.URI
import java.nio.file.Files
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal object DesktopPlaybackCheckProbe : PlaybackCheckProbe {
    override suspend fun startEngine(): String {
        try {
            P2pStreamingEngine.ensureTorrServerRunning()
        } finally {
            // Somebody who never allowed torrents is not left with a running engine, however the check ends.
            P2pSettingsRepository.ensureLoaded()
            if (!P2pSettingsRepository.uiState.value.p2pEnabled && P2pStreamingEngine.state.value is P2pStreamingState.Idle) {
                P2pStreamingEngine.shutdown()
            }
        }
        return "TorrServer"
    }

    override suspend fun reachableTrackers(): Pair<Int, Int> =
        countReachableTrackers(P2pStreamingEngine.DEFAULT_TRACKERS, Dispatchers.IO, ::udpTrackerAnswers)

    override suspend fun freeStorageBytes(): Long = withContext(Dispatchers.IO) {
        Files.getFileStore(DesktopStorage.rootDir).usableSpace
    }
}

internal fun udpTrackerAnswers(tracker: String, timeoutMs: Int = 4_000): Boolean {
    val uri = URI.create(tracker)
    val transactionId = Random.nextInt()
    val request = udpTrackerConnectRequest(transactionId)
    DatagramSocket().use { socket ->
        socket.soTimeout = timeoutMs / 2
        socket.connect(InetSocketAddress(uri.host, uri.port))
        val answer = DatagramPacket(ByteArray(64), 64)
        // UDP may lose a packet: ask twice before calling the tracker silent.
        repeat(2) {
            socket.send(DatagramPacket(request, request.size))
            try {
                socket.receive(answer)
                if (isUdpTrackerConnectAnswer(answer.data, answer.length, transactionId)) return true
            } catch (_: java.net.SocketTimeoutException) {
            }
        }
    }
    return false
}
