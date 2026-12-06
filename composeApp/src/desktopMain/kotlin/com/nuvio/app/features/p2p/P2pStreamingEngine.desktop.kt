package com.nuvio.app.features.p2p

import co.touchlab.kermit.Logger
import com.nuvio.app.core.diagnostics.DesktopDiagnosticsLog
import com.nuvio.app.core.diagnostics.redactLogLine
import com.nuvio.app.core.network.toUserMessage
import com.nuvio.app.core.i18n.localizedP2pMetadataUnavailable
import com.nuvio.app.core.i18n.localizedP2pUnknownTorrentError
import com.nuvio.app.core.storage.DesktopStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Duration
import java.util.Locale
import java.util.concurrent.TimeUnit

actual object P2pStreamingEngine {
    private val log = Logger.withTag("P2pStreamingEngine")
    private val _state = MutableStateFlow<P2pStreamingState>(P2pStreamingState.Idle)
    actual val state: StateFlow<P2pStreamingState> = _state.asStateFlow()
    private val _cacheState = MutableStateFlow(P2pCacheUiState(hasMeasurement = true))
    actual val cacheState: StateFlow<P2pCacheUiState> = _cacheState.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lifecycleLock = Any()
    private var statsJob: Job? = null
    private var cleanupJob: Job? = null
    private var currentHash: String? = null
    private var streamGeneration = 0L
    private val binary = TorrServerBinary(
        canRestart = { !hasActiveDownloads() && synchronized(lifecycleLock) { currentHash == null && torrentLeases.isEmpty() } },
    )
    private val api = TorrServerApi(binary)
    private val activeDownloadCount = java.util.concurrent.atomic.AtomicInteger(0)
    private val torrentLeases = mutableMapOf<String, Int>()
    // Verified torrents that stay added for a short time so that playback reuses them; guarded by lifecycleLock.
    private val verifiedTorrents = VerifiedTorrentKeeper()
    private var verifiedTorrentsJob: Job? = null

    internal fun incrementActiveDownloads() = activeDownloadCount.incrementAndGet()
    internal fun decrementActiveDownloads() = activeDownloadCount.decrementAndGet().coerceAtLeast(0)
    internal fun hasActiveDownloads(): Boolean = activeDownloadCount.get() > 0

    internal suspend fun ensureTorrServerRunning() = withContext(Dispatchers.IO) {
        binary.start()
    }

    internal suspend fun addTorrent(magnetLink: String, title: String? = null): String? {
        val hash = api.addTorrent(magnetLink, title) ?: return null
        synchronized(lifecycleLock) { torrentLeases[hash] = (torrentLeases[hash] ?: 0) + 1 }
        return hash
    }

    internal suspend fun resolveTorrentFileIndex(
        hash: String, requestedIdx: Int?, filename: String?, season: Int? = null, episode: Int? = null,
    ): Int = resolveFileIndex(hash, requestedIdx, filename, season, episode)

    internal fun getTorrentStreamUrl(torrentHash: String, fileIdx: Int): String =
        api.getStreamUrl(torrentHash, fileIdx)

    internal suspend fun dropTorrent(hash: String) {
        val shouldDrop = synchronized(lifecycleLock) {
            val count = ((torrentLeases[hash] ?: 1) - 1).coerceAtLeast(0)
            if (count == 0) torrentLeases.remove(hash) else torrentLeases[hash] = count
            count == 0 && currentHash != hash && hash !in verifiedTorrents
        }
        if (shouldDrop) api.dropTorrent(hash)
    }

    /**
     * A verification ended. A verified torrent stays added for a short time (see [VerifiedTorrentKeeper]):
     * TorrServer answers an add for a hash it already has with that torrent, so playing the source finds
     * its metadata and peers ready. It is dropped when its time is over, when more recent ones replace it,
     * when a torrent starts playing and when the server is stopped.
     */
    internal suspend fun releaseVerifiedTorrent(hash: String, keep: Boolean) {
        if (keep) {
            val evicted = synchronized(lifecycleLock) {
                verifiedTorrents.keep(hash, monotonicMillis()).also { startVerifiedTorrentsJobLocked() }
            }
            evicted.forEach { dropTorrentIfUnused(it) }
        }
        dropTorrent(hash)
    }

    private suspend fun dropKeptVerifiedTorrents() {
        synchronized(lifecycleLock) { verifiedTorrents.releaseAll() }.forEach { dropTorrentIfUnused(it) }
    }

    private suspend fun dropTorrentIfUnused(hash: String) {
        val unused = synchronized(lifecycleLock) {
            currentHash != hash && (torrentLeases[hash] ?: 0) == 0 && hash !in verifiedTorrents
        }
        if (unused) api.dropTorrent(hash)
    }

    // The caller holds lifecycleLock. Runs only while something is kept.
    private fun startVerifiedTorrentsJobLocked() {
        if (verifiedTorrentsJob?.isActive == true) return
        verifiedTorrentsJob = scope.launch {
            while (true) {
                delay(VERIFIED_TORRENT_CHECK_INTERVAL_MS)
                val (expired, kept) = synchronized(lifecycleLock) {
                    val overdue = verifiedTorrents.expire(monotonicMillis())
                    if (verifiedTorrents.isEmpty) verifiedTorrentsJob = null
                    overdue to verifiedTorrents.hashes
                }
                expired.forEach { dropTorrentIfUnused(it) }
                if (kept.isEmpty()) return@launch
                // TorrServer closes a torrent nobody reads after TorrentDisconnectTimeout (30 s, see
                // TorrServerSettings.kt); a status request moves that deadline.
                kept.forEach { api.getTorrentStats(it) }
            }
        }
    }

    private fun monotonicMillis(): Long = System.nanoTime() / 1_000_000L

    internal suspend fun torrentFiles(hash: String): List<VerifiedTorrentFile> =
        api.getTorrentStats(hash)?.files.orEmpty().map { VerifiedTorrentFile(it.id, it.path, it.length) }

    internal fun buildP2pMagnet(infoHash: String, extraTrackers: List<String>): String =
        buildMagnetUri(infoHash, extraTrackers)

    init {
        Runtime.getRuntime().addShutdownHook(
            Thread {
                runCatching {
                    runBlocking { stopStreamNow(stopBinary = true) }
                }
                // The application is exiting: downloads and verifications end with it, and the
                // server outlives players, so it must not be left running even if they were active.
                runCatching { binary.stop() }
            }.apply {
                name = "nuvio-torrserver-shutdown"
            },
        )
    }

    actual suspend fun startStream(request: P2pStreamRequest): String = withContext(Dispatchers.IO) {
        stopStreamNow(stopBinary = false)
        val generation = nextStreamGeneration()
        _state.value = P2pStreamingState.Connecting()

        try {
            binary.start()
            ensureCurrentGeneration(generation)

            val magnetLink = buildMagnetUri(request.infoHash, request.trackers)
            log.d { "Starting stream: ${redactLogLine(magnetLink)}" }
            _state.value = P2pStreamingState.Connecting(phase = "add_magnet")

            val hash = api.addTorrent(magnetLink)
                ?: throw P2pStreamingException("Failed to add torrent")
            if (!attachTorrentIfCurrent(generation, hash)) {
                dropTorrentIfUnused(hash)
                throw CancellationException("P2P stream start was cancelled")
            }
            // Playback holds this torrent now; the other verified torrents kept for reuse go.
            scope.launch { dropKeptVerifiedTorrents() }

            _state.value = P2pStreamingState.Connecting(phase = "prepare_stream")
            val resolvedIdx = resolveFileIndex(
                hash = hash,
                requestedIdx = request.fileIdx,
                filename = request.filename,
                season = request.seasonNumber,
                episode = request.episodeNumber,
            )
            ensureCurrentGeneration(generation)

            val streamUrl = api.getStreamUrl(hash, resolvedIdx)
            log.d { "Stream URL: ${redactLogLine(streamUrl)}" }

            startStatsPolling(hash, generation)

            ensureCurrentGeneration(generation)
            _state.value = P2pStreamingState.Streaming(
                localUrl = streamUrl,
                downloadSpeed = 0,
                uploadSpeed = 0,
                peers = 0,
                seeds = 0,
                bufferProgress = 0f,
                totalProgress = 0f,
            )

            streamUrl
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isCurrentGeneration(generation)) {
                // The TorrServer / library text is only logged; the player shows localized text.
                log.w(e) { "Torrent stream start failed" }
                _state.value = P2pStreamingState.Error(
                    e.toUserMessage(localizedP2pUnknownTorrentError()) ?: localizedP2pUnknownTorrentError()
                )
            }
            throw e
        }
    }

    actual suspend fun clearCache(): P2pCacheClearResult = withContext(Dispatchers.IO) {
        check(_state.value !is P2pStreamingState.Connecting &&
            _state.value !is P2pStreamingState.Streaming) {
            "Torrent cache cannot be cleared during active playback"
        }
        _cacheState.value = _cacheState.value.copy(isClearing = true)
        try {
            stopStreamNow(stopBinary = true)
            // Disk caches live under torrserver/instances/<port>/cache (see TorrServerSettings.kt).
            val reclaimed = DesktopStorage.rootDir.resolve("torrserver/instances").toFile()
                .listFiles().orEmpty().map { it.resolve("cache") }.filter { it.isDirectory }
                .sumOf { cache -> cache.walkBottomUp().sumOf { if (it.isFile) it.length() else 0L }.also { cache.deleteRecursively() } }
            _cacheState.value = P2pCacheUiState(hasMeasurement = true)
            P2pCacheClearResult(
                reclaimedBytes = reclaimed,
                remainingBytes = 0L,
                protectedBytes = 0L,
            )
        } finally {
            _cacheState.value = _cacheState.value.copy(isClearing = false)
        }
    }

    actual fun stopStream() {
        scheduleStop(stopBinary = false)
    }

    actual fun shutdown() {
        scheduleStop(stopBinary = true)
    }

    private fun scheduleStop(stopBinary: Boolean) {
        val hash = detachActiveStream()
        val previousCleanup = cleanupJob
        cleanupJob = scope.launch {
            previousCleanup?.join()
            cleanupDetachedStream(hash, stopBinary)
        }
    }

    private suspend fun stopStreamNow(stopBinary: Boolean) {
        cleanupJob?.join()
        val hash = detachActiveStream()
        cleanupDetachedStream(hash, stopBinary)
    }

    private fun detachActiveStream(): String? {
        val detached = synchronized(lifecycleLock) {
            streamGeneration += 1
            val hash = currentHash
            val job = statsJob
            currentHash = null
            statsJob = null
            hash to job
        }
        detached.second?.cancel()
        _state.value = P2pStreamingState.Idle
        return detached.first
    }

    private suspend fun cleanupDetachedStream(hash: String?, stopBinary: Boolean) {
        hash?.let {
            try {
                dropTorrentIfUnused(it)
            } catch (e: Exception) {
                log.w(e) { "Error dropping torrent" }
            }
        }

        if (stopBinary) dropKeptVerifiedTorrents()
        if (stopBinary && !hasActiveDownloads()) {
            try {
                binary.stop()
            } catch (e: Exception) {
                log.w(e) { "Error stopping TorrServer" }
            }
        }
        _cacheState.value = P2pCacheUiState(hasMeasurement = true)
    }

    private fun nextStreamGeneration(): Long =
        synchronized(lifecycleLock) {
            streamGeneration += 1
            streamGeneration
        }

    private fun attachTorrentIfCurrent(generation: Long, hash: String): Boolean =
        synchronized(lifecycleLock) {
            if (streamGeneration != generation) return@synchronized false
            currentHash = hash
            true
        }

    private fun isCurrentGeneration(generation: Long): Boolean =
        synchronized(lifecycleLock) { streamGeneration == generation }

    private fun ensureCurrentGeneration(generation: Long) {
        if (!isCurrentGeneration(generation)) {
            throw CancellationException("P2P stream start was cancelled")
        }
    }

    private fun buildMagnetUri(infoHash: String, extraTrackers: List<String>): String {
        val trackers = (DEFAULT_TRACKERS + extraTrackers).distinct()
        return buildP2pMagnetUri(infoHash, trackers)
    }

    private suspend fun resolveFileIndex(
        hash: String, requestedIdx: Int?, filename: String?, season: Int? = null, episode: Int? = null,
    ): Int {
        val deadline = System.currentTimeMillis() + 60_000L
        var files: List<TorrServerFile> = emptyList()

        while (System.currentTimeMillis() < deadline) {
            files = api.getTorrentStats(hash)?.files ?: emptyList()
            if (files.isNotEmpty()) break
            log.d { "Waiting for torrent metadata..." }
            delay(1_000L)
        }

        if (files.isEmpty()) {
            // A localized message (IllegalStateException), so the player shows it as is.
            error(localizedP2pMetadataUnavailable())
        }

        // TorrServer IDs are one-based; list order can differ from torrent order.
        return selectTorrentFile(
            files = files.map { TorrentSelectionFile(it.id - 1, it.path, it.length) },
            requestedIndex = requestedIdx,
            filename = filename,
            season = season,
            episode = episode,
        ).index + 1
    }

    private fun startStatsPolling(hash: String, generation: Long) {
        statsJob?.cancel()
        statsJob = scope.launch {
            while (isActive) {
                if (!isCurrentGeneration(generation)) return@launch
                try {
                    val stats = api.getTorrentStats(hash)
                    val currentState = _state.value
                    if (
                        stats != null &&
                        currentState is P2pStreamingState.Streaming &&
                        isCurrentGeneration(generation)
                    ) {
                        _state.value = currentState.copy(
                            downloadSpeed = stats.downloadSpeed,
                            uploadSpeed = stats.uploadSpeed,
                            peers = stats.peers,
                            seeds = stats.seeds,
                            bufferProgress = stats.preloadedBytes.fractionOf(stats.torrentSize),
                            totalProgress = stats.loadedSize.fractionOf(stats.torrentSize),
                            downloadedBytes = stats.loadedSize,
                            verifiedBytes = stats.loadedSize,
                            deliveredBytes = stats.preloadedBytes,
                        )
                        _cacheState.value = P2pCacheUiState(
                            usedBytes = stats.loadedSize,
                            protectedBytes = stats.preloadedBytes,
                            hasMeasurement = true,
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log.w(e) { "Stats polling error" }
                }
                delay(1_000L)
            }
        }
    }

    private const val VERIFIED_TORRENT_CHECK_INTERVAL_MS = 15_000L

    private val DEFAULT_TRACKERS = listOf(
        "udp://tracker.opentrackr.org:1337/announce",
        "udp://open.stealth.si:80/announce",
        "udp://exodus.desync.com:6969/announce",
        "udp://tracker.torrent.eu.org:451/announce",
    )

    internal class TorrServerBinary(
        private val preferredPort: Int = 8092,
        private val configDirectory: File = DesktopStorage.rootDir.resolve("torrserver").toFile(),
        // The user's P2P cache size and a higher peer limit (see TorrServerSettings.kt) for an instance directory.
        private val settingsJson: (File) -> String = { configDir ->
            P2pSettingsRepository.ensureLoaded()
            val settings = P2pSettingsRepository.uiState.value
            torrServerSettingsJson(settings.cacheSize, configDir.resolve("cache"), settings.enableUpload)
        },
        // Whether a running server may be restarted to apply changed settings (nothing is using it).
        private val canRestart: () -> Boolean = { true },
    ) {
        private val log = Logger.withTag("TorrServerBinary")
        private val healthClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(2))
            .build()
        private val lifecycleMutex = Mutex()
        @Volatile private var process: Process? = null
        @Volatile private var port: Int = preferredPort
        @Volatile private var launchedSettings: String? = null
        private var orphanCheckDone = false

        val baseUrl: String get() = "http://127.0.0.1:$port"
        internal val ownedProcessId: Long? get() = process?.takeIf { it.isAlive }?.pid()

        suspend fun start() = withContext(Dispatchers.IO) {
            lifecycleMutex.withLock { startLocked() }
        }

        private suspend fun startLocked() {
            if (isRunning()) {
                // The server outlives the player; settings.json is only read at launch, so a changed
                // P2P setting (cache size) restarts it once nothing is using it.
                val current = settingsJson(configDirectory.resolve("instances/$port"))
                if (current == launchedSettings || !canRestart()) {
                    log.d { "Owned TorrServer already running on port $port" }
                    return
                }
                log.d { "Restarting owned TorrServer to apply changed settings" }
            }

            stopOwnedProcess()
            terminateOrphanedServersOnce()
            // Never reuse or shut down Nuvio's server, or another BOATFLIX instance.
            // A busy preferred port gets a separate loopback port for this process.
            port = availableLoopbackPort(preferredPort)

            val binaryFile = resolveBinaryFile()
            if (!binaryFile.canExecute()) {
                binaryFile.setExecutable(true)
            }

            // bbolt locks config.db for the lifetime of the server. Different ports
            // must also have different databases, including an old server still
            // running directly in the storage root after an application upgrade.
            val configDir = configDirectory.resolve("instances/$port").also { it.mkdirs() }
            // Written on every launch: the user's P2P cache size and a higher peer limit (see TorrServerSettings.kt).
            val settings = settingsJson(configDir)
            configDir.resolve("settings.json").writeText(settings)
            launchedSettings = settings
            val processBuilder = ProcessBuilder(
                binaryFile.absolutePath,
                "--port",
                port.toString(),
                "--ip",
                "127.0.0.1",
                "--path",
                configDir.absolutePath,
            )
            processBuilder.directory(configDir)
            processBuilder.redirectErrorStream(true)

            log.d { "Starting owned TorrServer on port $port from ${binaryFile.absolutePath}" }
            process = processBuilder.start()

            val proc = process!!
            // Lets a later launch find this server if the application dies without stopping it.
            runCatching { configDir.resolve(PID_RECORD).writeText("${proc.pid()} ${ProcessHandle.current().pid()}") }
            Thread {
                try {
                    proc.inputStream.bufferedReader().forEachLine { raw ->
                        val line = redactLogLine(raw, System.getProperty("user.home"))
                        log.d { "[server] $line" }
                        DesktopDiagnosticsLog.append("torrserver.log", line)
                    }
                } catch (_: Exception) {
                }
            }.apply {
                name = "boatflix-torrserver-output"
                isDaemon = true
                start()
            }

            val deadline = System.currentTimeMillis() + STARTUP_TIMEOUT_MS
            while (System.currentTimeMillis() < deadline) {
                if (isRunning()) {
                    log.d { "TorrServer started successfully" }
                    return
                }
                if (!isProcessAlive(process)) {
                    val exitCode = process?.exitValue() ?: -1
                    process = null
                    throw P2pStreamingException("TorrServer process died on startup (exit code $exitCode)")
                }
                delay(HEALTH_CHECK_INTERVAL_MS)
            }

            stopOwnedProcess()
            throw P2pStreamingException("TorrServer failed to start within ${STARTUP_TIMEOUT_MS / 1000}s")
        }

        fun isRunning(): Boolean {
            if (process?.isAlive != true) return false
            return try {
                val request = HttpRequest.newBuilder(URI.create("$baseUrl/echo"))
                    .timeout(Duration.ofSeconds(5))
                    .GET()
                    .build()
                val response = healthClient.send(request, HttpResponse.BodyHandlers.discarding())
                response.statusCode() in 200..299 && process?.isAlive == true
            } catch (_: Exception) {
                false
            }
        }

        fun stop() = runBlocking(Dispatchers.IO) {
            lifecycleMutex.withLock { stopOwnedProcess() }
        }

        private fun stopOwnedProcess() {
            val proc = process ?: return
            configDirectory.resolve("instances/$port/$PID_RECORD").delete()
            if (!proc.isAlive) {
                process = null
                return
            }
            try {
                val request = HttpRequest.newBuilder(URI.create("$baseUrl/shutdown"))
                    .timeout(Duration.ofSeconds(5))
                    .GET()
                    .build()
                healthClient.send(request, HttpResponse.BodyHandlers.discarding())
            } catch (_: Exception) {
            }

            try {
                if (!proc.waitFor(3_000L, TimeUnit.MILLISECONDS) && isProcessAlive(proc)) {
                    proc.destroyForcibly()
                }
            } catch (_: Exception) {
                proc.destroyForcibly()
            }
            process = null
            log.d { "TorrServer stopped" }
        }

        /**
         * The server outlives players, so a killed or crashed application leaves it running. On the first
         * launch, terminate recorded servers whose owning application is gone and whose executable is the
         * binary we launch; never on a pid alone. Records of servers that are gone are removed.
         */
        private fun terminateOrphanedServersOnce() {
            if (orphanCheckDone) return
            orphanCheckDone = true
            val records = configDirectory.resolve("instances").listFiles().orEmpty()
                .map { it.resolve(PID_RECORD) }.filter { it.isFile }
            if (records.isEmpty()) return
            val binaryFile = runCatching { resolveBinaryFile() }.getOrNull() ?: return
            records.forEach { record ->
                runCatching {
                    val pids = record.readText().trim().split(' ').mapNotNull { it.toLongOrNull() }
                    val server = pids.getOrNull(0)?.let { ProcessHandle.of(it).orElse(null) }
                    val ownerAlive = pids.getOrNull(1)?.let { ProcessHandle.of(it).map(ProcessHandle::isAlive).orElse(false) } ?: false
                    when {
                        server == null || !server.isAlive -> record.delete()
                        isOrphanedTorrServer(true, server.info().command().orElse(null), binaryFile, ownerAlive) -> {
                            log.w { "Terminating orphaned TorrServer pid=${server.pid()}" }
                            server.destroyForcibly()
                            server.onExit().get(3, TimeUnit.SECONDS)
                            record.delete()
                        }
                        else -> Unit
                    }
                }
            }
        }

        private fun isProcessAlive(proc: Process?): Boolean =
            proc?.isAlive == true

        private fun resolveBinaryFile(): File {
            configuredBinaryPath()?.let { configured ->
                val file = File(configured)
                if (file.exists() && file.length() > 1024L) return file
                throw P2pStreamingException("Configured TorrServer binary was not found or invalid at ${file.absolutePath}")
            }

            val platform = DesktopTorrServerPlatform.current()
            localBinaryCandidates(platform)
                .firstOrNull { it.exists() && it.length() > 1024L }
                ?.let { return it }

            extractBundledBinary(platform)?.let { return it }

            throw P2pStreamingException(
                "TorrServer desktop binary not found for ${platform.resourceDir}. " +
                    "Set -Dnuvio.torrserver.binary=/absolute/path/to/TorrServer or " +
                    "NUVIO_TORRSERVER_BINARY, or bundle /torrserver/${platform.resourceDir}/${platform.binaryName}.",
            )
        }

        private fun configuredBinaryPath(): String? =
            System.getProperty("nuvio.torrserver.binary")
                ?.takeIf { it.isNotBlank() }
                ?: System.getenv("NUVIO_TORRSERVER_BINARY")?.takeIf { it.isNotBlank() }

        private fun localBinaryCandidates(platform: DesktopTorrServerPlatform): List<File> =
            listOf(
                DesktopStorage.rootDir.resolve("torrserver/bin/${platform.resourceDir}/${platform.binaryName}").toFile(),
                File("composeApp/build/native/torrserver/${platform.resourceDir}/${platform.binaryName}"),
                File("build/native/torrserver/${platform.resourceDir}/${platform.binaryName}"),
                File("composeApp/src/desktopMain/native/torrserver/${platform.resourceDir}/${platform.binaryName}"),
                File("composeApp/src/desktopMain/torrserver/${platform.resourceDir}/${platform.binaryName}"),
                File("composeApp/src/desktopMain/resources/torrserver/${platform.resourceDir}/${platform.binaryName}"),
                File("vendor/TorrServer/dist/${platform.distFileName}"),
                File("vendor/TorrServer/dist/${platform.binaryName}"),
            )

        private fun extractBundledBinary(platform: DesktopTorrServerPlatform): File? {
            val dir = DesktopStorage.rootDir.resolve("torrserver/bin/${platform.resourceDir}").toFile().apply { mkdirs() }
            val file = File(dir, platform.binaryName)
            if (file.exists() && file.length() > 1024L) {
                file.setExecutable(true)
                return file
            }
            val resource = "/torrserver/${platform.resourceDir}/${platform.binaryName}"
            val input = P2pStreamingEngine::class.java.getResourceAsStream(resource) ?: return null
            val tempFile = File(dir, "${platform.binaryName}.tmp")
            input.use { source ->
                tempFile.outputStream().use { target -> source.copyTo(target) }
            }
            runCatching {
                Files.move(
                    tempFile.toPath(),
                    file.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            }.getOrElse {
                Files.move(tempFile.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            file.setExecutable(true)
            return file
        }

        companion object {
            private const val STARTUP_TIMEOUT_MS = 15_000L
            private const val HEALTH_CHECK_INTERVAL_MS = 200L
            private const val PID_RECORD = "boatflix-torrserver.pid"
        }
    }

    private data class DesktopTorrServerPlatform(
        val resourceDir: String,
        val distFileName: String,
        val binaryName: String,
    ) {
        companion object {
            fun current(): DesktopTorrServerPlatform {
                val osName = System.getProperty("os.name").orEmpty().lowercase(Locale.ROOT)
                val arch = System.getProperty("os.arch").orEmpty().lowercase(Locale.ROOT)
                val os = when {
                    osName.contains("mac") -> DesktopTorrServerOs(resourceName = "macos", distName = "darwin")
                    osName.contains("win") -> DesktopTorrServerOs(resourceName = "windows", distName = "windows")
                    osName.contains("linux") -> DesktopTorrServerOs(resourceName = "linux", distName = "linux")
                    else -> throw P2pStreamingException("Unsupported desktop OS for TorrServer: $osName")
                }
                val archName = when (arch) {
                    "aarch64", "arm64" -> "arm64"
                    "amd64", "x86_64", "x64" -> "amd64"
                    "x86", "i386", "i686" -> "386"
                    else -> throw P2pStreamingException("Unsupported desktop architecture for TorrServer: $arch")
                }
                val extension = if (os.distName == "windows") ".exe" else ""
                return DesktopTorrServerPlatform(
                    resourceDir = "${os.resourceName}-$archName",
                    distFileName = "TorrServer-${os.distName}-$archName$extension",
                    binaryName = "TorrServer$extension",
                )
            }
        }
    }

    private data class DesktopTorrServerOs(
        val resourceName: String,
        val distName: String,
    )

    private data class TorrServerFile(
        val id: Int,
        val path: String,
        val length: Long,
    )

    private data class TorrServerStats(
        val downloadSpeed: Long,
        val uploadSpeed: Long,
        val peers: Int,
        val seeds: Int,
        val preloadedBytes: Long,
        val loadedSize: Long,
        val torrentSize: Long,
        val files: List<TorrServerFile>,
    )

    private class TorrServerApi(
        private val binary: TorrServerBinary,
    ) {
        private val log = Logger.withTag("TorrServerApi")
        private val json = Json { ignoreUnknownKeys = true }
        private val client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build()

        private val baseUrl: String get() = binary.baseUrl

        suspend fun addTorrent(magnetLink: String, title: String? = null): String? = withContext(Dispatchers.IO) {
            val body = buildJsonObject {
                put("action", "add")
                put("link", magnetLink)
                put("save_to_db", false)
                if (title != null) put("title", title)
            }

            try {
                val response = postJson("/torrents", body)
                if (response == null) {
                    log.e { "addTorrent failed" }
                    return@withContext null
                }
                val hash = response.stringOrNull("hash")
                log.d { "Torrent added: $hash" }
                hash?.takeIf { it.isNotBlank() }
            } catch (e: Exception) {
                log.e(e) { "addTorrent error" }
                null
            }
        }

        suspend fun getTorrentStats(hash: String): TorrServerStats? = withContext(Dispatchers.IO) {
            val body = buildJsonObject {
                put("action", "get")
                put("hash", hash)
            }

            try {
                val json = postJson("/torrents", body) ?: return@withContext null
                val files = json.arrayOrEmpty("file_stats").mapIndexed { index, file ->
                    val obj = file.jsonObject
                    TorrServerFile(
                        id = obj.intOrDefault("id", index + 1),
                        path = obj.stringOrNull("path").orEmpty(),
                        length = obj.longOrDefault("length", 0L),
                    )
                }

                TorrServerStats(
                    downloadSpeed = json.longOrDefault("download_speed", 0L),
                    uploadSpeed = json.longOrDefault("upload_speed", 0L),
                    peers = json.intOrDefault("active_peers", 0),
                    seeds = json.intOrDefault("connected_seeders", 0),
                    preloadedBytes = json.longOrDefault("preloaded_bytes", 0L),
                    loadedSize = json.longOrDefault("loaded_size", 0L),
                    torrentSize = json.longOrDefault("torrent_size", 0L),
                    files = files,
                )
            } catch (e: Exception) {
                log.w(e) { "getTorrentStats error" }
                null
            }
        }

        suspend fun dropTorrent(hash: String) = withContext(Dispatchers.IO) {
            val body = buildJsonObject {
                put("action", "drop")
                put("hash", hash)
            }

            try {
                postJson("/torrents", body)
                log.d { "Torrent dropped: $hash" }
            } catch (e: Exception) {
                log.w(e) { "dropTorrent error" }
            }
        }

        fun getStreamUrl(torrentHash: String, fileIdx: Int): String =
            buildTorrServerStreamUrl(baseUrl, torrentHash, fileIdx)

        private fun postJson(path: String, body: JsonObject): JsonObject? {
            val request = HttpRequest.newBuilder(URI.create("$baseUrl$path"))
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                .build()
            val response = client.send(request, HttpResponse.BodyHandlers.ofString())
            if (response.statusCode() !in 200..299) return null
            // TorrServer answers some actions -- "drop" among them -- with 2xx and an
            // empty body, which is not a JSON document. Parsing it threw on every
            // dropTorrent call. No body means no object to return.
            val raw = response.body().orEmpty()
            if (raw.isBlank()) return null
            return json.parseToJsonElement(raw).jsonObject
        }
    }

    private fun Long.fractionOf(total: Long): Float =
        if (total > 0L) (toDouble() / total.toDouble()).toFloat().coerceIn(0f, 1f) else 0f
}

internal data class VerifiedTorrentFile(val id: Int, val path: String, val length: Long)

/**
 * A recorded TorrServer may be terminated only when it is alive, the application that launched it is
 * gone (another running BOATFLIX instance keeps its server), and it runs exactly our binary.
 */
internal fun isOrphanedTorrServer(serverAlive: Boolean, serverCommand: String?, ourBinary: File, ownerAlive: Boolean): Boolean {
    if (!serverAlive || ownerAlive || serverCommand.isNullOrBlank()) return false
    return runCatching { Files.isSameFile(File(serverCommand).toPath(), ourBinary.toPath()) }.getOrDefault(false)
}

private fun JsonObject.stringOrNull(key: String): String? =
    this[key]?.jsonPrimitive?.contentOrNull

private fun JsonObject.intOrDefault(key: String, default: Int): Int =
    this[key]?.jsonPrimitive?.intOrNull ?: default

private fun JsonObject.longOrDefault(key: String, default: Long): Long =
    // TorrServer reports rate fields (download_speed/upload_speed) as floats, so
    // longOrNull returns null for them; fall back to the double value truncated.
    this[key]?.jsonPrimitive?.let { it.longOrNull ?: it.doubleOrNull?.toLong() } ?: default

private fun JsonObject.arrayOrEmpty(key: String): JsonArray =
    this[key]?.jsonArray ?: JsonArray(emptyList())
