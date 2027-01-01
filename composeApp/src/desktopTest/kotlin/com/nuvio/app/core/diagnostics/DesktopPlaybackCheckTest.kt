package com.nuvio.app.core.diagnostics

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

class DesktopPlaybackCheckTest {
    @Test
    fun `a tracker that answers is counted and a silent one is not`() {
        val loopback = InetAddress.getByName("127.0.0.1")
        DatagramSocket(0, loopback).use { answering ->
            DatagramSocket(0, loopback).use { silent ->
                thread(isDaemon = true) {
                    val packet = DatagramPacket(ByteArray(64), 64)
                    answering.receive(packet)
                    // action 0, the asker's transaction id, a connection id
                    val answer = ByteArray(16).also { packet.data.copyInto(it, 4, 12, 16) }
                    answering.send(DatagramPacket(answer, answer.size, packet.socketAddress))
                }
                val result = runBlocking {
                    countReachableTrackers(
                        listOf(
                            "udp://127.0.0.1:${answering.localPort}/announce",
                            "udp://127.0.0.1:${silent.localPort}/announce",
                            "http://127.0.0.1:${silent.localPort}/announce",
                        ),
                        Dispatchers.IO,
                    ) { udpTrackerAnswers(it, timeoutMs = 600) }
                }
                assertEquals(1 to 2, result)
            }
        }
    }
}
