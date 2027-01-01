package com.nuvio.app.features.addons

import com.sun.net.httpserver.HttpServer
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime

class AddonHttpLimitsTest {
    private val loopback = InetAddress.getLoopbackAddress()

    @Test fun aTimeLimitEndsARequestThatGetsNoAnswer() = runBlocking {
        // Connections are accepted by the operating system and never answered.
        ServerSocket(0, 5, loopback).use { silent ->
            val url = "http://127.0.0.1:${silent.localPort}/manifest.json"
            val elapsed = measureTime {
                assertNull(withTimeoutOrNull(300) { httpGetText(url) })
                assertNull(withTimeoutOrNull(300) { httpRequestRaw("GET", url, emptyMap(), "") })
            }
            assertTrue(elapsed < 10.seconds, "took $elapsed")
        }
    }

    @Test fun aSmallAnswerThatUnpacksToAHugeOneIsRefused() = runBlocking {
        val packed = ByteArrayOutputStream().also { bytes ->
            GZIPOutputStream(bytes).use { gzip ->
                val block = ByteArray(1024 * 1024) { 'a'.code.toByte() }
                repeat(33) { gzip.write(block) }
            }
        }.toByteArray()
        withServer(packed, gzip = true) { url ->
            assertFailsWith<IOException> { httpGetText(url) }
        }
    }

    @Test fun aLargeButPlausibleAnswerIsReadCompletely() = runBlocking {
        val size = 5 * 1024 * 1024
        withServer(ByteArray(size) { 'a'.code.toByte() }, gzip = false) { url ->
            assertEquals(size, httpGetText(url).length)
        }
    }

    private suspend fun withServer(body: ByteArray, gzip: Boolean, block: suspend (url: String) -> Unit) {
        val server = HttpServer.create(InetSocketAddress(loopback, 0), 0)
        server.createContext("/") { exchange ->
            if (gzip) exchange.responseHeaders.add("Content-Encoding", "gzip")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            block("http://127.0.0.1:${server.address.port}/manifest.json")
        } finally {
            server.stop(0)
        }
    }
}
