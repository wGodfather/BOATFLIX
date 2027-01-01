package com.nuvio.app.features.downloads

import com.nuvio.app.core.storage.DesktopStorage
import com.nuvio.app.features.profiles.ProfileRepository
import com.sun.net.httpserver.HttpServer
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DownloadOutageTest {
    @get:Rule val temporary = TemporaryFolder()

    // Writes the stored download list, so it only runs on the test data directory.
    private val usesTestData = System.getProperty(DesktopStorage.DATA_DIR_PROPERTY) != null
    private val probe = DownloadsRepository.internetProbe
    private val probeInterval = DownloadsRepository.internetProbeIntervalMs

    @BeforeTest fun requireTestData() = assumeTrue(usesTestData)

    @AfterTest fun restore() {
        DownloadsRepository.internetProbe = probe
        DownloadsRepository.internetProbeIntervalMs = probeInterval
        if (!usesTestData) return
        DownloadsRepository.uiState.value.items.forEach { DownloadsRepository.cancelDownload(it.id) }
        DesktopStorage.store("nuvio_downloads").remove("downloads_${ProfileRepository.activeProfileId}")
        DownloadsRepository.onProfileChanged()
    }

    private suspend fun awaitItem(condition: (DownloadItem) -> Boolean): DownloadItem = withTimeout(30_000) {
        DownloadsRepository.uiState.first { state -> state.items.any(condition) }.items.first(condition)
    }

    @Test fun aDownloadWaitsForTheInternetAndThenGoesOnByItself() = runBlocking {
        val online = AtomicBoolean(false)
        val requests = AtomicInteger()
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.createContext("/") { exchange ->
            requests.incrementAndGet()
            val body = "whole film".toByteArray()
            if (online.get()) {
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            } else {
                exchange.sendResponseHeaders(503, -1)
                exchange.close()
            }
        }
        server.start()
        try {
            DownloadsRepository.internetProbe = { online.get() }
            DownloadsRepository.internetProbeIntervalMs = 50L
            val item = DownloadItem(
                id = "outage", contentType = "movie", parentMetaId = "tt1", parentMetaType = "movie", videoId = "tt1",
                title = "Film", streamTitle = "Film.2160p", providerName = "BOAT",
                sourceUrl = "http://127.0.0.1:${server.address.port}/film.mkv", fileName = "Film_outage.mkv",
                status = DownloadStatus.Paused, createdAtEpochMs = 1, updatedAtEpochMs = 1,
                downloadDirectory = temporary.newFolder().path,
            )
            DownloadsStorage.savePayload(ProfileRepository.activeProfileId, """{"items":[${Json.encodeToString(item)}]}""")
            DownloadsRepository.onProfileChanged()

            DownloadsRepository.resumeDownload(item.id)
            val waiting = awaitItem { it.waitingForInternet }
            assertEquals(DownloadStatus.Downloading, waiting.status, "it keeps its slot")
            assertEquals(1, requests.get(), "no attempt is spent while the internet is away")

            online.set(true)
            val completed = awaitItem { it.status == DownloadStatus.Completed }
            assertTrue(!completed.waitingForInternet)
            assertEquals(2, requests.get())
        } finally {
            server.stop(0)
        }
    }
}
