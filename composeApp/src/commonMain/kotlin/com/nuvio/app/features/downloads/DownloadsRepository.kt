package com.nuvio.app.features.downloads

import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.features.p2p.P2pSettingsRepository
import com.nuvio.app.features.player.addonSubtitleRequests
import com.nuvio.app.features.streams.StreamItem
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString

object DownloadsRepository {
    private const val PartialRemovalRetries = 5
    private const val PartialRemovalRetryDelayMs = 1_000L
    private val repositoryScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _uiState = MutableStateFlow(DownloadsUiState())
    val uiState: StateFlow<DownloadsUiState> = _uiState.asStateFlow()
    // Every change to the list goes through here; downloader callbacks run on several IO threads.
    private val itemsState = SerializedDownloadsState(_uiState)
    private val persistLock = SynchronizedObject()
    private var lastPersistAtEpochMs = 0L

    // Touched from the UI thread and from downloader callbacks on IO threads; the registry locks internally.
    private val attempts = DownloadAttemptRegistry()
    private var hasLoaded = false
    private var leftoverSweepStarted = false
    private var nextDownloadOrdinal = 0L

    fun ensureLoaded() {
        if (hasLoaded) return
        loadFromDisk()
    }

    fun onProfileChanged() {
        loadFromDisk()
    }

    fun clearLocalState() {
        attempts.detachAll().forEach(DownloadsTaskHandle::cancel)
        hasLoaded = false
        itemsState.set(emptyList())
        notifyLiveStatusPlatform()
    }

    fun findPlayableDownloadByVideoId(videoId: String?): DownloadItem? {
        ensureLoaded()
        val normalizedVideoId = videoId?.trim().orEmpty()
        if (normalizedVideoId.isBlank()) return null
        return _uiState.value.items.firstOrNull { item ->
            item.videoId == normalizedVideoId && item.hasPlayableLocalFile()
        }
    }

    fun findPlayableDownload(
        parentMetaId: String,
        seasonNumber: Int? = null,
        episodeNumber: Int? = null,
        videoId: String? = null,
    ): DownloadItem? {
        ensureLoaded()
        val items = _uiState.value.items
        val normalizedParentMetaId = parentMetaId.trim()

        findPlayableDownloadByVideoId(videoId)?.let { return it }

        return if (seasonNumber != null && episodeNumber != null) {
            items.firstOrNull { item ->
                item.parentMetaId == normalizedParentMetaId &&
                    item.seasonNumber == seasonNumber &&
                    item.episodeNumber == episodeNumber &&
                    item.hasPlayableLocalFile()
            }
        } else {
            items.firstOrNull { item ->
                item.parentMetaId == normalizedParentMetaId &&
                    item.seasonNumber == null &&
                    item.episodeNumber == null &&
                    item.hasPlayableLocalFile()
            }
        }
    }

    fun playableLocalFileUri(item: DownloadItem): String? {
        ensureLoaded()
        if (item.status != DownloadStatus.Completed) return null
        val resolvedUri = DownloadsPlatformDownloader.resolveLocalFileUri(
            localFileUri = item.localFileUri,
            destinationFileName = item.fileName,
        ) ?: return null

        if (resolvedUri != item.localFileUri) {
            mutateItem(item.id) { current ->
                if (current.fileName == item.fileName) {
                    current.copy(
                        localFileUri = resolvedUri,
                        updatedAtEpochMs = DownloadsClock.nowEpochMs(),
                    )
                } else {
                    current
                }
            }
        }

        return resolvedUri
    }

    fun enqueueFromStream(
        contentType: String,
        videoId: String,
        parentMetaId: String,
        parentMetaType: String,
        title: String,
        logo: String?,
        poster: String?,
        background: String?,
        seasonNumber: Int?,
        episodeNumber: Int?,
        episodeTitle: String?,
        episodeThumbnail: String?,
        stream: StreamItem,
        originalSource: StreamItem = stream,
    ): DownloadEnqueueResult {
        ensureLoaded()

        val isTorrent = stream.isTorrentStream || stream.p2pInfoHash != null
        val directUrl = stream.playableDirectUrl?.trim()?.takeIf { it.isNotBlank() }
        val isHls = !isTorrent && ((directUrl ?: stream.url).orEmpty().contains(".m3u8", ignoreCase = true))

        val sourceUrl = if (isTorrent) {
            if (!AppFeaturePolicy.p2pEnabled) {
                return DownloadEnqueueResult.UnsupportedFormat
            }
            P2pSettingsRepository.ensureLoaded()
            if (!P2pSettingsRepository.uiState.value.p2pEnabled) {
                P2pSettingsRepository.setP2pEnabled(true)
            }
            stream.torrentMagnetUri
                ?: stream.p2pInfoHash?.let { "magnet:?xt=urn:btih:$it" }
                ?: directUrl
                ?: return DownloadEnqueueResult.MissingUrl
        } else {
            directUrl ?: return DownloadEnqueueResult.MissingUrl
        }

        if (!isTorrent && !sourceUrl.isSupportedDownloadUrl()) {
            return DownloadEnqueueResult.UnsupportedFormat
        }

        val now = DownloadsClock.nowEpochMs()
        val logicalKey = buildLogicalKey(
            parentMetaId = parentMetaId,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
        )

        var replacedExisting = false
        val existing = _uiState.value.items.firstOrNull { it.logicalContentKey == logicalKey }
        if (existing != null) {
            replacedExisting = true
            removeDownloadFiles(existing)
        }

        val downloadId = nextDownloadId(now)
        val fileName = buildFileName(
            title = title,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            episodeTitle = episodeTitle,
            fallbackTitle = stream.streamLabel,
            sourceUrl = sourceUrl,
            downloadId = downloadId,
            isTorrent = isTorrent,
            isHls = isHls,
            filenameHint = stream.behaviorHints.filename,
        )

        val item = DownloadItem(
            id = downloadId,
            contentType = contentType,
            parentMetaId = parentMetaId,
            parentMetaType = parentMetaType,
            videoId = videoId,
            title = title,
            logo = logo,
            poster = poster,
            background = background,
            seasonNumber = seasonNumber,
            episodeNumber = episodeNumber,
            episodeTitle = episodeTitle,
            episodeThumbnail = episodeThumbnail,
            streamTitle = stream.streamLabel,
            streamSubtitle = stream.streamSubtitle,
            providerName = stream.addonName,
            providerAddonId = stream.addonId,
            sourceUrl = sourceUrl,
            sourceHeaders = sanitizeRequestHeaders(stream.behaviorHints.proxyHeaders?.request),
            sourceResponseHeaders = sanitizeResponseHeaders(stream.behaviorHints.proxyHeaders?.response),
            subtitleRequests = addonSubtitleRequests(contentType, videoId),
            sourceSubtitles = stream.externalSubtitles,
            localFileUri = null,
            fileName = fileName,
            status = DownloadStatus.Downloading,
            downloadedBytes = 0L,
            totalBytes = null,
            errorMessage = null,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
            p2pInfoHash = if (isTorrent) stream.p2pInfoHash else null,
            p2pFileIdx = if (isTorrent) stream.p2pFileIdx else null,
            p2pTrackers = if (isTorrent) stream.p2pTrackers else emptyList(),
            p2pFilename = if (isTorrent) stream.behaviorHints.filename else null,
            isHlsDownload = isHls,
            sourceKey = originalSource.downloadSourceKey(),
        )

        itemsState.update { items -> listOf(item) + items.filterNot { it.id == existing?.id } }
        notifyLiveStatusPlatform()
        persist()
        startDownload(item)

        return if (replacedExisting) {
            DownloadEnqueueResult.Replaced
        } else {
            DownloadEnqueueResult.Started
        }
    }

    fun pauseDownload(downloadId: String) {
        ensureLoaded()
        val item = _uiState.value.items.firstOrNull { it.id == downloadId } ?: return
        if (item.status != DownloadStatus.Downloading) return

        detachHandle(downloadId)?.cancel()
        mutateItem(downloadId) { current ->
            current.withoutSpeedSample().copy(
                status = DownloadStatus.Paused,
                updatedAtEpochMs = DownloadsClock.nowEpochMs(),
                errorMessage = null,
            )
        }
    }

    fun pauseActiveDownloads() {
        ensureLoaded()
        _uiState.value.items
            .filter { it.status == DownloadStatus.Downloading }
            .map { it.id }
            .forEach(::pauseDownload)
    }

    fun resumeDownload(downloadId: String) {
        ensureLoaded()
        val item = _uiState.value.items.firstOrNull { it.id == downloadId } ?: return
        if (item.status != DownloadStatus.Paused && item.status != DownloadStatus.Failed) return

        val reset = item.withoutSpeedSample().copy(
            status = DownloadStatus.Downloading,
            errorMessage = null,
            localFileUri = null,
            updatedAtEpochMs = DownloadsClock.nowEpochMs(),
            waitingForPlayback = false,
        )

        replaceItem(reset)
        persist()
        startDownload(reset)
    }

    fun retryDownload(downloadId: String) {
        resumeDownload(downloadId)
    }

    internal fun reattachBackgroundDownload(downloadId: String) {
        if (!hasLoaded) return
        val item = _uiState.value.items.firstOrNull { it.id == downloadId } ?: return
        detachHandle(downloadId)?.cancel()
        val restored = DownloadsPlatformDownloader.restoreItem(item)
        replaceItem(restored)
        persist()
        if (restored.status == DownloadStatus.Downloading) startDownload(restored)
    }

    fun cancelDownload(downloadId: String) {
        ensureLoaded()
        val item = _uiState.value.items.firstOrNull { it.id == downloadId } ?: return

        removeDownloadFiles(item)
        itemsState.update { items -> items.filterNot { it.id == downloadId } }
        notifyLiveStatusPlatform()
        persist()
    }

    /**
     * Stops [item]'s transfer and deletes its files. A transfer that is still unwinding keeps its
     * partial file open (Windows refuses the delete) or writes its HLS checkpoint once more, so its
     * terminal callback deletes them again (see [DownloadAttemptRegistry.remove]).
     */
    private fun removeDownloadFiles(item: DownloadItem) {
        attempts.remove(item)?.cancel()
        DownloadsPlatformDownloader.removeFile(playableLocalFileUri(item) ?: item.localFileUri)
        removePartialFiles(item.fileName)
    }

    /** Retries a delete the platform refused; the desktop leaves a marker for the next start meanwhile. */
    private fun removePartialFiles(fileName: String) {
        if (DownloadsPlatformDownloader.removePartialFile(fileName)) return
        repositoryScope.launch {
            for (retry in 1..PartialRemovalRetries) {
                delay(PartialRemovalRetryDelayMs * retry)
                if (DownloadsPlatformDownloader.removePartialFile(fileName)) return@launch
            }
        }
    }

    private fun loadFromDisk() {
        hasLoaded = true
        val payload = DownloadsStorage.loadPayload().orEmpty().trim()
        if (payload.isEmpty()) {
            itemsState.set(emptyList())
            notifyLiveStatusPlatform()
            // The sweep reads every profile list itself and skips when none was stored.
            startLeftoverSweepOnce(listLoaded = true)
            return
        }

        var shouldPersistNormalized = false
        val decoded = DownloadsCodec.decodeItemsOrNull(payload)
        // Shown as empty below, and the next save replaces it: keep the original first. The kept
        // copy also stops every later startup sweep until it is resolved.
        if (decoded == null) runCatching { DownloadsStorage.backupUnreadablePayload(payload) }
        val normalized = decoded.orEmpty()
            .map { item ->
                val statusNormalized = DownloadsPlatformDownloader.restoreItem(item)

                val localUriNormalized = normalizeCompletedLocalFileUri(statusNormalized)
                if (localUriNormalized != item) {
                    shouldPersistNormalized = true
                }
                localUriNormalized
            }

        itemsState.set(normalized)
        notifyLiveStatusPlatform()
        if (shouldPersistNormalized) {
            persist()
        }
        // A list that does not parse is shown as empty; this process then never sweeps.
        startLeftoverSweepOnce(listLoaded = decoded != null)
        val alreadyActive = attempts.currentIds()
        normalized.filter { it.status == DownloadStatus.Downloading && it.id !in alreadyActive }
            .forEach(::startDownload)
    }

    /** Once per process, after the first list load: partial files no record references any more. */
    private fun startLeftoverSweepOnce(listLoaded: Boolean) {
        if (leftoverSweepStarted) return
        leftoverSweepStarted = true
        if (!listLoaded) return
        repositoryScope.launch {
            runCatching { DownloadsPlatformDownloader.removeLeftoverPartialFiles { _uiState.value.items } }
        }
    }

    private fun detachHandle(downloadId: String): DownloadsTaskHandle? = attempts.detach(downloadId)

    /** Starts the attempt that waited for a cancelled one to unwind, unless the item changed meanwhile. */
    private fun startQueuedDownload(queued: DownloadItem) {
        val current = _uiState.value.items.firstOrNull { it.id == queued.id } ?: return
        if (current.status == DownloadStatus.Downloading) startDownload(current)
    }

    private fun startDownload(item: DownloadItem, retryBudget: DownloadRetryBudget = DownloadRetryBudget()) {
        // Downloader callbacks run on IO threads, possibly before start() returns and possibly long
        // after the attempt was cancelled: a torrent read blocks until the next piece arrives, and
        // pausing cannot interrupt the finally block that drops the torrent. Every callback is fenced
        // by the attempt token, and a resume that arrives while the paused attempt is still unwinding
        // is queued behind it instead of appending to the same partial file from two threads.
        val token = attempts.reserve(item) ?: return
        val rate = DownloadRateEstimator()
        val attemptBytes = DownloadAttemptBytes()
        val request = DownloadPlatformRequest(
            item = item,
            refreshHlsSource = if (item.isHlsDownload) ({ refreshHlsRequest(item) }) else null,
            onTorrentFileSelected = fileSelected@{ selected ->
                if (!attempts.isCurrent(token)) return@fileSelected
                mutateItem(item.id) { current ->
                    if (current.status != DownloadStatus.Downloading) current else current.copy(
                        selectedTorrentFilename = selected.filename,
                        selectedTorrentFileIndex = selected.fileIndex,
                        torrentPackBytes = selected.packBytes,
                        totalBytes = selected.fileBytes.takeIf { it > 0 } ?: current.totalBytes,
                    )
                }
            },
            onWaitingForPlayback = waiting@{ waiting ->
                if (!attempts.isCurrent(token)) return@waiting
                mutateItem(item.id) { current ->
                    if (current.status != DownloadStatus.Downloading) current
                    else current.withoutSpeedSample().copy(waitingForPlayback = waiting)
                }
            },
        )

        val handle = DownloadsPlatformDownloader.start(
            request = request,
            onProgress = progress@{ downloadedBytes, totalBytes ->
                if (!attempts.isCurrent(token)) return@progress
                attemptBytes.record(downloadedBytes)
                val now = DownloadsClock.nowEpochMs()
                val speed = rate.sample(downloadedBytes, now)
                mutateItem(item.id) { current ->
                    if (current.status != DownloadStatus.Downloading) {
                        current
                    } else {
                        current.copy(
                            downloadedBytes = downloadedBytes.coerceAtLeast(0L),
                            totalBytes = totalBytes?.takeIf { it > 0L } ?: current.totalBytes,
                            updatedAtEpochMs = now,
                            downloadSpeedBytesPerSecond = speed,
                            speedUpdatedAtEpochMs = now,
                            errorMessage = null,
                            waitingForPlayback = false,
                        )
                    }
                }
            },
            onSuccess = success@{ localFileUri, totalBytes ->
                val completion = attempts.finish(token)
                completion.removed?.let { removed ->
                    // Removed while its last bytes arrived: the finished file is not wanted either.
                    DownloadsPlatformDownloader.removeFile(localFileUri)
                    removePartialFiles(removed.fileName)
                    return@success
                }
                // The file is complete even when the pause arrived during the last bytes: no other
                // attempt can be running (a queued one only starts below, and sees Completed).
                mutateItem(item.id) { current ->
                    if (current.status != DownloadStatus.Downloading && current.status != DownloadStatus.Paused) {
                        return@mutateItem current
                    }
                    current.withoutSpeedSample().copy(
                        status = DownloadStatus.Completed,
                        localFileUri = localFileUri,
                        downloadedBytes = if (totalBytes != null && totalBytes > 0L) {
                            totalBytes
                        } else {
                            current.downloadedBytes
                        },
                        totalBytes = totalBytes?.takeIf { it > 0L } ?: current.totalBytes,
                        errorMessage = null,
                        updatedAtEpochMs = DownloadsClock.nowEpochMs(),
                    )
                }
                repositoryScope.launch {
                    runCatching {
                        DownloadSubtitles.prepare(item, localFileUri)
                    }
                }
                completion.next?.let(::startQueuedDownload)
            },
            onFailure = onFailure@{ message ->
                val completion = attempts.finish(token)
                // The transfer has closed its files now, so a removal that Windows refused can finish.
                completion.removed?.let { removePartialFiles(it.fileName) }
                if (!completion.wasCurrent) {
                    // A paused or replaced attempt failing while it unwinds is not this item's failure,
                    // and must not spawn a retry next to the attempt the user resumed.
                    completion.next?.let(::startQueuedDownload)
                    return@onFailure
                }
                val current = _uiState.value.items.firstOrNull { it.id == item.id }
                val (startBytes, reachedBytes) = attemptBytes.startAndReached()
                val nextBudget = nextDownloadRetryBudget(retryBudget, startBytes, reachedBytes)
                if (current?.status == DownloadStatus.Downloading && nextBudget != null) {
                    // A pause first, longer after each attempt without progress: an immediate retry
                    // hits the same transient server error.
                    repositoryScope.launch {
                        delay(downloadRetryDelayMs(nextBudget.failuresWithoutProgress))
                        val latest = _uiState.value.items.firstOrNull { it.id == item.id }
                        // Paused, removed or resumed by the user meanwhile: that action owns the item now.
                        if (latest?.status == DownloadStatus.Downloading && !attempts.isLive(item.id)) {
                            startDownload(latest, nextBudget)
                        }
                    }
                    return@onFailure
                }
                mutateItem(item.id) { current ->
                    if (current.status != DownloadStatus.Downloading) {
                        current
                    } else {
                        current.withoutSpeedSample().copy(
                            status = DownloadStatus.Failed,
                            errorMessage = message.ifBlank { runBlocking { getString(Res.string.download_failed) } },
                            updatedAtEpochMs = DownloadsClock.nowEpochMs(),
                        )
                    }
                }
                completion.next?.let(::startQueuedDownload)
            },
            onPaused = {
                val completion = attempts.finish(token)
                completion.removed?.let { removePartialFiles(it.fileName) }
                if (completion.wasCurrent) {
                    mutateItem(item.id) { current ->
                        if (current.status != DownloadStatus.Downloading) return@mutateItem current
                        current.withoutSpeedSample().copy(status = DownloadStatus.Paused, errorMessage = null)
                    }
                }
                // An attempt the user paused reports here after it unwound; the item is Paused already,
                // or Downloading again because a resume is waiting for exactly this moment.
                completion.next?.let(::startQueuedDownload)
            },
        )

        if (attempts.register(token, handle)) handle.cancel()
    }

    private suspend fun refreshHlsRequest(item: DownloadItem): DownloadPlatformRequest? {
        val stream = refreshPluginDownloadStream(item) ?: return null
        currentCoroutineContext().ensureActive()
        val current = _uiState.value.items.firstOrNull { it.id == item.id } ?: return null
        if (current.status != DownloadStatus.Downloading || current.sourceUrl != item.sourceUrl) return null
        val refreshed = current.copy(
            sourceUrl = stream.playableDirectUrl ?: return null,
            sourceHeaders = sanitizeRequestHeaders(stream.behaviorHints.proxyHeaders?.request),
            sourceSubtitles = stream.externalSubtitles,
            updatedAtEpochMs = DownloadsClock.nowEpochMs(),
        )
        replaceItem(refreshed)
        persist()
        return DownloadPlatformRequest(refreshed)
    }

    private fun mutateItem(downloadId: String, transform: (DownloadItem) -> DownloadItem) {
        val (before, after) = itemsState.mutate(downloadId, transform) ?: return
        if (after == before) return
        notifyLiveStatusPlatform()
        persist(progressOnly = isProgressOnlyDownloadChange(before, after))
    }

    private fun replaceItem(item: DownloadItem) {
        itemsState.update { items ->
            items.map { existing -> if (existing.id == item.id) item else existing }
        }
        notifyLiveStatusPlatform()
    }

    private fun notifyLiveStatusPlatform() {
        runCatching {
            DownloadsLiveStatusPlatform.onItemsChanged(_uiState.value.items)
        }
    }

    /**
     * Writes the current list. Serialized, and the list is read inside the lock, so an older
     * snapshot can never land on disk after a newer one. Pure progress waits up to a second.
     */
    private fun persist(progressOnly: Boolean = false) {
        synchronized(persistLock) {
            val now = DownloadsClock.nowEpochMs()
            if (!shouldPersistDownloads(progressOnly, now, lastPersistAtEpochMs)) return@synchronized
            lastPersistAtEpochMs = now
            DownloadsStorage.savePayload(
                DownloadsCodec.encodeItems(_uiState.value.items),
            )
        }
    }

    private fun nextDownloadId(nowEpochMs: Long): String {
        nextDownloadOrdinal += 1L
        return buildString {
            append(nowEpochMs.toString(36))
            append('_')
            append(nextDownloadOrdinal.toString(36))
        }
    }

    private fun normalizeCompletedLocalFileUri(item: DownloadItem): DownloadItem {
        if (item.status != DownloadStatus.Completed) return item
        val resolvedUri = DownloadsPlatformDownloader.resolveLocalFileUri(
            localFileUri = item.localFileUri,
            destinationFileName = item.fileName,
        ) ?: return item
        return if (resolvedUri != item.localFileUri) {
            item.copy(localFileUri = resolvedUri)
        } else {
            item
        }
    }

    private fun DownloadItem.hasPlayableLocalFile(): Boolean =
        status == DownloadStatus.Completed &&
            DownloadsPlatformDownloader.resolveLocalFileUri(
                localFileUri = localFileUri,
                destinationFileName = fileName,
            ) != null
}

@Serializable
private data class StoredDownloadsPayload(
    val items: List<DownloadItem> = emptyList(),
)

private object DownloadsCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun decodeItemsOrNull(payload: String): List<DownloadItem>? =
        runCatching {
            json.decodeFromString<StoredDownloadsPayload>(payload).items
        }.getOrNull()

    fun encodeItems(items: Collection<DownloadItem>): String =
        json.encodeToString(
            StoredDownloadsPayload(
                items = items.toList(),
            ),
        )
}

/** A stored downloads list, or null when [payload] is not one (never read as an empty list). */
internal fun decodeStoredDownloadItemsOrNull(payload: String): List<DownloadItem>? =
    DownloadsCodec.decodeItemsOrNull(payload)

private fun sanitizeRequestHeaders(headers: Map<String, String>?): Map<String, String> =
    headers
        .orEmpty()
        .mapNotNull { (key, value) ->
            val normalizedKey = key.trim()
            val normalizedValue = value.trim()
            if (
                normalizedKey.isBlank() ||
                normalizedValue.isBlank() ||
                normalizedKey.equals("Accept-Encoding", ignoreCase = true) ||
                normalizedKey.equals("Range", ignoreCase = true)
            ) {
                null
            } else {
                normalizedKey to normalizedValue
            }
        }
        .toMap()

private fun sanitizeResponseHeaders(headers: Map<String, String>?): Map<String, String> =
    headers
        .orEmpty()
        .mapNotNull { (key, value) ->
            val normalizedKey = key.trim()
            val normalizedValue = value.trim()
            if (normalizedKey.isBlank() || normalizedValue.isBlank()) {
                null
            } else {
                normalizedKey to normalizedValue
            }
        }
        .toMap()

private fun buildLogicalKey(
    parentMetaId: String,
    seasonNumber: Int?,
    episodeNumber: Int?,
): String = if (seasonNumber != null && episodeNumber != null) {
    "${parentMetaId.trim()}|$seasonNumber|$episodeNumber"
} else {
    "${parentMetaId.trim()}|movie"
}

private fun buildFileName(
    title: String,
    seasonNumber: Int?,
    episodeNumber: Int?,
    episodeTitle: String?,
    fallbackTitle: String,
    sourceUrl: String,
    downloadId: String,
    isTorrent: Boolean = false,
    isHls: Boolean = false,
    filenameHint: String? = null,
): String {
    val baseTitle = if (seasonNumber != null && episodeNumber != null) {
        buildString {
            append(title)
            append(" S")
            append(seasonNumber.toString().padStart(2, '0'))
            append('E')
            append(episodeNumber.toString().padStart(2, '0'))
            if (!episodeTitle.isNullOrBlank()) {
                append(' ')
                append(episodeTitle)
            }
        }
    } else {
        title.ifBlank { fallbackTitle }
    }

    val hintExt = filenameHint
        ?.takeIf { it.contains('.') }
        ?.substringAfterLast('.')
        ?.lowercase()
        ?.trim()
        ?.takeIf { it.length in 2..5 && it.all { c -> c.isLetterOrDigit() } }

    val extension = when {
        hintExt != null -> hintExt
        isTorrent -> "mkv"
        isHls -> "mp4"
        else -> sourceUrl.fileExtensionFromUrl()
    }
    return buildString {
        append(sanitizeDownloadFileName(baseTitle))
        append('_')
        append(downloadId)
        append('.')
        append(extension)
    }
}

private const val MaxDownloadFileTitleChars = 92

// ext4 and f2fs (Linux, Android) allow 255 bytes per name; the id, extension and the longest
// sidecar suffix (".part.torrent_identity") follow the title.
private const val MaxDownloadFileTitleUtf8Bytes = 180

private const val ForbiddenFileNameChars = "\\/:*?\"<>|"

/**
 * The title part of a download file name: letters and digits of every script are kept; only what
 * a file system forbids (Windows reserved characters, control characters, trailing dots and
 * spaces) is replaced or dropped. At most [MaxDownloadFileTitleChars] characters (a surrogate pair
 * counts once and is never split) and [MaxDownloadFileTitleUtf8Bytes] UTF-8 bytes; never empty.
 */
internal fun sanitizeDownloadFileName(value: String): String {
    val cleaned = buildString {
        for (c in value.trim()) append(if (c in ForbiddenFileNameChars || c.isISOControl()) '_' else c)
    }
    val limited = StringBuilder()
    var chars = 0
    var bytes = 0
    var index = 0
    while (index < cleaned.length && chars < MaxDownloadFileTitleChars) {
        val end = if (cleaned[index].isHighSurrogate() && index + 1 < cleaned.length &&
            cleaned[index + 1].isLowSurrogate()
        ) index + 2 else index + 1
        val piece = cleaned.substring(index, end)
        val pieceBytes = piece.encodeToByteArray().size
        if (bytes + pieceBytes > MaxDownloadFileTitleUtf8Bytes) break
        limited.append(piece)
        chars += 1
        bytes += pieceBytes
        index = end
    }
    return limited.toString().trimEnd { it == '.' || it.isWhitespace() }.ifEmpty { "download" }
}

private fun String.fileExtensionFromUrl(): String {
    val withoutQuery = substringBefore('?').substringBefore('#')
    val suffix = withoutQuery.substringAfterLast('.', missingDelimiterValue = "")
        .lowercase()
        .trim()

    return if (suffix.length in 2..5 && suffix.all { it.isLetterOrDigit() }) {
        suffix
    } else {
        "mp4"
    }
}

private fun String.isSupportedDownloadUrl(): Boolean {
    val normalized = trim().lowercase()
    if (normalized.startsWith("magnet:") || normalized.startsWith("torrent://")) return true
    if (normalized.endsWith(".mpd") || normalized.contains(".mpd?")) return false
    return normalized.startsWith("http://") || normalized.startsWith("https://")
}
