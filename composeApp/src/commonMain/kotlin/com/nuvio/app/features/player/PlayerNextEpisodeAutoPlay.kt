package com.nuvio.app.features.player

import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.enabledAddons
import com.nuvio.app.features.debrid.DebridSettingsRepository
import com.nuvio.app.features.debrid.DirectDebridPlayableResult
import com.nuvio.app.features.debrid.DirectDebridPlaybackResolver
import com.nuvio.app.features.debrid.callsForReload
import com.nuvio.app.features.debrid.toastMessage
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.downloads.DownloadItem
import com.nuvio.app.features.downloads.DownloadsRepository
import com.nuvio.app.features.player.skip.NextEpisodeInfo
import com.nuvio.app.features.player.skip.PlayerNextEpisodeRules
import com.nuvio.app.features.streams.StreamAutoPlayMode
import com.nuvio.app.features.streams.StreamAutoPlaySelector
import com.nuvio.app.features.streams.StreamAutoPlaySource
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.streams.StreamListingPolicy
import com.nuvio.app.features.streams.streamAutoPlayMaxBytes
import com.nuvio.app.features.streams.forRequest
import com.nuvio.app.features.streams.streamListingThresholds
import com.nuvio.app.features.streams.streamRanking
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal fun PlayerScreenRuntime.isAtNextEpisodeThreshold(): Boolean {
    if (playbackSnapshotKey != activePlaybackKey || playbackSnapshot.isLoading ||
        !initialSeekApplied || isScrubbingTimeline || errorMessage != null
    ) return false
    return playbackSnapshot.isEnded || PlayerNextEpisodeRules.shouldShowNextEpisodeCard(
        positionMs = playbackSnapshot.positionMs,
        durationMs = playbackSnapshot.durationMs,
        skipIntervals = skipIntervals,
        thresholdMode = playerSettingsUiState.nextEpisodeThresholdMode,
        thresholdPercent = playerSettingsUiState.nextEpisodeThresholdPercent,
        thresholdMinutesBeforeEnd = playerSettingsUiState.nextEpisodeThresholdMinutesBeforeEnd,
    )
}

private const val NextEpisodeSearchLeadMs = 180_000L
private const val NextEpisodeSearchFraction = 0.95

/** The last 3 minutes or the last 5 % of an episode, whichever is shorter. */
internal fun isNextEpisodeSearchDue(positionMs: Long, durationMs: Long): Boolean =
    durationMs > 0L &&
        positionMs >= maxOf(durationMs - NextEpisodeSearchLeadMs, (durationMs * NextEpisodeSearchFraction).toLong())

/**
 * Looks up the sources of the next episode while this one is ending, so that they are there when auto-play moves on
 * or the card is tapped: the same request finds the running or finished search. Nothing is shown or started here,
 * and auto-play still begins at its own threshold.
 */
internal fun PlayerScreenRuntime.searchNextEpisodeSourcesIfDue() {
    if (showEpisodesPanel || episodeStreamsPanelState.showStreams) {
        // The panel shows and replaces the same result list; look again after it closes.
        nextEpisodeSearchedVideoId = null
        return
    }
    if (playbackSnapshotKey != activePlaybackKey || playbackSnapshot.isLoading ||
        !initialSeekApplied || isScrubbingTimeline || errorMessage != null
    ) return
    if (nextEpisodeCardDismissed || sleepTimer.blocksAutomaticNextEpisode) return
    if (nextEpisodeAutoPlaySearching || nextEpisodeAutoPlayCountdown != null) return
    val nextVideoId = nextEpisodeInfo?.takeIf { it.hasAired }?.videoId ?: return
    if (nextEpisodeSearchedVideoId == nextVideoId) return
    if (!isNextEpisodeSearchDue(playbackSnapshot.positionMs, playbackSnapshot.durationMs)) return
    val nextVideo = playerMetaVideos.firstOrNull { it.id == nextVideoId } ?: return
    nextEpisodeSearchedVideoId = nextVideoId
    val downloaded = DownloadsRepository.findPlayableDownload(
        parentMetaId = parentMetaId,
        seasonNumber = nextVideo.season,
        episodeNumber = nextVideo.episode,
        videoId = nextVideo.id,
    )
    if (downloaded != null) return
    scope.launch {
        PlayerStreamsRepository.loadEpisodeStreams(
            type = contentType ?: parentMetaType,
            videoId = nextVideo.id,
            season = nextVideo.season,
            episode = nextVideo.episode,
        )
    }
}

/**
 * A viewer who asked for the next episode gets the list at once when only the running source's own release group
 * would be accepted and it names none: waiting for every addon cannot change that.
 */
internal fun opensNextEpisodeListAtOnce(
    automatic: Boolean,
    bingeGroupOnly: Boolean,
    preferredBingeGroup: String?,
): Boolean = !automatic && bingeGroupOnly && preferredBingeGroup.isNullOrBlank()

/**
 * The time sources get to arrive. A viewer who asked for the next episode need not wait once one is chosen; an
 * automatic start keeps the full wait, so that sources found ahead of time do not cut off more of the ending.
 */
internal suspend fun waitForNextEpisodeSource(automatic: Boolean, timeoutMs: Long, chosen: Deferred<Unit>) {
    if (automatic) delay(timeoutMs) else withTimeoutOrNull(timeoutMs) { chosen.await() }
}

internal fun PlayerScreenRuntime.cancelNextEpisodeAutoPlay() {
    nextEpisodeAutoPlayJob?.cancel()
    nextEpisodeAutoPlayJob = null
    nextEpisodeAutoPlayAutomatic = false
    nextEpisodeAutoPlaySearching = false
    nextEpisodeAutoPlaySourceName = null
    nextEpisodeAutoPlayCountdown = null
}

internal fun CoroutineScope.launchPlayerNextEpisodeAutoPlay(
    previousJob: Job?,
    nextEpisodeInfo: NextEpisodeInfo?,
    allEpisodes: List<MetaVideo>,
    parentMetaId: String,
    parentMetaType: String,
    contentType: String?,
    settings: PlayerSettingsUiState,
    currentStreamBingeGroup: String?,
    /** Started by the end of the episode, not by the viewer. */
    automatic: Boolean,
    onDownloadedEpisodeSelected: (DownloadItem, MetaVideo) -> Unit,
    /** The source to play, and the ready ones after it, best first (automatic start only). */
    onEpisodeStreamSelected: (StreamItem, MetaVideo, List<StreamItem>) -> Unit,
    onManualSelectionRequired: (MetaVideo) -> Unit,
    onSearchingChanged: (Boolean) -> Unit,
    onSourceNameChanged: (String?) -> Unit,
    onCountdownChanged: (Int?) -> Unit,
    onNextEpisodeCardVisibleChanged: (Boolean) -> Unit,
): Job? {
    val nextVideoId = nextEpisodeInfo?.videoId ?: return null
    val nextVideo = allEpisodes.firstOrNull { video -> video.id == nextVideoId } ?: return null
    if (nextEpisodeInfo.hasAired != true) return null

    val downloadedNextEpisode = DownloadsRepository.findPlayableDownload(
        parentMetaId = parentMetaId,
        seasonNumber = nextVideo.season,
        episodeNumber = nextVideo.episode,
        videoId = nextVideo.id,
    )
    if (downloadedNextEpisode != null) {
        onDownloadedEpisodeSelected(downloadedNextEpisode, nextVideo)
        return null
    }

    previousJob?.cancel()
    onSearchingChanged(true)
    onSourceNameChanged(null)
    onCountdownChanged(null)

    val type = contentType ?: parentMetaType
    val shouldAutoSelectInManualMode =
        settings.streamAutoPlayMode == StreamAutoPlayMode.MANUAL &&
            (
                settings.streamAutoPlayNextEpisodeEnabled ||
                    settings.streamAutoPlayPreferBingeGroup
                )

    val bingeGroupOnlyManualMode =
        shouldAutoSelectInManualMode &&
            (!settings.streamAutoPlayNextEpisodeEnabled ||
                !settings.streamAutoPlayNextEpisodeFallbackEnabled) &&
            settings.streamAutoPlayPreferBingeGroup

    val effectiveMode = if (shouldAutoSelectInManualMode) {
        StreamAutoPlayMode.FIRST_STREAM
    } else {
        settings.streamAutoPlayMode
    }
    val effectiveSource = if (shouldAutoSelectInManualMode) {
        StreamAutoPlaySource.ALL_SOURCES
    } else {
        settings.streamAutoPlaySource
    }
    val effectiveSelectedAddons = if (shouldAutoSelectInManualMode) {
        emptySet()
    } else {
        settings.streamAutoPlaySelectedAddons
    }
    val effectiveSelectedPlugins = if (shouldAutoSelectInManualMode) {
        emptySet()
    } else {
        settings.streamAutoPlaySelectedPlugins
    }
    val effectiveRegex = if (shouldAutoSelectInManualMode) {
        ""
    } else {
        settings.streamAutoPlayRegex
    }
    val preferredBingeGroup = if (settings.streamAutoPlayPreferBingeGroup) {
        currentStreamBingeGroup
    } else {
        null
    }

    return launch {
        PlayerStreamsRepository.loadEpisodeStreams(
            type = type,
            videoId = nextVideo.id,
            season = nextVideo.season,
            episode = nextVideo.episode,
        )

        if (effectiveMode == StreamAutoPlayMode.MANUAL ||
            opensNextEpisodeListAtOnce(automatic, bingeGroupOnlyManualMode, preferredBingeGroup)
        ) {
            onSearchingChanged(false)
            onNextEpisodeCardVisibleChanged(false)
            onManualSelectionRequired(nextVideo)
            return@launch
        }

        val installedAddonNames = AddonRepository.uiState.value.addons
            .enabledAddons()
            .map { it.displayTitle }
            .toSet()
        val debridSettings = DebridSettingsRepository.snapshot()
        // The episode's runtime turns sizes into bitrates, as in the sources list: without it the order
        // could not hold a file against the comfortable bitrate ceiling.
        val ranking = settings.streamRanking(runtimeMinutes = nextVideo.runtime?.takeIf { it > 0 })
        val maxFileBytes = settings.streamAutoPlayMaxBytes()

        val timeoutSeconds = settings.streamAutoPlayTimeoutSeconds
        var autoSelectTriggered = false
        var selectedStream: StreamItem? = null
        val autoSelectSettled = CompletableDeferred<Unit>()

        fun settleAutoSelect() {
            if (!autoSelectSettled.isCompleted) {
                autoSelectSettled.complete(Unit)
            }
        }

        fun selectStream(stream: StreamItem) {
            autoSelectTriggered = true
            selectedStream = stream
            settleAutoSelect()
        }

        fun finishWithoutSelection() {
            autoSelectTriggered = true
            settleAutoSelect()
        }

        // The episode panel's sources are not filtered like the sources screen: without the listing filter a
        // source the sources screen hides (too few seeders, too small, below the minimum resolution) could win.
        val listingThresholds = settings.streamListingThresholds().forRequest(isEpisode = true)
        fun evaluateStreams(streams: List<StreamItem>) =
            StreamAutoPlaySelector.evaluateAutoPlayStream(
                streams = streams
                    .filter { StreamListingPolicy.rejectionBeforeVerification(it, listingThresholds) == null }
                    .ifEmpty { streams },
                mode = effectiveMode,
                regexPattern = effectiveRegex,
                source = effectiveSource,
                installedAddonNames = installedAddonNames,
                selectedAddons = effectiveSelectedAddons,
                selectedPlugins = effectiveSelectedPlugins,
                preferredBingeGroup = preferredBingeGroup,
                preferBingeGroupInSelection = settings.streamAutoPlayPreferBingeGroup,
                bingeGroupOnly = bingeGroupOnlyManualMode,
                debridEnabled = debridSettings.canResolvePlayableLinks,
                activeResolverProviderId = debridSettings.activeResolverProviderId,
                ranking = ranking,
                maxFileBytes = maxFileBytes,
            )

        fun trySelectStream(streams: List<StreamItem>): StreamItem? = evaluateStreams(streams).stream

        fun tryBingeGroupOnly(streams: List<StreamItem>): StreamItem? {
            if (preferredBingeGroup == null || !settings.streamAutoPlayPreferBingeGroup) return null
            return StreamAutoPlaySelector.selectAutoPlayStream(
                streams = streams,
                mode = effectiveMode,
                regexPattern = effectiveRegex,
                source = effectiveSource,
                installedAddonNames = installedAddonNames,
                selectedAddons = effectiveSelectedAddons,
                selectedPlugins = effectiveSelectedPlugins,
                preferredBingeGroup = preferredBingeGroup,
                preferBingeGroupInSelection = true,
                bingeGroupOnly = true,
                debridEnabled = debridSettings.canResolvePlayableLinks,
                activeResolverProviderId = debridSettings.activeResolverProviderId,
            )
        }

        val selectionCoordinator = NextEpisodeStreamSelectionCoordinator(
            selectAfterDelay = ::trySelectStream,
            selectPreferred = ::tryBingeGroupOnly,
        )

        fun applySelectionDecision(decision: NextEpisodeStreamSelectionDecision) {
            if (autoSelectTriggered) return
            when (decision) {
                is NextEpisodeStreamSelectionDecision.Selected -> selectStream(decision.stream)
                NextEpisodeStreamSelectionDecision.ManualSelection -> finishWithoutSelection()
                NextEpisodeStreamSelectionDecision.Waiting -> Unit
            }
        }

        val innerJob = launch {
            PlayerStreamsRepository.episodeStreamsState.collectLatest { state ->
                applySelectionDecision(selectionCoordinator.onStreamsChanged(state))
            }
        }

        val timeoutMs = timeoutSeconds * 1_000L
        val isBoundedTimeout = timeoutSeconds in 1..30

        if (isBoundedTimeout) {
            waitForNextEpisodeSource(automatic, timeoutMs, autoSelectSettled)
        }
        applySelectionDecision(
            selectionCoordinator.onSelectionDelayElapsed(PlayerStreamsRepository.episodeStreamsState.value),
        )
        val completed = withTimeoutOrNull(NEXT_EPISODE_HARD_TIMEOUT_MS) { autoSelectSettled.await() }
        innerJob.cancel()
        if (completed == null && !autoSelectTriggered) {
            val allStreams = PlayerStreamsRepository.episodeStreamsState.value.groups.flatMap { it.streams }
            trySelectStream(allStreams)?.let(::selectStream) ?: finishWithoutSelection()
        }

        val selected = selectedStream?.let { stream ->
            when (val result = DirectDebridPlaybackResolver.resolveToPlayableStream(stream, nextVideo.season, nextVideo.episode)) {
                is DirectDebridPlayableResult.Success -> result.stream
                else -> {
                    result.toastMessage()?.let { NuvioToastController.show(it) }
                    // Only an expired link gets better by asking every addon again.
                    if (result.callsForReload()) {
                        PlayerStreamsRepository.loadEpisodeStreams(
                            type = type,
                            videoId = nextVideo.id,
                            season = nextVideo.season,
                            episode = nextVideo.episode,
                            forceRefresh = true,
                        )
                    }
                    null
                }
            }
        }
        onSearchingChanged(false)
        if (selected != null) {
            onSourceNameChanged((selected.name?.takeIf { it.isNotBlank() } ?: selected.addonName).trim())
            for (i in 3 downTo 1) {
                onCountdownChanged(i)
                delay(1000)
            }
            val otherSources = if (automatic) {
                evaluateStreams(PlayerStreamsRepository.episodeStreamsState.value.groups.flatMap { it.streams })
                    .readyStreams.filterNot { it == selectedStream }
            } else {
                emptyList()
            }
            onEpisodeStreamSelected(selected, nextVideo, otherSources)
            onNextEpisodeCardVisibleChanged(false)
            onCountdownChanged(null)
            onSourceNameChanged(null)
        } else {
            onManualSelectionRequired(nextVideo)
            onNextEpisodeCardVisibleChanged(false)
        }
    }
}
