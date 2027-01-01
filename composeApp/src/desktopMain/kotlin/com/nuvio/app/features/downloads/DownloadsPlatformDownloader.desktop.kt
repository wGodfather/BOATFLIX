package com.nuvio.app.features.downloads

import com.nuvio.app.core.diagnostics.DesktopDiagnosticsLog
import com.nuvio.app.core.diagnostics.redactLogLine
import com.nuvio.app.core.i18n.localizedDownloadIncompleteSize
import com.nuvio.app.core.storage.DesktopStorage
import com.nuvio.app.features.p2p.P2pStreamingEngine
import com.nuvio.app.features.p2p.P2pStreamingState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.download_failed
import nuvio.composeapp.generated.resources.downloads_error_stalled
import nuvio.composeapp.generated.resources.v151_dwn_torrent_not_opened
import org.jetbrains.compose.resources.getString
import java.awt.Desktop
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.ByteBuffer
import java.time.Duration
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicBoolean
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.io.path.createDirectories

private val desktopDownloadHttpClient: HttpClient = HttpClient.newBuilder()
    .connectTimeout(Duration.ofSeconds(60))
    .followRedirects(HttpClient.Redirect.NORMAL)
    .build()

internal actual object DownloadsPlatformDownloader {
    private val downloadsDir: File
        get() = File(DesktopStorage.rootDir.resolve("downloads").also { it.createDirectories() }.toUri())

    /**
     * Where [item] is saved: the folder chosen when it was added, else the app's own folder. A
     * chosen folder is never created here; the repository fails a download whose folder is gone.
     */
    private fun directoryOf(item: DownloadItem): File = item.downloadDirectory?.let(::File) ?: downloadsDir

    /**
     * A record still Downloading at load time was interrupted by the app closing (a pause is stored
     * as Paused): it stays Downloading, so the repository starts it again and the transfer resumes
     * its partial file (HTTP range request, torrent identity check, HLS checkpoint).
     */
    actual fun restoreItem(item: DownloadItem): DownloadItem = restoreDesktopDownloadItem(item, directoryOf(item))

    actual fun start(
        request: DownloadPlatformRequest,
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
        onSuccess: (localFileUri: String, totalBytes: Long?) -> Unit,
        onFailure: (message: String) -> Unit,
        onPaused: () -> Unit,
    ): DownloadsTaskHandle {
        val job = SupervisorJob()
        val scope = CoroutineScope(job + Dispatchers.IO)

        // ATOMIC: a job cancelled before its first dispatch would never run its body, so the pause would
        // never be reported and the download would keep its slot for good.
        @OptIn(DelicateCoroutinesApi::class, ExperimentalCoroutinesApi::class)
        scope.launch(start = CoroutineStart.ATOMIC) {
            try {
                when {
                    request.isP2pDownload -> {
                        downloadViaTorrServer(
                            request = request,
                            downloadsDir = directoryOf(request.item),
                            onProgress = onProgress,
                            onSuccess = onSuccess,
                        )
                    }
                    request.isHlsDownload -> {
                        downloadHlsWithSourceRefresh(
                            request = request,
                            downloadsDir = directoryOf(request.item),
                            onProgress = onProgress,
                            onSuccess = onSuccess,
                        )
                    }
                    else -> {
                        downloadViaHttp(
                            request = request,
                            downloadsDir = directoryOf(request.item),
                            onProgress = onProgress,
                            onSuccess = onSuccess,
                        )
                    }
                }
            } catch (error: CancellationException) {
                onPaused()
                throw error
            } catch (error: Throwable) {
                if (!isActive) {
                    // The pause interrupted a blocking read; the IOException it raised is not a failure.
                    onPaused()
                    throw CancellationException("Download paused").apply { initCause(error) }
                }
                // The file name is usually the title of what is watched.
                val detail = "${error.javaClass.simpleName}: ${error.message}".replace(request.destinationFileName, "<file>")
                DesktopDiagnosticsLog.append(
                    "downloads.log",
                    redactLogLine("Download ${request.item.id} failed: $detail", System.getProperty("user.home")),
                )
                // Not cancellable: a pause at this very moment must not lose the report. The checks of an
                // HLS transfer describe the playlist, which says nothing to the viewer.
                val message = withContext(NonCancellable) {
                    if (request.isHlsDownload && error is IllegalStateException) getString(Res.string.download_failed)
                    else downloadFailureMessage(error)
                }
                onFailure(message)
            }
        }

        return DesktopDownloadsTaskHandle(job)
    }

    actual fun removeFile(localFileUri: String?): Boolean {
        if (localFileUri.isNullOrBlank()) return false
        val file = localFileUri.toLocalFileOrNull() ?: return false
        runCatching { DownloadSubtitleStorage(localFileUri).remove() }
        return runCatching { file.delete() }.getOrDefault(false)
    }

    actual fun removePartialFile(destinationFileName: String, directory: String?): Boolean =
        removeDownloadPartialFiles(directory?.let(::File) ?: downloadsDir, destinationFileName)

    actual fun removeLeftoverPartialFiles(currentItems: () -> List<DownloadItem>) {
        removeLeftoverDownloadPartials(
            directory = downloadsDir,
            storedRecords = { loadAllProfileDownloadRecords() },
            currentItems = currentItems,
            log = { line -> DesktopDiagnosticsLog.append("downloads.log", line) },
        )
    }

    actual fun resolveLocalFileUri(localFileUri: String?, destinationFileName: String): String? {
        localFileUri
            ?.toLocalFileOrNull()
            ?.takeIf { it.exists() }
            ?.let { return it.toURI().toString() }

        val fileName = destinationFileName.trim().takeIf { it.isNotBlank() }
            ?: localFileUri?.toLocalFileOrNull()?.name?.takeIf { it.isNotBlank() }
            ?: return null
        return File(downloadsDir, fileName).takeIf { it.exists() }?.toURI()?.toString()
    }

    actual fun openDownloadsDirectory(): Boolean {
        // The folder new downloads go to. A chosen folder that is gone is reported, not replaced.
        val directory = DownloadsSettingsRepository.current().downloadFolder?.let(::File) ?: downloadsDir
        if (!directory.isDirectory) return false
        val desktop = runCatching { Desktop.getDesktop() }.getOrNull()

        if (desktop != null && Desktop.isDesktopSupported() && desktop.isSupported(Desktop.Action.OPEN)) {
            val opened = runCatching { desktop.open(directory) }.isSuccess
            if (opened) return true
        }

        return openDirectoryWithPlatformCommand(directory)
    }

    private suspend fun downloadViaTorrServer(
        request: DownloadPlatformRequest,
        downloadsDir: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
        onSuccess: (localFileUri: String, totalBytes: Long?) -> Unit,
    ) {
        P2pStreamingEngine.incrementActiveDownloads()
        try {
            // Playback and downloads share the bundled TorrServer and the connection: while a P2P
            // stream plays, the download releases its torrent and waits, then resumes its partial file.
            runYieldingToPlayback(
                playbackActive = P2pStreamingEngine.state.map { it is P2pStreamingState.Streaming },
                onWaiting = request.onWaitingForPlayback,
            ) {
                transferViaTorrServer(request, downloadsDir, onProgress, onSuccess)
            }
        } finally {
            P2pStreamingEngine.decrementActiveDownloads()
        }
    }

    private suspend fun CoroutineScope.transferViaTorrServer(
        request: DownloadPlatformRequest,
        downloadsDir: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
        onSuccess: (localFileUri: String, totalBytes: Long?) -> Unit,
    ) {
        val destination = File(downloadsDir, request.destinationFileName)
        val tempFile = File(downloadsDir, "${request.destinationFileName}.part")
        var torrentHash: String? = null

        try {
            P2pStreamingEngine.ensureTorrServerRunning()

            val magnet = if (request.sourceUrl.startsWith("magnet:", ignoreCase = true)) {
                request.sourceUrl
            } else {
                request.p2pInfoHash?.let { P2pStreamingEngine.buildP2pMagnet(it, request.p2pTrackers) }
                    ?: error("Missing magnet or infoHash for torrent download")
            }

            torrentHash = P2pStreamingEngine.addTorrent(magnet, request.destinationFileName)
                ?: error(getString(Res.string.v151_dwn_torrent_not_opened))

            val fileIdx = P2pStreamingEngine.resolveTorrentFileIndex(
                hash = torrentHash,
                requestedIdx = request.p2pFileIdx,
                filename = request.p2pFilename,
                season = request.item.seasonNumber,
                episode = request.item.episodeNumber,
            )

            val streamUrl = P2pStreamingEngine.getTorrentStreamUrl(torrentHash, fileIdx)
            val files = P2pStreamingEngine.torrentFiles(torrentHash)
            val selected = files.singleOrNull { it.id == fileIdx }
                ?: error(getString(Res.string.v151_dwn_torrent_not_opened))
            request.onTorrentFileSelected(TorrentDownloadSelection(selected.path, fileIdx - 1, selected.length,
                files.sumOf { it.length }.takeIf { it > 0 }))
            bindTorrentDownloadPartial(tempFile,
                "v1:$torrentHash:$fileIdx:${request.item.seasonNumber}:${request.item.episodeNumber}")

            streamHttpToFile(
                url = streamUrl,
                headers = emptyMap(),
                tempFile = tempFile,
                destination = destination,
                onProgress = { bytes, total ->
                    check(total == null || selected.length <= 0 || total == selected.length) {
                        "Torrent response size does not match the selected episode file"
                    }
                    check(selected.length <= 0 || bytes <= selected.length) { "Torrent response exceeds the selected file" }
                    onProgress(bytes, total ?: selected.length.takeIf { it > 0 })
                },
                onSuccess = { uri, total ->
                    check(selected.length <= 0 || total == selected.length) { localizedDownloadIncompleteSize() }
                    onSuccess(uri, total)
                },
            )
        } finally {
            withContext(NonCancellable) {
                torrentHash?.let { hash -> runCatching { P2pStreamingEngine.dropTorrent(hash) } }
            }
        }
    }

    private suspend fun CoroutineScope.downloadViaHttp(
        request: DownloadPlatformRequest,
        downloadsDir: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
        onSuccess: (localFileUri: String, totalBytes: Long?) -> Unit,
    ) {
        val destination = File(downloadsDir, request.destinationFileName)
        val tempFile = File(downloadsDir, "${request.destinationFileName}.part")

        streamHttpToFile(
            url = request.sourceUrl,
            headers = request.sourceHeaders,
            tempFile = tempFile,
            destination = destination,
            onProgress = onProgress,
            onSuccess = onSuccess,
        )
    }

    private suspend fun CoroutineScope.streamHttpToFile(
        url: String,
        headers: Map<String, String>,
        tempFile: File,
        destination: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
        onSuccess: (localFileUri: String, totalBytes: Long?) -> Unit,
    ) {
        var resumeFromBytes = tempFile.takeIf { it.exists() }?.length()?.coerceAtLeast(0L) ?: 0L
        var attemptedRangeRequest = resumeFromBytes > 0L
        var response = sendDownloadRequest(url, headers, if (attemptedRangeRequest) resumeFromBytes else null)

        if (attemptedRangeRequest && response.statusCode() == 416) {
            response.body().close()
            tempFile.delete()
            resumeFromBytes = 0L
            attemptedRangeRequest = false
            response = sendDownloadRequest(url, headers, null)
        }

        if (response.statusCode() !in 200..299) {
            response.body().close()
            error("Download failed with HTTP ${response.statusCode()}")
        }

        val isPartialResume = attemptedRangeRequest && response.statusCode() == 206 && resumeFromBytes > 0L
        val appendToTemp = isPartialResume
        val startingBytes = if (appendToTemp) resumeFromBytes else 0L
        if (!appendToTemp && tempFile.exists()) {
            tempFile.delete()
        }

        val totalBytes = resolveTotalBytes(
            startingBytes = startingBytes,
            isPartialResume = isPartialResume,
            contentRangeHeader = response.headers().firstValue("Content-Range").orElse(null),
            contentLength = response.headers().firstValue("Content-Length").orElse(null)?.toLongOrNull(),
        )
        val remainingBytes = totalBytes?.minus(startingBytes)
        if (!hasRoomForDownload(tempFile.absoluteFile.parentFile?.usableSpace ?: 0L, remainingBytes)) {
            response.body().close()
            error(notEnoughSpaceMessage(remainingBytes ?: 0L))
        }
        var downloadedBytes = startingBytes
        onProgress(downloadedBytes, totalBytes)
        var lastProgressAt = System.nanoTime()

        response.body().use { input ->
            FileOutputStream(tempFile, appendToTemp).use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    ensureActive()
                    // A torrent stream delivers whole pieces, so this read can block for minutes.
                    // Pausing interrupts it instead of waiting for the next piece; the closed-stream
                    // IOException that follows is the cancellation, not a failure. A read that gets
                    // no byte for DownloadStallTimeoutMs is interrupted the same way and fails the attempt.
                    val readStartedAtMs = System.nanoTime() / 1_000_000L
                    val read = try {
                        withTimeout(DownloadStallTimeoutMs) { runInterruptible { input.read(buffer) } }
                    } catch (error: TimeoutCancellationException) {
                        ensureActive()
                        // An IllegalStateException with a localized text reaches the viewer as it is.
                        throw IllegalStateException(downloadStalledMessage())
                    } catch (error: IOException) {
                        ensureActive()
                        if (isDownloadStalled(readStartedAtMs, System.nanoTime() / 1_000_000L)) {
                            throw IllegalStateException(downloadStalledMessage())
                        }
                        throw error
                    }
                    if (read <= 0) break
                    output.write(buffer, 0, read)
                    downloadedBytes += read.toLong()
                    val now = System.nanoTime()
                    if (now - lastProgressAt >= 250_000_000L) {
                        onProgress(downloadedBytes, totalBytes)
                        lastProgressAt = now
                    }
                }
                output.flush()
            }
        }

        if (totalBytes != null && downloadedBytes != totalBytes) {
            error(localizedDownloadIncompleteSize())
        }

        if (destination.exists()) {
            destination.delete()
        }
        if (!tempFile.renameTo(destination)) {
            tempFile.copyTo(destination, overwrite = true)
            tempFile.delete()
        }

        val finalSize = destination.length()
        onSuccess(destination.toURI().toString(), totalBytes ?: finalSize)
    }

    internal suspend fun CoroutineScope.downloadHlsWithSourceRefresh(
        request: DownloadPlatformRequest,
        downloadsDir: File,
        onProgress: (Long, Long?) -> Unit,
        onSuccess: (String, Long?) -> Unit,
    ) {
        try {
            downloadViaHls(request, downloadsDir, onProgress, onSuccess)
        } catch (error: HlsDownloadFailure) {
            if (error.httpStatus !in listOf(403, 404)) throw error
            val refreshed = request.refreshHlsSource?.invoke() ?: throw error
            ensureActive()
            downloadViaHls(refreshed, downloadsDir, onProgress, onSuccess, verifyResumeSegment = true)
        }
    }

    internal suspend fun CoroutineScope.downloadViaHls(
        request: DownloadPlatformRequest,
        downloadsDir: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
        onSuccess: (localFileUri: String, totalBytes: Long?) -> Unit,
        verifyResumeSegment: Boolean = true,
    ) {
        val destination = File(downloadsDir, request.destinationFileName)
        val tempFile = File(downloadsDir, "${request.destinationFileName}.part")
        val stateFile = File(downloadsDir, "${request.destinationFileName}.hls_state")

        var currentUrl = request.sourceUrl
        var playlistText = fetchText(currentUrl, request.sourceHeaders, "HLS playlist")

        if (playlistText.contains("#EXT-X-STREAM-INF")) {
            val variants = parseHlsMasterPlaylist(playlistText, currentUrl)
            val bestVariant = variants.maxByOrNull { it.bandwidth }
                ?: error("No valid HLS stream variants found")
            currentUrl = bestVariant.uri
            playlistText = fetchText(currentUrl, request.sourceHeaders, "HLS media playlist")
        }

        val segments = parseHlsMediaPlaylist(playlistText, currentUrl)
        if (segments.isEmpty()) {
            error("No segments found in HLS playlist")
        }

        var startSegmentIndex = 0
        if (tempFile.exists() && stateFile.exists()) {
            val savedIdx = stateFile.readText().trim().toIntOrNull()
            if (verifyResumeSegment) {
                check(savedIdx != null && savedIdx in segments.indices) {
                    "HLS playlist changed; partial download preserved. Start a new download for this source."
                }
            }
            if (savedIdx != null && savedIdx in segments.indices) {
                startSegmentIndex = savedIdx + 1
            }
        }

        check(!verifyResumeSegment || !tempFile.exists() || tempFile.length() == 0L || startSegmentIndex > 0) {
            "HLS resume checkpoint missing; partial download preserved."
        }

        if (verifyResumeSegment && startSegmentIndex > 0) {
            val previous = segments[startSegmentIndex - 1]
            val raw = fetchBytes(previous.uri, request.sourceHeaders, "HLS resume verification")
            val expected = previous.keyInfo?.let { key ->
                HlsSegmentCipher(key, fetchBytes(key.uri, request.sourceHeaders, "HLS encryption key"))
                    .decrypt(raw, previous.sequenceNumber)
            } ?: raw
            val matches = tempFile.length() >= expected.size && RandomAccessFile(tempFile, "r").use { file ->
                file.seek(file.length() - expected.size)
                val actual = ByteArray(expected.size)
                file.readFully(actual)
                actual.contentEquals(expected)
            }
            check(matches) { "HLS source changed; partial download preserved. Start a new download for this source." }
        }

        if (startSegmentIndex == 0 && tempFile.exists()) {
            tempFile.delete()
        }

        var downloadedBytes = tempFile.takeIf { it.exists() }?.length() ?: 0L
        val totalSegments = segments.size
        var activeCipher: HlsSegmentCipher? = null

        FileOutputStream(tempFile, startSegmentIndex > 0).use { output ->
            for (idx in startSegmentIndex until totalSegments) {
                ensureActive()
                val segment = segments[idx]

                if (segment.keyInfo == null) {
                    activeCipher = null
                } else if (segment.keyInfo != activeCipher?.keyInfo) {
                    val keyBytes = fetchBytes(segment.keyInfo.uri, request.sourceHeaders, "HLS encryption key")
                    activeCipher = HlsSegmentCipher(segment.keyInfo, keyBytes)
                }

                val rawBytes = fetchBytes(segment.uri, request.sourceHeaders, "HLS segment $idx")
                ensureActive()

                val finalBytes = if (activeCipher != null) {
                    activeCipher.decrypt(rawBytes, segment.sequenceNumber)
                } else {
                    rawBytes
                }

                output.write(finalBytes)
                output.flush()
                downloadedBytes += finalBytes.size
                stateFile.writeText(idx.toString())

                val avgSegmentBytes = downloadedBytes / (idx + 1)
                val estimatedTotalBytes = avgSegmentBytes * totalSegments
                onProgress(downloadedBytes, estimatedTotalBytes)
            }
            output.flush()
        }

        if (destination.exists()) {
            destination.delete()
        }
        if (!tempFile.renameTo(destination)) {
            tempFile.copyTo(destination, overwrite = true)
            tempFile.delete()
        }
        stateFile.delete()

        val finalSize = destination.length()
        onSuccess(destination.toURI().toString(), finalSize)
    }

    /** TorrServer answers only once the first piece is in; a pause must not wait for that (or 120 s). */
    private suspend fun sendDownloadRequest(
        url: String,
        headers: Map<String, String>,
        rangeStart: Long?,
    ): HttpResponse<java.io.InputStream> = runInterruptible(Dispatchers.IO) {
        sendDownloadRequestDirect(url, headers, rangeStart)
    }

    private fun sendDownloadRequestDirect(
        url: String,
        headers: Map<String, String>,
        rangeStart: Long?,
    ): HttpResponse<java.io.InputStream> {
        val builder = HttpRequest.newBuilder()
            .uri(URI(url))
            .timeout(Duration.ofSeconds(120))
            .GET()
        headers.forEach { (key, value) ->
            if (key.isNotBlank() && value.isNotBlank() && !key.equals("range", ignoreCase = true)) {
                builder.header(key, value)
            }
        }
        if (rangeStart != null && rangeStart > 0L) {
            builder.header("Range", "bytes=$rangeStart-")
        }
        return desktopDownloadHttpClient.send(builder.build(), HttpResponse.BodyHandlers.ofInputStream())
    }
}

private data class HlsVariant(val uri: String, val bandwidth: Long)

private fun parseHlsMasterPlaylist(content: String, baseUrl: String): List<HlsVariant> {
    val variants = mutableListOf<HlsVariant>()
    val lines = content.lines()
    var currentBandwidth = 0L

    for (line in lines) {
        val trimmed = line.trim()
        if (trimmed.startsWith("#EXT-X-STREAM-INF:")) {
            val bwMatch = Regex("""BANDWIDTH=(\d+)""").find(trimmed)
            currentBandwidth = bwMatch?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        } else if (trimmed.isNotEmpty() && !trimmed.startsWith("#")) {
            val resolvedUri = resolveHlsUri(baseUrl, trimmed)
            variants.add(HlsVariant(resolvedUri, currentBandwidth))
            currentBandwidth = 0L
        }
    }
    return variants
}

private data class HlsKeyInfo(val method: String, val uri: String, val iv: ByteArray?)

private data class HlsSegment(val uri: String, val sequenceNumber: Long, val keyInfo: HlsKeyInfo?)

private fun parseHlsMediaPlaylist(content: String, baseUrl: String): List<HlsSegment> {
    val segments = mutableListOf<HlsSegment>()
    val lines = content.lines()
    var currentKeyInfo: HlsKeyInfo? = null
    var seq = 0L

    val seqMatch = lines.firstOrNull { it.trim().startsWith("#EXT-X-MEDIA-SEQUENCE:") }
    if (seqMatch != null) {
        seq = seqMatch.substringAfter(':').trim().toLongOrNull() ?: 0L
    }

    for (line in lines) {
        val trimmed = line.trim()
        if (trimmed.startsWith("#EXT-X-KEY:")) {
            currentKeyInfo = parseHlsKey(trimmed, baseUrl)
        } else if (trimmed.isNotEmpty() && !trimmed.startsWith("#")) {
            val resolvedUri = resolveHlsUri(baseUrl, trimmed)
            segments.add(HlsSegment(resolvedUri, seq++, currentKeyInfo))
        }
    }
    return segments
}

private fun parseHlsKey(line: String, baseUrl: String): HlsKeyInfo? {
    val methodMatch = Regex("""METHOD=([A-Z0-9-]+)""").find(line) ?: return null
    val method = methodMatch.groupValues[1]
    if (method == "NONE") return null
    val uriMatch = Regex("""URI="([^"]+)"""").find(line) ?: return null
    val uri = resolveHlsUri(baseUrl, uriMatch.groupValues[1])
    val ivMatch = Regex("""IV=0x([0-9a-fA-F]+)""").find(line)
    val iv = ivMatch?.groupValues?.get(1)?.let { hexToBytes(it) }
    return HlsKeyInfo(method, uri, iv)
}

private fun resolveHlsUri(base: String, relative: String): String =
    try {
        URI(base).resolve(relative).toString()
    } catch (_: Exception) {
        relative
    }

private fun hexToBytes(hex: String): ByteArray {
    val clean = if (hex.length % 2 != 0) "0$hex" else hex
    val bytes = ByteArray(clean.length / 2)
    for (i in bytes.indices) {
        bytes[i] = clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
    }
    return bytes
}

private class HlsSegmentCipher(val keyInfo: HlsKeyInfo, private val keyBytes: ByteArray) {
    fun decrypt(encrypted: ByteArray, sequenceNumber: Long): ByteArray {
        if (keyInfo.method != "AES-128") return encrypted
        val iv = keyInfo.iv ?: ByteBuffer.allocate(16).apply {
            putLong(8, sequenceNumber)
        }.array()

        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        val keySpec = SecretKeySpec(keyBytes, "AES")
        val ivSpec = IvParameterSpec(iv)
        cipher.init(Cipher.DECRYPT_MODE, keySpec, ivSpec)
        return cipher.doFinal(encrypted)
    }
}

private suspend fun fetchText(url: String, headers: Map<String, String>, label: String): String =
    fetchBytes(url, headers, label).toString(Charsets.UTF_8)

private class HlsHttpFailure(val status: Int, val retryAfterMs: Long?) : IOException()

private class HlsDownloadFailure(message: String, val httpStatus: Int?) : IOException(message)

private suspend fun fetchBytes(url: String, headers: Map<String, String>, label: String): ByteArray {
    val maxAttempts = 5
    for (attempt in 1..maxAttempts) {
        currentCoroutineContext().ensureActive()
        try {
            val builder = HttpRequest.newBuilder()
                .uri(URI(url))
                .timeout(Duration.ofSeconds(60))
                .GET()
            headers.forEach { (k, v) -> if (k.isNotBlank() && v.isNotBlank()) builder.header(k, v) }
            val response = runInterruptible(Dispatchers.IO) {
                desktopDownloadHttpClient.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray())
            }
            if (response.statusCode() !in 200..299) {
                throw HlsHttpFailure(response.statusCode(), hlsRetryAfterMillis(
                    response.headers().firstValue("Retry-After").orElse(null),
                ))
            }
            if (response.body().isEmpty()) throw IOException("Empty response")
            return response.body()
        } catch (error: IOException) {
            val retryable = error !is HlsHttpFailure || error.status in listOf(408, 429, 500, 502, 503, 504)
            if (!retryable || attempt == maxAttempts) {
                // Avoid exposing signed source URLs or request headers in the UI.
                val reason = if (error is HlsHttpFailure) "HTTP ${error.status}" else error.javaClass.simpleName
                throw HlsDownloadFailure("Failed to download $label ($reason; $attempt attempts)",
                    (error as? HlsHttpFailure)?.status)
            }
            val backoffMs = 1_000L shl (attempt - 1)
            delay(maxOf(backoffMs, (error as? HlsHttpFailure)?.retryAfterMs ?: 0L))
        }
    }
    error("Unreachable HLS retry state")
}

internal fun hlsRetryAfterMillis(value: String?, nowEpochMs: Long = System.currentTimeMillis()): Long? {
    val trimmed = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val seconds = trimmed.toLongOrNull()
    val millis = if (seconds != null) {
        seconds.coerceIn(0, 120) * 1_000L
    } else {
        runCatching {
            ZonedDateTime.parse(trimmed, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() - nowEpochMs
        }.getOrNull() ?: return null
    }
    return millis.coerceIn(0, 120_000L)
}

/** A transfer that receives no byte for this long is stalled: its attempt fails (and may be retried). */
internal const val DownloadStallTimeoutMs = 3L * 60L * 1_000L

/** True once no byte has arrived since [lastByteAtMs] for [DownloadStallTimeoutMs] (monotonic clock). */
internal fun isDownloadStalled(lastByteAtMs: Long, nowMs: Long): Boolean =
    nowMs - lastByteAtMs >= DownloadStallTimeoutMs

private fun downloadStalledMessage(): String {
    val minutes = (DownloadStallTimeoutMs / 60_000L).toInt()
    return runCatching { runBlocking { getString(Res.string.downloads_error_stalled, minutes) } }
        .getOrDefault("No data arrived for $minutes minutes, so the download stopped. Check the connection or the source and try again.")
}

/**
 * An interrupted transfer stays Downloading (and restarts); other records are unchanged. A transfer that
 * finished while another profile was active could not record it: its complete file is in [directory]
 * without a partial file (giving it its final name is the last step), and is not downloaded again.
 */
internal fun restoreDesktopDownloadItem(item: DownloadItem, directory: File? = null): DownloadItem {
    if (item.status != DownloadStatus.Downloading) return item
    val file = directory?.let { File(it, item.fileName) }
    if (file == null || !file.isFile || file.length() <= 0L || File(directory, "${item.fileName}.part").exists()) {
        return item.copy(errorMessage = null)
    }
    return item.withoutSpeedSample().copy(
        status = DownloadStatus.Completed,
        localFileUri = file.toURI().toString(),
        downloadedBytes = file.length(),
        totalBytes = file.length(),
        errorMessage = null,
    )
}

/**
 * Deletes a download's partial file and its sidecars. A partial file the transfer has not released
 * yet (Windows refuses to delete an open file) leaves a removal marker, which the startup sweep
 * honours; a later successful call removes the marker again.
 */
internal fun removeDownloadPartialFiles(directory: File, destinationFileName: String): Boolean {
    val removed = listOf(".part", ".hls_state", ".part.torrent_identity")
        .map { suffix -> File(directory, destinationFileName + suffix) }
        .map { file -> !file.exists() || runCatching { file.delete() }.getOrDefault(false) || !file.exists() }
        .all { it }
    val marker = File(directory, destinationFileName + DownloadRemovalMarkerSuffix)
    if (removed) marker.delete() else runCatching { marker.createNewFile() }
    return removed
}

/**
 * The desktop startup sweep (see [selectLeftoverPartialFiles] for what qualifies). The directory
 * is listed before the records are read: a file created after the listing is no candidate, and a
 * listed file got its record (stored, or in memory) before it was created. Not recursive.
 */
internal fun removeLeftoverDownloadPartials(
    directory: File,
    storedRecords: () -> Pair<DownloadRecordsLoad, List<DownloadItem>>,
    currentItems: () -> List<DownloadItem>,
    nowEpochMs: Long = System.currentTimeMillis(),
    log: (String) -> Unit,
): List<String> {
    val listing = directory.listFiles().orEmpty().filter { it.isFile }
        .map { DownloadDirectoryFile(it.name, it.length(), it.lastModified()) }
    val (load, stored) = storedRecords()
    if (load == DownloadRecordsLoad.Failed) log("Leftover partial download sweep skipped: the downloads list could not be read")
    if (load == DownloadRecordsLoad.UnreadableBackup) {
        log("Leftover partial download sweep skipped: a copy of an unreadable downloads list is kept")
    }
    val failedBases = mutableSetOf<String>()
    val deleted = mutableListOf<String>()
    for (file in selectLeftoverPartialFiles(listing, stored + currentItems(), load, nowEpochMs)) {
        val base = downloadPartialBaseName(file.name) ?: continue
        if (file.name.endsWith(DownloadRemovalMarkerSuffix) && base in failedBases) continue
        if (runCatching { File(directory, file.name).delete() }.getOrDefault(false)) {
            deleted += file.name
            log("Removed leftover partial download ${file.name} (${file.sizeBytes} bytes)")
        } else {
            failedBases += base
            log("Could not remove leftover partial download ${file.name} (${file.sizeBytes} bytes)")
        }
    }
    return deleted
}

/**
 * Runs [transfer] while [playbackActive] is false. When playback starts, the running pass is
 * cancelled (its finally blocks release the torrent) and [onWaiting] reports the wait; once
 * playback ends a new pass resumes the partial file. A pass that finished is never repeated, a
 * failure is not a yield, and a cancellation of the caller (pause, remove) is never swallowed.
 */
internal suspend fun runYieldingToPlayback(
    playbackActive: Flow<Boolean>,
    onWaiting: (Boolean) -> Unit,
    transfer: suspend CoroutineScope.() -> Unit,
) {
    while (true) {
        if (playbackActive.first()) {
            onWaiting(true)
            playbackActive.first { !it }
            onWaiting(false)
        }
        val finished = supervisorScope {
            val completed = AtomicBoolean(false)
            val yieldRequested = AtomicBoolean(false)
            val pass = async {
                transfer(this)
                completed.set(true)
            }
            val watcher = launch {
                playbackActive.first { it }
                yieldRequested.set(true)
                pass.cancel()
            }
            try {
                pass.await()
                true
            } catch (error: Throwable) {
                if (completed.get()) return@supervisorScope true
                if (!yieldRequested.get()) throw error
                ensureActive()
                false
            } finally {
                watcher.cancel()
            }
        }
        if (finished) return
    }
}

private fun openDirectoryWithPlatformCommand(directory: File): Boolean {
    val osName = System.getProperty("os.name").orEmpty().lowercase()
    val command = when {
        osName.contains("mac") -> listOf("open", directory.absolutePath)
        osName.contains("win") -> listOf("explorer", directory.absolutePath)
        else -> listOf("xdg-open", directory.absolutePath)
    }
    return runCatching { ProcessBuilder(command).start() }.isSuccess
}

private class DesktopDownloadsTaskHandle(
    private val job: Job,
) : DownloadsTaskHandle {
    override fun cancel() {
        job.cancel()
    }
}

private fun String.toLocalFileOrNull(): File? =
    runCatching {
        if (startsWith("file:")) {
            File(URI(this))
        } else {
            File(this)
        }
    }.getOrNull()

private fun resolveTotalBytes(
    startingBytes: Long,
    isPartialResume: Boolean,
    contentRangeHeader: String?,
    contentLength: Long?,
): Long? {
    parseContentRangeTotal(contentRangeHeader)?.let { return it }
    val normalizedLength = contentLength?.takeIf { it > 0L } ?: return null
    return if (isPartialResume && startingBytes > 0L) {
        startingBytes + normalizedLength
    } else {
        normalizedLength
    }
}

private fun parseContentRangeTotal(headerValue: String?): Long? {
    val value = headerValue?.trim().orEmpty()
    if (value.isBlank()) return null
    val slashIndex = value.lastIndexOf('/')
    if (slashIndex == -1 || slashIndex == value.lastIndex) return null
    val totalPart = value.substring(slashIndex + 1).trim()
    if (totalPart == "*") return null
    return totalPart.toLongOrNull()?.takeIf { it > 0L }
}
