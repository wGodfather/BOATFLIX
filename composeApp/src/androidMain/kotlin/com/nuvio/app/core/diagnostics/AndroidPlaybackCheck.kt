package com.nuvio.app.core.diagnostics

import android.content.Context
import android.os.StatFs
import com.nuvio.app.features.p2p.P2pStreamingEngine
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.net.URI
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class AndroidPlaybackCheckProbe(private val context: Context) : PlaybackCheckProbe {
    /** The engine is a library inside the app here: nothing on the device can block or delete it on its own. */
    override suspend fun startEngine(): String? = null

    override suspend fun reachableTrackers(): Pair<Int, Int> =
        countReachableTrackers(P2pStreamingEngine.DEFAULT_TRACKERS, Dispatchers.IO, ::udpTrackerAnswers)

    override suspend fun freeStorageBytes(): Long = withContext(Dispatchers.IO) {
        StatFs(context.cacheDir.path).availableBytes
    }
}

private const val TRACKER_ANSWER_TIMEOUT_MS = 2_000

private fun udpTrackerAnswers(tracker: String): Boolean {
    val uri = URI.create(tracker)
    val transactionId = Random.nextInt()
    val request = udpTrackerConnectRequest(transactionId)
    DatagramSocket().use { socket ->
        socket.soTimeout = TRACKER_ANSWER_TIMEOUT_MS
        socket.connect(InetSocketAddress(uri.host, uri.port))
        val answer = DatagramPacket(ByteArray(64), 64)
        // UDP may lose a packet: ask twice before calling the tracker silent.
        repeat(2) {
            socket.send(DatagramPacket(request, request.size))
            try {
                socket.receive(answer)
                if (isUdpTrackerConnectAnswer(answer.data, answer.length, transactionId)) return true
            } catch (_: SocketTimeoutException) {
            }
        }
    }
    return false
}
