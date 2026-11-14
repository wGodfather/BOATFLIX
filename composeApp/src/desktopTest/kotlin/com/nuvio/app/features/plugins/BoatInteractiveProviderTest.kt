package com.nuvio.app.features.plugins

import com.nuvio.app.features.plugins.runtime.PluginRuntime
import com.nuvio.app.features.plugins.runtime.network.pluginFetchAllowedLocalOrigins
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BoatInteractiveProviderTest {
    @Test fun `real BOAT bundle publishes torrents before a blocked provider through QuickJS`() = runBlocking {
        val gate = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(4)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = executor
        val requested = java.util.concurrent.ConcurrentLinkedQueue<String>()
        server.createContext("/") { exchange ->
            val path = exchange.requestURI.path
            requested += path
            if (path.startsWith("/slow/")) gate.await(8, TimeUnit.SECONDS)
            val hash = if (path.startsWith("/db/")) "b".repeat(40) else "a".repeat(40)
            val response = if (path.startsWith("/slow/")) """{"streams":[]}""" else
                """{"streams":[{"infoHash":"$hash","fileIdx":8,"name":"1080p","title":"Suits.S02E09.mkv\n👤 22 💾 2.5 GB","behaviorHints":{"filename":"Suits.S02E09.mkv","videoSize":2500000000}},{"url":"https://example.invalid/video.m3u8"}]}"""
            val bytes = response.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.set("Content-Type", "application/json; charset=utf-8")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
            exchange.close()
        }
        server.start()
        val allowedOrigins = pluginFetchAllowedLocalOrigins
        pluginFetchAllowedLocalOrigins = allowedOrigins + "http://127.0.0.1:${server.address.port}"
        try {
            val base = "http://127.0.0.1:${server.address.port}"
            val bundle = javaClass.getResourceAsStream("/boat-provider-1.11.0.js")!!.bufferedReader().use { it.readText() }
            val code = bundle + "\nqe='$base/io';Oe='$base/db';Ne='$base/slow';"
            val early = CompletableDeferred<List<PluginRuntimeResult>>()
            val pending = async {
                PluginRuntime.executePlugin(code, "tt1632701", "series", 2, 9, "boat-fixture", false,
                    onPartialResults = { if (it.isNotEmpty()) early.complete(it) })
            }
            val batch = withTimeout(5_000) { early.await() }
            assertEquals(8, batch.single().fileIdx)
            assertEquals("Suits.S02E09.mkv", batch.single().filename)
            assertEquals(2_500_000_000L, batch.single().videoSize)
            gate.countDown()
            val results = withTimeout(10_000) { pending.await() }
            assertEquals(2, results.size)
            assertTrue(results.all { it.url.startsWith("magnet:") })
            assertEquals(3, requested.size)
            assertTrue(requested.all { it.endsWith("/series/tt1632701:2:9.json") })
        } finally {
            pluginFetchAllowedLocalOrigins = allowedOrigins
            gate.countDown()
            server.stop(0)
            executor.shutdownNow()
        }
    }
}
