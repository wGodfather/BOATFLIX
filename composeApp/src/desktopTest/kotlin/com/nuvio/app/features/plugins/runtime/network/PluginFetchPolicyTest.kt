package com.nuvio.app.features.plugins.runtime.network

import com.nuvio.app.features.plugins.PluginFetchDns
import com.nuvio.app.features.plugins.pluginHostDns
import com.nuvio.app.features.plugins.runtime.PluginRuntime
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import okhttp3.Dns
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.UnknownHostException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PluginFetchPolicyTest {
    @Test fun `local private and non-http targets are refused`() {
        listOf(
            "http://localhost/", "http://LOCALHOST./", "http://localhost:8092/", "http://api.localhost/",
            "http://printer.local/", "http://nas.home.arpa/", "http://router.lan/", "http://router/",
            "http://127.0.0.1/", "http://127.0.0.1:8092/echo", "http://127.0.0.1./", "http://127.1/",
            "http://2130706433/", "http://0x7f000001/", "http://0x7f.0.0.1/", "http://017700000001/",
            "http://0177.0.0.1/", "http://%31%32%37.0.0.1/", "http://0/", "http://0.0.0.0:8092/",
            "http://10.0.0.1/", "http://172.16.5.4/", "http://172.31.255.255/", "http://192.168.1.1/",
            "http://169.254.169.254/latest/meta-data", "http://100.64.0.1/", "http://224.0.0.1/",
            "http://255.255.255.255/", "http://[::1]/", "http://[::]/", "http://[0:0:0:0:0:0:0:1]/",
            "http://[::ffff:127.0.0.1]/", "http://[::ffff:7f00:1]/", "http://[::ffff:192.168.0.1]/",
            "http://[fe80::1%25eth0]/", "http://[fec0::1]/", "http://[fc00::1]/", "http://[fd12:3456::1]/",
            "http://[ff02::1]/", "http://[64:ff9b::a00:1]/", "http://user:pass@127.0.0.1/",
            "http://example.com@127.0.0.1/", "http://example.com\\@127.0.0.1/", "http:\\\\127.0.0.1\\",
            "http://127.0.0.1:18765.example.com/", "https://127.0.0.1:18765/", "http://127.0.0.1:18766/",
            "http://localhost:18765/", "http://127.1:18765/", "http://1.2.3.4.5/", "http://example.123/",
            "ftp://example.com/", "file:///etc/passwd", "data:text/plain,hi", "javascript:alert(1)",
            "", "http://", "http://exa mple.com/", "http://xn--e1afmkfd.xn--p1ai\u0000/",
        ).forEach { url -> assertNotNull(pluginFetchUrlBlockReason(url), url) }
    }

    @Test fun `public targets and the BOAT desktop helper are allowed`() {
        listOf(
            "https://api.themoviedb.org/3/movie/1?api_key=x", "http://example.com/", "HTTPS://Example.COM/x",
            "https://torrentio.strem.fun/stream/movie/tt1.json", "https://8.8.8.8/", "https://1.2.3.4:8443/a",
            "http://[2606:4700:4700::1111]/", "https://172.32.0.1/", "https://192.169.0.1/", "https://100.128.0.1/",
            "https://example.com:443/", "https://user@example.com/", "https://example.com./",
            "http://127.0.0.1:18765/health", "http://127.0.0.1:18765/transport/tmdb?path=movie%2F1",
        ).forEach { url -> assertNull(pluginFetchUrlBlockReason(url), url) }
    }

    @Test fun `names resolving to local addresses are refused and literals are not resolved`() = runBlocking {
        val resolved = mutableListOf<String>()
        val resolver: suspend (String) -> List<ByteArray>? = { host ->
            resolved += host
            when (host) {
                "rebind.example" -> listOf(byteArrayOf(93, 184.toByte(), 216.toByte(), 34), byteArrayOf(127, 0, 0, 1))
                "v6.example" -> listOf(ByteArray(15) + byteArrayOf(1))
                else -> listOf(byteArrayOf(93, 184.toByte(), 216.toByte(), 34))
            }
        }

        assertFailsWith<PluginFetchBlockedException> { requirePluginFetchAllowed("https://rebind.example/a", resolver) }
        assertFailsWith<PluginFetchBlockedException> { requirePluginFetchAllowed("https://v6.example/a", resolver) }
        assertFailsWith<PluginFetchBlockedException> { requirePluginFetchAllowed("http://192.168.0.10/", resolver) }
        requirePluginFetchAllowed("https://public.example/a", resolver)
        requirePluginFetchAllowed("https://8.8.8.8/", resolver)
        requirePluginFetchAllowed("http://127.0.0.1:18765/health", resolver)
        requirePluginFetchAllowed("https://unresolved.example/", { null })
        assertEquals(listOf("rebind.example", "v6.example", "public.example"), resolved)
    }

    /** isBlockedPluginAddress also judges resolved addresses on every platform (iOS included), so pin it on raw bytes. */
    @Test fun `resolved address classification blocks local ranges and allows public ones`() {
        fun v4(vararg octets: Int) = ByteArray(4) { octets[it].toByte() }
        fun v6(vararg bytes: Int) = ByteArray(16) { bytes.getOrElse(it) { 0 }.toByte() }
        fun v4Mapped(vararg octets: Int) = ByteArray(16) { i ->
            when (i) { 10, 11 -> 0xff; in 12..15 -> octets[i - 12]; else -> 0 }.toByte()
        }
        val loopbackV6 = ByteArray(16).also { it[15] = 1 }
        listOf(
            v4(127, 0, 0, 1), v4(127, 255, 255, 254), v4(10, 0, 0, 1), v4(10, 255, 255, 255),
            v4(172, 16, 0, 1), v4(172, 31, 255, 255), v4(192, 168, 0, 1), v4(192, 168, 255, 255),
            v4(169, 254, 169, 254), v4(100, 64, 0, 1), v4(100, 127, 255, 255), v4(0, 0, 0, 0),
            v4(224, 0, 0, 1), v4(255, 255, 255, 255),
            loopbackV6, ByteArray(16), v6(0xfe, 0x80), v6(0xfe, 0xbf), v6(0xfc), v6(0xfd, 0x12),
            v6(0xff, 0x02), v4Mapped(127, 0, 0, 1), v4Mapped(10, 0, 0, 1), v4Mapped(192, 168, 1, 1),
            v4Mapped(169, 254, 1, 1), ByteArray(0), ByteArray(5),
        ).forEach { assertTrue(isBlockedPluginAddress(it), it.joinToString(".") { b -> (b.toInt() and 0xff).toString() }) }
        listOf(
            v4(8, 8, 8, 8), v4(93, 184, 216, 34), v4(172, 15, 255, 255), v4(172, 32, 0, 1),
            v4(192, 169, 0, 1), v4(169, 253, 0, 1), v4(100, 63, 255, 255), v4(100, 128, 0, 1),
            v6(0x26, 0x06, 0x47, 0x00, 0x47, 0x00), v6(0x20, 0x01, 0x0d, 0xb8), v6(0xfe, 0x7f), v6(0xfb),
            v4Mapped(8, 8, 8, 8),
        ).forEach { assertFalse(isBlockedPluginAddress(it), it.joinToString(".") { b -> (b.toInt() and 0xff).toString() }) }
    }

    @Test fun `redirect locations resolve against the current url`() {
        val base = "https://a.example/x/y?q=1#f"
        assertEquals("https://a.example/z", resolvePluginRedirectUrl(base, "/z"))
        assertEquals("https://a.example/x/z", resolvePluginRedirectUrl(base, "z"))
        assertEquals("https://b.example/p", resolvePluginRedirectUrl(base, "//b.example/p"))
        assertEquals("http://c.example/", resolvePluginRedirectUrl(base, " http://c.example/ "))
        assertEquals("https://a.example/x/y?n=2", resolvePluginRedirectUrl(base, "?n=2"))
        assertEquals("https://a.example/z", resolvePluginRedirectUrl("https://a.example", "z"))
        assertNull(resolvePluginRedirectUrl(base, " "))
    }

    @Test fun `plugin fetch to a local address fails like a network error and never reaches the server`() = runBlocking {
        withServer { server, url ->
            val requests = AtomicInteger()
            server.createContext("/") { requests.incrementAndGet(); it.sendResponseHeaders(200, -1); it.close() }
            val results = PluginRuntime.executePlugin("""
                module.exports.getStreams = async function() {
                    var response = await fetch('$url/secret');
                    return [{title: response.status + '|' + response.ok, url: 'https://example.test/local.mp4'}];
                };
            """.trimIndent(), "1", "movie", null, null, "local-block-test", false)
            assertEquals("0|false", results.single().title)
            assertEquals(0, requests.get())
        }
    }

    @Test fun `plugin fetch DNS returns checked answers and refuses any local one`() {
        val public = InetAddress.getByAddress("public.test", byteArrayOf(93, 184.toByte(), 216.toByte(), 34))
        val local = InetAddress.getByAddress("mixed.test", byteArrayOf(10, 0, 0, 1))
        val systemDns = pluginHostDns
        pluginHostDns = object : Dns {
            override fun lookup(hostname: String): List<InetAddress> =
                if (hostname == "public.test") listOf(public) else listOf(public, local)
        }
        try {
            assertEquals(listOf(public), PluginFetchDns.lookup("public.test"))
            assertFailsWith<UnknownHostException> { PluginFetchDns.lookup("mixed.test") }
        } finally {
            pluginHostDns = systemDns
        }
    }

    @Test fun `a name answered public for the check and local afterwards never reaches the local address`() = runBlocking {
        withServer { server, url ->
            val requests = AtomicInteger()
            server.createContext("/") { requests.incrementAndGet(); it.sendResponseHeaders(200, -1); it.close() }
            val lookups = AtomicInteger()
            val systemDns = pluginHostDns
            pluginHostDns = object : Dns {
                override fun lookup(hostname: String): List<InetAddress> {
                    if (hostname != "rebind.test") throw UnknownHostException(hostname)
                    val first = lookups.getAndIncrement() == 0
                    val address = if (first) byteArrayOf(93, 184.toByte(), 216.toByte(), 34) else byteArrayOf(127, 0, 0, 1)
                    return listOf(InetAddress.getByAddress(hostname, address))
                }
            }
            try {
                val port = url.substringAfterLast(':')
                val results = PluginRuntime.executePlugin("""
                    module.exports.getStreams = async function() {
                        var response = await fetch('http://rebind.test:$port/secret');
                        return [{title: response.status + '|' + response.ok, url: 'https://example.test/rebind.mp4'}];
                    };
                """.trimIndent(), "1", "movie", null, null, "rebind-test", false)
                assertEquals("0|false", results.single().title)
                // One lookup for the policy check, at least one more when OkHttp connects: both went through the plugin DNS.
                assertTrue(lookups.get() >= 2, "lookups: ${lookups.get()}")
                assertEquals(0, requests.get())
            } finally {
                pluginHostDns = systemDns
            }
        }
    }

    @Test fun `redirects are followed hop by hop and a hop to a local address is refused`() = runBlocking {
        withServer { target, targetUrl ->
            val targetRequests = AtomicInteger()
            target.createContext("/") { targetRequests.incrementAndGet(); it.sendResponseHeaders(200, -1); it.close() }
            withServer { origin, originUrl ->
                origin.createContext("/hop") { redirect(it, 302, "$targetUrl/") }
                origin.createContext("/next") { redirect(it, 302, "final") }
                origin.createContext("/form") { redirect(it, 303, "/method") }
                origin.createContext("/final") { respond(it, "done") }
                origin.createContext("/method") { respond(it, it.requestMethod) }
                val allowedOrigins = pluginFetchAllowedLocalOrigins
                pluginFetchAllowedLocalOrigins = allowedOrigins + originUrl
                try {
                    val results = PluginRuntime.executePlugin("""
                        module.exports.getStreams = async function() {
                            var blocked = await fetch('$originUrl/hop');
                            var followed = await fetch('$originUrl/next');
                            var form = await fetch('$originUrl/form', {method: 'POST', body: 'a=1'});
                            var manual = await fetch('$originUrl/hop', {redirect: 'manual'});
                            var title = [blocked.status, await followed.text(), followed.url, await form.text(), manual.status].join('|');
                            return [{title: title, url: 'https://example.test/redirect.mp4'}];
                        };
                    """.trimIndent(), "1", "movie", null, null, "redirect-test", false)
                    assertEquals("0|done|$originUrl/final|GET|302", results.single().title)
                    assertEquals(0, targetRequests.get())
                } finally {
                    pluginFetchAllowedLocalOrigins = allowedOrigins
                }
            }
        }
    }

    private fun redirect(exchange: com.sun.net.httpserver.HttpExchange, status: Int, location: String) {
        exchange.responseHeaders.set("Location", location)
        exchange.sendResponseHeaders(status, -1)
        exchange.close()
    }

    private fun respond(exchange: com.sun.net.httpserver.HttpExchange, body: String) {
        val bytes = body.toByteArray()
        exchange.sendResponseHeaders(200, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    private suspend fun withServer(block: suspend (HttpServer, String) -> Unit) {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val executor = Executors.newCachedThreadPool()
        server.executor = executor
        server.start()
        try { block(server, "http://127.0.0.1:${server.address.port}") }
        finally { server.stop(0); executor.shutdownNow() }
    }
}
