package com.nuvio.app.features.player

import android.net.Uri
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import com.nuvio.app.core.diagnostics.DiagLog
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.util.concurrent.atomic.AtomicLong

private const val TAG = "NuvioReadAhead"
private const val POLL_MS = 250L
private const val IDLE_CLOSE_MS = 5_000L
private const val CONNECT_TIMEOUT_MS = 10_000

// The engine waits up to 60 s for a missing piece before it closes a request.
private const val READ_TIMEOUT_MS = 65_000
private const val MAXIMUM_BACKOFF_MS = 5_000L

/**
 * Keeps the torrent engine downloading ahead of the player.
 *
 * The engine only schedules pieces while a reader is waiting for one. The player stops reading whenever its small,
 * memory bound buffer is full, so the engine fills one window, goes idle, tells its peers that it is no longer
 * interested and has to start cold when the player reaches the end of that window. With a high bitrate that is every
 * 20 to 35 seconds of film, and the player has only a few seconds in memory to bridge it: the picture freezes.
 *
 * This second reader stays [TORRENT_READ_AHEAD_SECONDS] of film ahead of the player's own reader on the same engine
 * stream and throws away what it reads. What it pulled in stays in the engine's file, so the distance between the two
 * readers is a buffer on storage, and the engine's cold starts happen where the viewer does not see them.
 */
@UnstableApi
internal class TorrentReadAhead(
    private val streamUrl: String,
    private val metered: Boolean,
) {
    private val readerPosition = AtomicLong(-1L)
    private val fileBytes = AtomicLong(-1L)
    private val durationMs = AtomicLong(-1L)

    @Volatile private var thread: Thread? = null
    @Volatile private var closed = false
    @Volatile private var connection: HttpURLConnection? = null

    /** The film's duration, once the player knows it: the distance is counted in seconds of film from then on. */
    fun onDuration(value: Long) {
        if (value > 0L) durationMs.set(value)
    }

    /** A factory whose sources report where the player reads on this stream. Other addresses pass through. */
    fun wrap(upstream: DataSource.Factory): DataSource.Factory =
        DataSource.Factory { TrackingDataSource(upstream.createDataSource()) }

    fun close() {
        closed = true
        thread?.interrupt()
        runCatching { connection?.disconnect() }
    }

    private fun onReaderOpened(position: Long, length: Long) {
        readerPosition.set(position)
        if (length > 0L) fileBytes.accumulateAndGet(position + length, ::maxOf)
        if (closed || thread != null) return
        synchronized(this) {
            if (closed || thread != null) return
            thread = Thread(::run, "torrent-read-ahead").apply {
                isDaemon = true
                priority = Thread.MIN_PRIORITY
                start()
            }
        }
    }

    private fun run() {
        val buffer = ByteArray(64 * 1024)
        var position = -1L
        var input: InputStream? = null
        var idleSinceMs = 0L
        var failures = 0
        var pulledBytes = 0L

        fun drop() {
            runCatching { input?.close() }
            runCatching { connection?.disconnect() }
            input = null
            connection = null
        }
        DiagLog.i(TAG, "started metered=$metered")
        try {
            while (!closed) {
                val lead = torrentReadAheadLeadBytes(fileBytes.get(), durationMs.get(), metered)
                val target = torrentReadAheadTarget(
                    readerPosition = readerPosition.get(),
                    pilotPosition = position.takeIf { it >= 0L },
                    fileBytes = fileBytes.get(),
                    leadBytes = lead,
                )
                if (target == null || target.position >= target.readUntil) {
                    // Nothing to pull in now. An idle request would keep one of the engine's few HTTP workers busy.
                    val nowMs = SystemClock.elapsedRealtime()
                    if (input != null) {
                        if (idleSinceMs == 0L) idleSinceMs = nowMs
                        if (nowMs - idleSinceMs > IDLE_CLOSE_MS) drop()
                    }
                    Thread.sleep(POLL_MS)
                    continue
                }
                idleSinceMs = 0L
                if (input == null || target.position != position) {
                    drop()
                    position = target.position
                    input = try {
                        open(position)
                    } catch (error: IOException) {
                        failures += 1
                        if (failures == 1) DiagLog.w(TAG, "open failed at $position: ${error.message}")
                        null
                    }
                    if (input == null) {
                        Thread.sleep(backoffMs(failures))
                        continue
                    }
                }
                val wanted = minOf(buffer.size.toLong(), target.readUntil - position).toInt()
                val read = try {
                    input!!.read(buffer, 0, wanted)
                } catch (_: IOException) {
                    -1
                }
                if (read > 0) {
                    position += read
                    pulledBytes += read
                    failures = 0
                } else {
                    // The engine closes a request whose piece did not arrive in time: ask again at the same place.
                    drop()
                    failures += 1
                    Thread.sleep(backoffMs(failures))
                }
            }
        } catch (_: InterruptedException) {
            // close()
        } finally {
            drop()
            DiagLog.i(TAG, "stopped pulledBytes=$pulledBytes position=$position")
        }
    }

    private fun backoffMs(failures: Int): Long = (500L * failures).coerceIn(500L, MAXIMUM_BACKOFF_MS)

    private fun open(position: Long): InputStream {
        val opened = PlayerPlaybackNetworking.openConnection(
            url = streamUrl,
            headers = emptyMap(),
            method = "GET",
            connectTimeoutMs = CONNECT_TIMEOUT_MS,
            readTimeoutMs = READ_TIMEOUT_MS,
            range = "bytes=$position-",
        )
        connection = opened
        val status = opened.responseCode
        val ranged = status == HttpURLConnection.HTTP_PARTIAL
        if (!ranged && !(status == HttpURLConnection.HTTP_OK && position == 0L)) {
            opened.disconnect()
            throw IOException("HTTP $status")
        }
        return opened.inputStream
    }

    private inner class TrackingDataSource(private val upstream: DataSource) : DataSource {
        private var tracked = false

        override fun addTransferListener(transferListener: TransferListener) {
            upstream.addTransferListener(transferListener)
        }

        override fun open(dataSpec: DataSpec): Long {
            val length = upstream.open(dataSpec)
            tracked = dataSpec.uri.toString() == streamUrl
            if (tracked) {
                val toEnd = dataSpec.length == C.LENGTH_UNSET.toLong() && length != C.LENGTH_UNSET.toLong()
                onReaderOpened(dataSpec.position, if (toEnd) length else -1L)
            }
            return length
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            val read = upstream.read(buffer, offset, length)
            if (tracked && read > 0) readerPosition.addAndGet(read.toLong())
            return read
        }

        override fun getUri(): Uri? = upstream.uri

        override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

        override fun close() {
            upstream.close()
        }
    }
}
