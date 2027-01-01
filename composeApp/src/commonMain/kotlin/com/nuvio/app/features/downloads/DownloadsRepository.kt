package com.nuvio.app.features.downloads

import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.core.network.NetworkStatusRepository
import com.nuvio.app.core.ui.AppPresenceState
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.core.ui.PresenceSnapshot
import com.nuvio.app.features.p2p.P2pSettingsRepository
import com.nuvio.app.features.player.addonSubtitleRequests
import com.nuvio.app.features.profiles.ProfileRepository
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
    private const val ExplanationToastMs = 6_000L
    private const val MaxInternetProbes = 20
    /** Each lasts up to ten minutes ([MaxInternetProbes]): a night without internet is waited for. */
    private const val MaxOutagesInARow = 48
    private val repositoryScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _uiState = MutableStateFlow(DownloadsUiState())
    val uiState: StateFlow<DownloadsUiState> = _uiState.asStateFlow()
    // Every change to the list goes through here; downloader callbacks run on several IO threads.
    private val itemsState = SerializedDownloadsState(_uiState)
    private val persistLock = SynchronizedObject()
    private var lastPersistAtEpochMs = 0L

    // The profile whose list is in memory; changes together with the list, under persistLock. The active
    // profile changes long before the lists are reloaded, and a running transfer saves in between.
    private var listProfileId = ProfileRepository.activeProfileId

    /** Whether the internet can be reached; asked only after an attempt failed. Both are replaced in tests. */
    internal var internetProbe: suspend () -> Boolean = NetworkStatusRepository::isInternetReachable
    internal var internetProbeIntervalMs = 30_000L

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

    /**
     * [playableLocalFileUri] for a play button: a file that is gone is explained to the viewer. When the
     * folder is still there the download becomes a failed one, so that its retry button fetches the file
     * again; a folder that is missing (a drive that is not connected) may come back, so nothing changes then.
     */
    fun playableLocalFileUriOrExplain(item: DownloadItem): String? {
        playableLocalFileUri(item)?.let { return it }
        if (item.status != DownloadStatus.Completed) return null
        val missingFolder = item.downloadDirectory?.takeUnless { DownloadsPlatformOptions.isUsableFolder(it) }
        val message = runBlocking {
            if (missingFolder != null) getString(Res.string.downloads_error_folder_unavailable, missingFolder)
            else getString(Res.string.v151_dwn_file_missing)
        }
        if (missingFolder == null) {
            mutateItem(item.id) { current ->
                if (current.status != DownloadStatus.Completed) {
                    current
                } else {
                    current.copy(
                        status = DownloadStatus.Failed,
                        localFileUri = null,
                        downloadedBytes = 0L,
                        errorMessage = message,
                        updatedAtEpochMs = DownloadsClock.nowEpochMs(),
                    )
                }
            }
        }
        NuvioToastController.show(message, durationMillis = ExplanationToastMs)
        return null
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
            status = DownloadStatus.Queued,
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
            downloadDirectory = newDownloadDirectory(),
        )

        itemsState.update { items ->
            listOf(item.copy(queuePosition = nextQueuePosition(items))) + items.filterNot { it.id == existing?.id }
        }
        saveUnlessSlotsFilled()

        val waiting = _uiState.value.items.firstOrNull { it.id == downloadId }?.status == DownloadStatus.Queued
        return when {
            replacedExisting -> DownloadEnqueueResult.Replaced
            waiting -> DownloadEnqueueResult.Queued
            else -> DownloadEnqueueResult.Started
        }
    }

    /**
     * Queues [episodes] (see [planSeasonDownload]) from the torrent of the download [sourceId], each
     * as a download of its own with its episode's file. Episodes that got a download meanwhile are
     * skipped. Returns how many were added.
     */
    internal fun enqueueSeasonEpisodes(sourceId: String, episodes: List<SeasonDownloadEpisode>): Int {
        ensureLoaded()
        val now = DownloadsClock.nowEpochMs()
        val directory = newDownloadDirectory()
        var added = 0
        itemsState.update { items ->
            val source = items.firstOrNull { it.id == sourceId } ?: return@update items
            val season = source.seasonNumber ?: return@update items
            val taken = items.map { it.logicalContentKey }.toSet()
            var position = nextQueuePosition(items)
            val created = episodes.sortedBy { it.episodeNumber }.mapNotNull { episode ->
                if (buildLogicalKey(source.parentMetaId, season, episode.episodeNumber) in taken) return@mapNotNull null
                val downloadId = nextDownloadId(now)
                DownloadItem(
                    id = downloadId,
                    contentType = source.contentType,
                    parentMetaId = source.parentMetaId,
                    parentMetaType = source.parentMetaType,
                    videoId = episode.videoId,
                    title = source.title,
                    logo = source.logo,
                    poster = source.poster,
                    background = source.background,
                    seasonNumber = season,
                    episodeNumber = episode.episodeNumber,
                    episodeTitle = episode.episodeTitle,
                    episodeThumbnail = episode.episodeThumbnail,
                    streamTitle = source.streamTitle,
                    streamSubtitle = source.streamSubtitle,
                    providerName = source.providerName,
                    providerAddonId = source.providerAddonId,
                    sourceUrl = source.sourceUrl,
                    subtitleRequests = addonSubtitleRequests(source.contentType, episode.videoId),
                    fileName = buildFileName(
                        title = source.title,
                        seasonNumber = season,
                        episodeNumber = episode.episodeNumber,
                        episodeTitle = episode.episodeTitle,
                        fallbackTitle = source.streamTitle,
                        sourceUrl = source.sourceUrl,
                        downloadId = downloadId,
                        isTorrent = true,
                        filenameHint = episode.filePath,
                    ),
                    status = DownloadStatus.Queued,
                    totalBytes = episode.fileBytes.takeIf { it > 0L },
                    createdAtEpochMs = now,
                    updatedAtEpochMs = now,
                    p2pInfoHash = source.p2pInfoHash,
                    // The file the plan found for this episode; the transfer still checks it against the episode.
                    p2pFileIdx = episode.fileIndex,
                    p2pTrackers = source.p2pTrackers,
                    p2pFilename = episode.filePath,
                    queuePosition = position++,
                    downloadDirectory = directory,
                )
            }
            added = created.size
            // Newest first like single downloads; the queue position keeps the episode order.
            created.asReversed() + items
        }
        if (added == 0) return 0
        saveUnlessSlotsFilled()
        return added
    }

    /** Pauses a running download, or takes a waiting one out of the queue. */
    fun pauseDownload(downloadId: String) {
        ensureLoaded()
        // The status decides under the list lock: a waiting download can get its slot on a
        // downloader thread at this very moment.
        var paused = false
        mutateItem(downloadId) { current ->
            if (current.status != DownloadStatus.Downloading && current.status != DownloadStatus.Queued) {
                return@mutateItem current
            }
            paused = true
            current.withoutSpeedSample().copy(
                status = DownloadStatus.Paused,
                queuePosition = null,
                updatedAtEpochMs = DownloadsClock.nowEpochMs(),
                errorMessage = null,
            )
        }
        if (!paused) return
        detachHandle(downloadId)?.cancel()
        fillFreeSlots()
    }

    fun pauseActiveDownloads() {
        ensureLoaded()
        // Waiting ones first, so that none of them takes a slot the others free.
        val active = _uiState.value.items
        (active.filter { it.status == DownloadStatus.Queued } + active.filter { it.status == DownloadStatus.Downloading })
            .map { it.id }
            .forEach(::pauseDownload)
    }

    /** Resumes every paused download. */
    fun resumePausedDownloads() = resumeAll(DownloadStatus.Paused)

    /** Starts every failed download again. */
    fun retryFailedDownloads() = resumeAll(DownloadStatus.Failed)

    private fun resumeAll(status: DownloadStatus) {
        ensureLoaded()
        // Each one goes to the end of the queue, so the order here is the order they start in.
        _uiState.value.items.filter { it.status == status }
            .sortedWith(compareBy<DownloadItem> { it.createdAtEpochMs }.then(downloadSeriesEpisodeComparator))
            .forEach { resumeDownload(it.id) }
    }

    /** Puts a paused or failed download at the end of the queue; it starts once a slot is free. */
    fun resumeDownload(downloadId: String) {
        ensureLoaded()
        var queued = false
        itemsState.update { items ->
            val item = items.firstOrNull { it.id == downloadId } ?: return@update items
            if (item.status != DownloadStatus.Paused && item.status != DownloadStatus.Failed) return@update items
            queued = true
            val reset = item.withoutSpeedSample().copy(
                status = DownloadStatus.Queued,
                queuePosition = nextQueuePosition(items),
                errorMessage = null,
                localFileUri = null,
                updatedAtEpochMs = DownloadsClock.nowEpochMs(),
                waitingForPlayback = false,
                waitingForInternet = false,
            )
            items.map { existing -> if (existing.id == downloadId) reset else existing }
        }
        if (!queued) return
        saveUnlessSlotsFilled()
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
        if (!fillFreeSlots()) persist()
    }

    /** The user changed how many downloads may run at once. Running ones are never stopped for it. */
    internal fun onConcurrentDownloadLimitChanged() {
        if (hasLoaded) fillFreeSlots()
    }

    /**
     * Stops [item]'s transfer and deletes its files. A transfer that is still unwinding keeps its
     * partial file open (Windows refuses the delete) or writes its HLS checkpoint once more, so its
     * terminal callback deletes them again (see [DownloadAttemptRegistry.remove]).
     */
    /** Deletes the downloads of a profile that is gone. A file another profile lists as well stays. */
    internal fun removeAllOfDeletedProfile(profileId: Int, otherProfileIds: List<Int>) {
        fun stored(id: Int) = DownloadsStorage.loadPayload(id)?.let(DownloadsCodec::decodeItemsOrNull).orEmpty()
        val listedElsewhere = otherProfileIds.flatMap(::stored).mapTo(mutableSetOf()) { it.fileName }
        stored(profileId).filterNot { it.fileName in listedElsewhere }.forEach(::removeDownloadFiles)
        // An empty list, not an empty text: the sweep of leftover files skips a list it cannot read.
        DownloadsStorage.savePayload(profileId, DownloadsCodec.encodeItems(emptyList()))
    }

    private fun removeDownloadFiles(item: DownloadItem) {
        attempts.remove(item)?.cancel()
        DownloadsPlatformDownloader.removeFile(playableLocalFileUri(item) ?: item.localFileUri)
        removePartialFiles(item)
    }

    /** Retries a delete the platform refused; the desktop leaves a marker for the next start meanwhile. */
    private fun removePartialFiles(item: DownloadItem) {
        if (DownloadsPlatformDownloader.removePartialFile(item.fileName, item.downloadDirectory)) return
        repositoryScope.launch {
            for (retry in 1..PartialRemovalRetries) {
                delay(PartialRemovalRetryDelayMs * retry)
                if (DownloadsPlatformDownloader.removePartialFile(item.fileName, item.downloadDirectory)) return@launch
            }
        }
    }

    private fun loadFromDisk() {
        hasLoaded = true
        val profileId = ProfileRepository.activeProfileId
        val payload = DownloadsStorage.loadPayload(profileId).orEmpty().trim()
        if (payload.isEmpty()) {
            replaceList(profileId, emptyList())
            notifyLiveStatusPlatform()
            // The sweep reads every profile list itself and skips when none was stored.
            startLeftoverSweepOnce(listLoaded = true)
            return
        }

        var shouldPersistNormalized = false
        val decoded = DownloadsCodec.decodeItemsOrNull(payload)
        // Shown as empty below, and the next save replaces it: keep the original first. The kept
        // copy also stops every later startup sweep until it is resolved.
        if (decoded == null) runCatching { DownloadsStorage.backupUnreadablePayload(profileId, payload) }
        val restored = decoded.orEmpty()
            .map { item ->
                // A waiting download has no transfer to restore; it starts when a slot is free.
                val statusNormalized = if (item.status == DownloadStatus.Queued) {
                    item
                } else {
                    DownloadsPlatformDownloader.restoreItem(item)
                }

                val localUriNormalized = normalizeCompletedLocalFileUri(statusNormalized)
                if (localUriNormalized != item) {
                    shouldPersistNormalized = true
                }
                localUriNormalized
            }
        val normalized = restoreDownloadQueue(restored, concurrentDownloadLimit())
        if (normalized != restored) {
            shouldPersistNormalized = true
        }

        replaceList(profileId, normalized)
        notifyLiveStatusPlatform()
        if (shouldPersistNormalized) {
            persist()
        }
        // A list that does not parse is shown as empty; this process then never sweeps.
        startLeftoverSweepOnce(listLoaded = decoded != null)
        val alreadyActive = attempts.currentIds()
        normalized.filter { it.status == DownloadStatus.Downloading && it.id !in alreadyActive }
            .sortedWith(downloadQueueComparator)
            .forEach(::startDownload)
        fillFreeSlots()
    }

    private fun replaceList(profileId: Int, items: List<DownloadItem>) {
        synchronized(persistLock) {
            listProfileId = profileId
            itemsState.set(items)
        }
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

    /** How many downloads may run at once; null where the platform does not hold downloads back. */
    private fun concurrentDownloadLimit(): Int? =
        if (DownloadsPlatformOptions.limitsConcurrentDownloads) {
            DownloadsSettingsRepository.current().maxConcurrentDownloads
        } else {
            null
        }

    /** The folder a download added now is saved to; null for the app's own folder. */
    private fun newDownloadDirectory(): String? =
        if (DownloadsPlatformOptions.supportsCustomFolder) DownloadsSettingsRepository.current().downloadFolder else null

    /**
     * Starts waiting downloads while slots are free (see [nextDownloadsToStart]). Called whenever a
     * download is added or a slot is given up: completed, failed for good, paused, removed. Picking
     * the downloads and marking them Downloading is one step under the list lock, so two transfers
     * ending at the same moment never fill the same slot twice. True when something started (the
     * list was saved then).
     */
    private fun fillFreeSlots(): Boolean {
        val limit = concurrentDownloadLimit()
        var starting = emptyList<DownloadItem>()
        itemsState.update { items ->
            val ids = nextDownloadsToStart(items, limit).map { it.id }
            if (ids.isEmpty()) return@update items
            val now = DownloadsClock.nowEpochMs()
            val updated = items.map { item ->
                if (item.id in ids) item.copy(status = DownloadStatus.Downloading, updatedAtEpochMs = now) else item
            }
            starting = ids.mapNotNull { id -> updated.firstOrNull { it.id == id } }
            updated
        }
        if (starting.isEmpty()) return false
        notifyLiveStatusPlatform()
        persist()
        starting.forEach(::startDownload)
        return true
    }

    /**
     * After downloads were put in the queue: starts what may start, and otherwise announces and saves
     * the list here. Filling a slot does both itself, so a download that starts at once is never
     * announced as waiting first.
     */
    private fun saveUnlessSlotsFilled() {
        if (fillFreeSlots()) return
        notifyLiveStatusPlatform()
        persist()
    }

    private fun startDownload(item: DownloadItem, retryBudget: DownloadRetryBudget = DownloadRetryBudget()) {
        val directory = item.downloadDirectory
        if (directory != null && !DownloadsPlatformOptions.isUsableFolder(directory)) {
            // The user chose where this download goes: it fails rather than land somewhere else.
            mutateItem(item.id) { current ->
                if (current.status != DownloadStatus.Downloading) {
                    current
                } else {
                    current.withoutSpeedSample().copy(
                        status = DownloadStatus.Failed,
                        errorMessage = runBlocking { getString(Res.string.downloads_error_folder_unavailable, directory) },
                        updatedAtEpochMs = DownloadsClock.nowEpochMs(),
                    )
                }
            }
            fillFreeSlots()
            return
        }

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
                            waitingForInternet = false,
                        )
                    }
                }
            },
            onSuccess = success@{ localFileUri, totalBytes ->
                val completion = attempts.finish(token)
                completion.removed?.let { removed ->
                    // Removed while its last bytes arrived: the finished file is not wanted either.
                    DownloadsPlatformDownloader.removeFile(localFileUri)
                    removePartialFiles(removed)
                    return@success
                }
                // The file is complete even when the pause arrived during the last bytes: no other
                // attempt can be running (a queued one only starts below, and sees Completed).
                // The same holds for a resume that still waits for a slot: nothing is left to fetch.
                mutateItem(item.id) { current ->
                    if (current.status != DownloadStatus.Downloading && current.status != DownloadStatus.Paused &&
                        current.status != DownloadStatus.Queued
                    ) {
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
                // The transfer goes on after a profile switch; its film is nobody else's business.
                if (_uiState.value.items.any { it.id == item.id }) repositoryScope.launch { announceFinished(item) }
                completion.next?.let(::startQueuedDownload)
                fillFreeSlots()
            },
            onFailure = onFailure@{ message ->
                val completion = attempts.finish(token)
                // The transfer has closed its files now, so a removal that Windows refused can finish.
                completion.removed?.let(::removePartialFiles)
                if (!completion.wasCurrent) {
                    // A paused or replaced attempt failing while it unwinds is not this item's failure,
                    // and must not spawn a retry next to the attempt the user resumed.
                    completion.next?.let(::startQueuedDownload)
                    return@onFailure
                }
                val (startBytes, reachedBytes) = attemptBytes.startAndReached()
                repositoryScope.launch {
                    // An outage is not the source's failure and costs no attempt. The download keeps its
                    // slot meanwhile: the next one in the queue would only fail the same way.
                    // A network that only blocks the question looks the same, so not without end.
                    if (retryBudget.outages < MaxOutagesInARow && waitForInternet(item.id)) {
                        restartAfterFailure(item.id, retryBudget.copy(outages = retryBudget.outages + 1))
                        return@launch
                    }
                    val nextBudget = nextDownloadRetryBudget(retryBudget, startBytes, reachedBytes)
                    if (nextBudget != null) {
                        // A pause first, longer after each attempt without progress: an immediate retry
                        // hits the same transient server error.
                        delay(downloadRetryDelayMs(nextBudget.failuresWithoutProgress))
                        restartAfterFailure(item.id, nextBudget)
                        return@launch
                    }
                    if (!awaitsRestart(item.id)) return@launch
                    val shownMessage = message.ifBlank { getString(Res.string.download_failed) }
                    mutateItem(item.id) { current ->
                        if (current.status != DownloadStatus.Downloading) {
                            current
                        } else {
                            current.withoutSpeedSample().copy(
                                status = DownloadStatus.Failed,
                                errorMessage = shownMessage,
                                updatedAtEpochMs = DownloadsClock.nowEpochMs(),
                            )
                        }
                    }
                    fillFreeSlots()
                }
            },
            onPaused = {
                val completion = attempts.finish(token)
                completion.removed?.let(::removePartialFiles)
                if (completion.wasCurrent) {
                    mutateItem(item.id) { current ->
                        if (current.status != DownloadStatus.Downloading) return@mutateItem current
                        current.withoutSpeedSample().copy(status = DownloadStatus.Paused, errorMessage = null)
                    }
                }
                // An attempt the user paused reports here after it unwound; the item is Paused already,
                // or Downloading again because a resume is waiting for exactly this moment.
                completion.next?.let(::startQueuedDownload)
                fillFreeSlots()
            },
        )

        if (attempts.register(token, handle)) {
            handle.cancel()
            return
        }
        // Slots are filled from downloader threads too, so a pause or a removal on the UI thread can
        // land between the status change and this start. Its detach found no attempt yet; the
        // transfer must not run on unseen for a download that is paused or gone.
        if (_uiState.value.items.firstOrNull { it.id == item.id }?.status != DownloadStatus.Downloading) {
            detachHandle(item.id)?.cancel()
        }
    }

    /** A short note for the viewer, but not over a film. */
    private suspend fun announceFinished(item: DownloadItem) {
        if (AppPresenceState.current.value is PresenceSnapshot.Player) return
        val season = item.seasonNumber
        val episode = item.episodeNumber
        val label = if (season == null || episode == null) item.title
        else "${item.title} ${getString(Res.string.compose_player_episode_code_full, season, episode)}"
        NuvioToastController.show(getString(Res.string.v151_dwn_finished, label), ExplanationToastMs)
    }

    /**
     * True while a download whose attempt failed still waits here to be started again. Once the user paused,
     * removed or resumed it, that action owns the item.
     */
    private fun awaitsRestart(downloadId: String): Boolean =
        _uiState.value.items.any { it.id == downloadId && it.status == DownloadStatus.Downloading } &&
            !attempts.isLive(downloadId)

    private fun restartAfterFailure(downloadId: String, budget: DownloadRetryBudget) {
        if (!awaitsRestart(downloadId)) return
        _uiState.value.items.firstOrNull { it.id == downloadId }?.let { startDownload(it, budget) }
    }

    /**
     * False at once when there is internet. Otherwise waits for it, and returns true for the next attempt.
     * That attempt comes after [MaxInternetProbes] in any case: a network may block only the probe.
     */
    private suspend fun waitForInternet(downloadId: String): Boolean {
        if (!awaitsRestart(downloadId) || internetProbe()) return false
        mutateItem(downloadId) { current ->
            if (current.status != DownloadStatus.Downloading) current
            else current.withoutSpeedSample().copy(waitingForInternet = true)
        }
        var probes = 0
        do {
            delay(internetProbeIntervalMs)
            probes += 1
        } while (awaitsRestart(downloadId) && probes < MaxInternetProbes && !internetProbe())
        return true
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
                listProfileId,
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

internal object DownloadsCodec {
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

    val extension = downloadFileExtension(filenameHint, sourceUrl, isTorrent, isHls)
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

private fun String.isSupportedDownloadUrl(): Boolean {
    val normalized = trim().lowercase()
    if (normalized.startsWith("magnet:") || normalized.startsWith("torrent://")) return true
    if (normalized.endsWith(".mpd") || normalized.contains(".mpd?")) return false
    return normalized.startsWith("http://") || normalized.startsWith("https://")
}
