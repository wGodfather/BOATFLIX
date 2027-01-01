package com.nuvio.app.features.player

import android.app.Application
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CompletableFuture
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The torrent engine answers a request at once and then sends nothing until the missing piece is there. */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class TorrentReadJumpTest {
    @Test
    fun theReadAheadFollowsAJumpAtOnce() = WaitingEngine().use { engine ->
        val readAhead = TorrentReadAhead(streamUrl = engine.url, metered = false)
        try {
            val player = readAhead.wrap { FileOfKnownLength() }
            player.createDataSource().open(DataSpec(Uri.parse(engine.url)))
            assertEquals(0L, engine.nextRequest())

            val jumpedTo = FILE_BYTES / 2
            player.createDataSource().open(DataSpec.Builder().setUri(engine.url).setPosition(jumpedTo).build())
            assertEquals(jumpedTo, engine.nextRequest())
        } finally {
            readAhead.close()
        }
    }

    @Test
    fun aWaitingReadOfThePlayerCanBeGivenUp() = WaitingEngine().use { engine ->
        val source = PlayerPlaybackNetworking.createHttpDataSourceFactory(useLongReadTimeout = true).createDataSource()
        source.open(DataSpec(Uri.parse(engine.url)))
        val failure = CompletableFuture<Throwable?>()
        thread(isDaemon = true) { failure.complete(runCatching { source.read(ByteArray(16), 0, 16) }.exceptionOrNull()) }

        assertNotNull(PlayerPlaybackNetworking.currentLoopbackCall()).cancel()

        assertTrue(failure.get(10, TimeUnit.SECONDS) is IOException)
        source.close()
    }

    private class FileOfKnownLength : DataSource {
        private var uri: Uri? = null

        override fun open(dataSpec: DataSpec): Long {
            uri = dataSpec.uri
            return FILE_BYTES - dataSpec.position
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int = length
        override fun getUri(): Uri? = uri
        override fun addTransferListener(transferListener: TransferListener) = Unit
        override fun close() = Unit
    }

    private class WaitingEngine : AutoCloseable {
        private val server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        private val connections = LinkedBlockingQueue<Socket>()
        private val positions = LinkedBlockingQueue<Long>()
        val url = "http://127.0.0.1:${server.localPort}/stream/token"

        init {
            thread(isDaemon = true) {
                while (!server.isClosed) {
                    val connection = runCatching { server.accept() }.getOrNull() ?: break
                    connections += connection
                    thread(isDaemon = true) { runCatching { answer(connection) } }
                }
            }
        }

        /** Where the next request starts to read. */
        fun nextRequest(): Long? = positions.poll(10, TimeUnit.SECONDS)

        private fun answer(connection: Socket) {
            val reader = connection.getInputStream().bufferedReader()
            val head = generateSequence { reader.readLine()?.takeIf(String::isNotEmpty) }.toList()
            val start = head.firstOrNull { it.startsWith("Range:", ignoreCase = true) }
                ?.substringAfter("bytes=")?.substringBefore('-')?.trim()?.toLongOrNull() ?: 0L
            connection.getOutputStream().apply {
                write(
                    (
                        "HTTP/1.1 206 Partial Content\r\nContent-Length: ${FILE_BYTES - start}\r\n" +
                            "Content-Range: bytes $start-${FILE_BYTES - 1}/$FILE_BYTES\r\n\r\n"
                        ).toByteArray(),
                )
                flush()
            }
            positions += start
        }

        override fun close() {
            server.close()
            connections.forEach { runCatching { it.close() } }
        }
    }

    private companion object {
        const val FILE_BYTES = 10L * 1024 * 1024 * 1024
    }
}
