package com.nuvio.app.features.streams

import com.sun.net.httpserver.HttpServer
import com.nuvio.app.features.p2p.VerifiedTorrentFile
import kotlinx.coroutines.*
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.*

class DesktopStreamSourceVerifierTest {
    @Test fun `season pack verification ignores a stale episode index and filename`() {
        val files = listOf(
            VerifiedTorrentFile(1, "Suits.S02E08.mkv", 500),
            VerifiedTorrentFile(2, "Suits.S02E09.mkv", 900),
            VerifiedTorrentFile(3, "Another.Show.S02E08.mkv", 1_000),
        )
        val stream = StreamItem(addonName = "Test", addonId = "test", fileIdx = 1,
            behaviorHints = StreamBehaviorHints(filename = "Suits.S02E09.mkv"))
        val context = StreamVerificationContext("series", "tt1632701:2:8", listOf("Suits"), season = 2, episode = 8)
        assertEquals(1, selectVerifiedTorrentFile(files, stream, context)?.id)
        assertEquals(2, selectVerifiedTorrentFile(files, stream, context.copy(episode = 9))?.id)
        assertNull(selectVerifiedTorrentFile(files, stream, context.copy(episode = 10)))
    }

    @Test fun `season pack files named without the title are selected by folder title and episode`() {
        val files = listOf(
            VerifiedTorrentFile(1, "Example Show S01 1080p/S01E01.mkv", 500),
            VerifiedTorrentFile(2, "Example Show S01 1080p/S01E02.mkv", 600),
            VerifiedTorrentFile(3, "Example Show S01 1080p/S01E03E04.mkv", 1_200),
            VerifiedTorrentFile(4, "Example Show S01 1080p/Extras/Interview.mkv", 2_000),
        )
        val stream = StreamItem(addonName = "Test", addonId = "test")
        val context = StreamVerificationContext("series", "tt1234567:1:2", listOf("Example Show"), season = 1, episode = 2)
        assertEquals(2, selectVerifiedTorrentFile(files, stream, context)?.id)
        // A combined file serves each of its episodes when none has a file of its own.
        assertEquals(3, selectVerifiedTorrentFile(files, stream, context.copy(episode = 3))?.id)
        assertEquals(3, selectVerifiedTorrentFile(files, stream, context.copy(episode = 4))?.id)
        assertNull(selectVerifiedTorrentFile(files, stream, context.copy(episode = 5)))
        assertNull(selectVerifiedTorrentFile(files, stream, context.copy(season = 2)))
    }

    @Test fun `anime files numbered without a season are selected by episode or running number`() {
        val files = listOf(
            VerifiedTorrentFile(1, "[Group] Example Show - 06 [1080p].mkv", 500),
            VerifiedTorrentFile(2, "[Group] Example Show - 07 [1080p].mkv", 500),
            VerifiedTorrentFile(3, "[Group] Example Show Z - 07 [1080p].mkv", 500),
        )
        val stream = StreamItem(addonName = "Test", addonId = "test")
        val context = StreamVerificationContext("series", "tt1234567:1:7", listOf("Example Show"), season = 1, episode = 7)
        assertEquals(2, selectVerifiedTorrentFile(files, stream, context)?.id)
        assertNull(selectVerifiedTorrentFile(files, stream, context.copy(season = 2, episode = 7)))
        assertEquals(2, selectVerifiedTorrentFile(files, stream, context.copy(season = 2, episode = 3, absoluteEpisode = 7))?.id)
    }

    @Test fun `a failed title lookup is asked again instead of being kept`() = runBlocking {
        val baseUrl = StreamSourceVerifier.metadataBaseUrl
        val pauseMs = StreamSourceVerifier.failedLookupPauseMs
        withServer { server, url ->
            val requests = AtomicInteger()
            server.createContext("/meta/series/tt7654321.json") { exchange ->
                if (requests.incrementAndGet() == 1) exchange.sendResponseHeaders(503, -1) else {
                    val bytes = """{"meta":{"name":"Example Show"}}""".toByteArray()
                    exchange.sendResponseHeaders(200, bytes.size.toLong())
                    exchange.responseBody.use { it.write(bytes) }
                }
                exchange.close()
            }
            try {
                StreamSourceVerifier.metadataBaseUrl = url
                // Neither a film nor a series, so that no other title service is asked.
                val context = StreamVerificationContext("channel", "tt7654321:1:2", emptyList(), season = 1, episode = 2)
                assertEquals(emptyList(), StreamSourceVerifier.prepareContext(context).titles)
                assertEquals(emptyList(), StreamSourceVerifier.prepareContext(context).titles)
                assertEquals(1, requests.get()) // Not waited for again right away.
                StreamSourceVerifier.failedLookupPauseMs = 0L
                assertEquals(listOf("Example Show"), StreamSourceVerifier.prepareContext(context).titles)
                assertEquals(listOf("Example Show"), StreamSourceVerifier.prepareContext(context).titles)
                assertEquals(2, requests.get()) // A successful lookup is kept.
            } finally {
                StreamSourceVerifier.metadataBaseUrl = baseUrl
                StreamSourceVerifier.failedLookupPauseMs = pauseMs
            }
        }
    }

    @Test fun `running episode number adds up the earlier regular seasons`() {
        val counts = mapOf(0 to 3, 1 to 25, 2 to 12)
        assertEquals(5, absoluteEpisode(counts, 1, 5))
        assertEquals(30, absoluteEpisode(counts, 2, 5))
        assertEquals(38, absoluteEpisode(counts, 3, 1))
        assertNull(absoluteEpisode(counts, 4, 1)) // Season 3 is not listed: no guess.
        assertNull(absoluteEpisode(counts, 0, 1)) // Specials have no running number.
        assertNull(absoluteEpisode(null, 2, 5))
        assertNull(absoluteEpisode(counts, null, 5))
        assertNull(absoluteEpisode(counts, 2, null))
    }

    @Test fun `probe output yields the video stream plus audio and subtitle languages`() {
        val json = """
            {"streams":[
              {"index":0,"codec_type":"video","codec_name":"mjpeg","width":600,"height":900,"tags":{"title":"cover"}},
              {"index":1,"codec_type":"video","codec_name":"hevc","width":3840,"height":2160},
              {"index":2,"codec_type":"audio","codec_name":"eac3","tags":{"language":"eng","title":"Surround"}},
              {"index":3,"codec_type":"audio","codec_name":"aac","tags":{"language":"tur"}},
              {"index":4,"codec_type":"audio","codec_name":"aac","tags":{"language":"ENG"}},
              {"index":5,"codec_type":"audio","codec_name":"aac"},
              {"index":6,"codec_type":"subtitle","codec_name":"subrip","tags":{"language":"tur"}},
              {"index":7,"codec_type":"subtitle","codec_name":"subrip","tags":{"language":"ger"}}
            ],"format":{"size":"6400000000","duration":"3540.5","tags":{"title":"The Crown"}}}
        """.trimIndent()
        val media = assertNotNull(parseProbeOutput(json))
        assertEquals(3840, media.width); assertEquals(2160, media.height); assertEquals("hevc", media.codec)
        assertEquals(6_400_000_000L, media.sizeBytes); assertEquals(3540.5, media.durationSeconds); assertEquals("The Crown", media.contentTitle)
        assertEquals(listOf("eng", "tur"), media.audioLanguages)
        assertEquals(listOf("tur", "deu"), media.subtitleLanguages)
        // und survives only when no audio stream names a language; a video-only container has no lists at all.
        val untagged = assertNotNull(parseProbeOutput("""{"streams":[{"codec_type":"video","codec_name":"h264","width":1280,"height":720},{"codec_type":"audio","codec_name":"aac"}],"format":{}}"""))
        assertEquals(listOf("und"), untagged.audioLanguages)
        assertEquals(emptyList(), untagged.subtitleLanguages)
        assertNull(parseProbeOutput("""{"streams":[{"codec_type":"audio","codec_name":"aac","tags":{"language":"eng"}}],"format":{}}"""))
        assertNull(parseProbeOutput("not json"))
    }

    @Test fun `reads actual video dimensions and size with required headers`() = runBlocking {
        val headers = AtomicReference<String>()
        withServer { server, url ->
            val bytes = javaClass.getResourceAsStream("/verification/short-video.mp4")!!.use { it.readBytes() }
            server.createContext("/video") { exchange ->
                headers.set(exchange.requestHeaders.getFirst("Referer"))
                exchange.responseHeaders.add("Content-Type", "video/mp4")
                exchange.sendResponseHeaders(200, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            }
            val stream = StreamItem(name = "Provider [2160p HLS]", addonName = "Test", addonId = "test", url = "$url/video",
                behaviorHints = StreamBehaviorHints(videoSize = 100_000_000_000, proxyHeaders = StreamProxyHeaders(request = mapOf("Referer" to "https://example.invalid/"))))
            val verified = StreamSourceVerifier.verify(stream, StreamVerificationContext("movie", "test1", listOf("Example Movie"), 2024))
            assertNotNull(verified)
            assertEquals(1280, verified.verifiedMedia?.width)
            assertEquals(720, verified.verifiedMedia?.height)
            assertEquals(bytes.size.toLong(), verified.verifiedMedia?.sizeBytes)
            assertEquals("https://example.invalid/", headers.get())
            assertEquals("Provider [1280×720]", verified.verifiedDisplayLabel)
            assertEquals("Provider [2160p HLS]", verified.streamLabel) // Download refresh keeps the provider's stable identity.
        }
    }

    @Test fun `rejects HTTP error and HTML masquerading as a movie`() = runBlocking {
        withServer { server, url ->
            server.createContext("/error") { it.sendResponseHeaders(500, -1); it.close() }
            server.createContext("/html") { exchange ->
                val bytes = "<html>Access denied</html>".toByteArray()
                exchange.sendResponseHeaders(200, bytes.size.toLong()); exchange.responseBody.use { it.write(bytes) }
            }
            for (path in listOf("error", "html")) assertNull(StreamSourceVerifier.verify(
                StreamItem(name = "Fake 4K", addonName = "Test", addonId = "test", url = "$url/$path"),
                StreamVerificationContext("movie", "test2", listOf("Example Movie"), 2024)))
        }
    }

    @Test fun `rejects actual video for another title or incompatible runtime`() = runBlocking {
        withServer { server, url ->
            val bytes = javaClass.getResourceAsStream("/verification/short-video.mp4")!!.use { it.readBytes() }
            server.createContext("/video") { exchange -> exchange.sendResponseHeaders(200, bytes.size.toLong()); exchange.responseBody.use { it.write(bytes) } }
            val stream = StreamItem(addonName = "Test", addonId = "test", url = "$url/video")
            assertNull(StreamSourceVerifier.verify(stream, StreamVerificationContext("movie", "wrongtitle", listOf("Other Movie"), 2024)))
            assertNull(StreamSourceVerifier.verify(stream, StreamVerificationContext("movie", "wrongruntime", listOf("Example Movie"), 2024, runtimeMinutes = 120)))
        }
    }

    private suspend fun withServer(block: suspend (HttpServer, String) -> Unit) {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val executor = Executors.newCachedThreadPool()
        server.executor = executor
        server.start()
        try { block(server, "http://127.0.0.1:${server.address.port}") } finally { server.stop(0); executor.shutdownNow() }
    }
}
