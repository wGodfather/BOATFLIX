package com.nuvio.app.features.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.nuvio.app.core.i18n.localizedP2pUnknownTorrentError
import com.nuvio.app.core.network.toUserMessage
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.core.ui.TvMode
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.p2p.P2P_PHASE_ENGINE_SLOW
import com.nuvio.app.features.p2p.P2pMeteredNetworkDialog
import com.nuvio.app.features.p2p.P2pMeteredWarning
import com.nuvio.app.features.p2p.P2pSettingsRepository
import com.nuvio.app.features.p2p.P2pStreamRequest
import com.nuvio.app.features.p2p.P2pStreamingEngine
import com.nuvio.app.features.p2p.P2pStreamingState
import com.nuvio.app.features.p2p.isP2pNetworkMetered
import com.nuvio.app.features.player.skip.AutoSkipSegmentType
import com.nuvio.app.features.player.skip.NextEpisodeInfo
import com.nuvio.app.features.player.skip.PlayerNextEpisodeRules
import com.nuvio.app.features.player.skip.SkipIntroRepository
import com.nuvio.app.features.player.skip.SkipIntervalLookup
import com.nuvio.app.features.player.skip.autoSkipKey
import com.nuvio.app.features.player.skip.autoSkipKeysCompletedBy
import com.nuvio.app.features.player.skip.resolveSkipIntervalLookup
import com.nuvio.app.features.player.skip.shouldAutoSkip
import com.nuvio.app.features.player.skip.internalSkipAction
import com.nuvio.app.features.player.skip.intervalsAtSeekPositions
import com.nuvio.app.features.streams.BingeGroupCacheRepository
import com.nuvio.app.features.streams.StreamLinkCacheRepository
import com.nuvio.app.features.streams.StreamItem
import com.nuvio.app.features.streams.hasLikelyExpiringPlaybackCredentials
import com.nuvio.app.features.tracking.TrackingScrobbleAction
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import com.nuvio.app.isDesktop
import com.nuvio.app.features.watchprogress.buildPlaybackVideoId
import com.nuvio.app.features.watching.application.WatchingState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString

@Composable
internal fun PlayerScreenRuntime.BindPlayerRuntimeEffects() {
    val currentFeedback = liveGestureFeedback ?: gestureFeedback
    LaunchedEffect(currentFeedback) {
        if (currentFeedback != null) {
            renderedGestureFeedback = currentFeedback
        }
    }

    LaunchedEffect(parentMetaType, parentMetaId) {
        playerMeta = MetaDetailsRepository.peek(parentMetaType, parentMetaId)
        playerMetaVideos = playerMeta?.videos.orEmpty()
        if (playerMetaVideos.isEmpty()) {
            MetaDetailsRepository.fetch(parentMetaType, parentMetaId)?.let { meta ->
                playerMeta = meta
                playerMetaVideos = meta.videos
            }
        }
    }

    LaunchedEffect(metaUiState.meta, parentMetaType, parentMetaId) {
        val currentMeta = metaUiState.meta ?: return@LaunchedEffect
        if (currentMeta.type == parentMetaType && currentMeta.id == parentMetaId) {
            playerMeta = currentMeta
            playerMetaVideos = currentMeta.videos
        }
    }

    LaunchedEffect(currentStreamBingeGroup, parentMetaId) {
        val bg = currentStreamBingeGroup
        if (bg != null && parentMetaId.isNotBlank()) {
            BingeGroupCacheRepository.save(parentMetaId, bg)
        }
    }

    // The sources auto-play may still try when the one it started fails before it plays. A source the user
    // picked has no plan, and the plan ends once playback has started.
    var autoPlayFallback by remember { mutableStateOf(PlayerAutoPlayFallbackStore.take(activeSourceUrl)) }

    LaunchedEffect(activePlaybackKey, activeSourceUrl, activeSourceAudioUrl, activeSourceHeaders, activeSourceResponseHeaders) {
        // The next episode, started by auto-play, brings its own plan.
        PlayerAutoPlayFallbackStore.take(activeSourceUrl)?.let { plan -> autoPlayFallback = plan }
        nextEpisodeSearchedVideoId = null
        errorMessage = null
        playerController = null
        playerControllerSourceUrl = null
        playbackSnapshot = PlayerPlaybackSnapshot()
        playbackSnapshotKey = null
        cancelNextEpisodeAutoPlay()
        cancelRemoteSeek()
        isScrubbingTimeline = false
        scrubbingPositionMs = null
        liveGestureFeedback = null
        renderedGestureFeedback = null
        lockedOverlayVisible = false
        credentialRefreshJob?.cancel()
        credentialRefreshJob = null
        credentialRefreshAttemptedSourceUrl = null
        initialLoadCompleted = false
        lastProgressPersistEpochMs = 0L
        previousIsPlaying = false
        pendingSeekScrobbleRestart = false
        seekProgressSyncJob?.cancel()
        seekProgressSyncJob = null
        accumulatedSeekResetJob?.cancel()
        accumulatedSeekResetJob = null
        accumulatedSeekState = null
        speedBoostRestoreSpeed = null
        preferredAudioSelectionApplied = false
        appliedAudioPreferences = null
        preferredSubtitleSelectionApplied = false
        isUserExplicitAudioSelection = false
        isUserExplicitSubtitleSelection = false
        hasScannedTextTracksOnce = false
        selectedSubtitleIndex = -1
        selectedAddonSubtitleId = null
        useCustomSubtitles = false
        showSourcesPanel = false
        showEpisodesPanel = false
        episodeStreamsPanelState = EpisodeStreamsPanelState()
        PlayerStreamsRepository.clearEpisodeStreams()
        SubtitleRepository.clear()
        autoFetchedAddonSubtitlesForKey = null
        WatchProgressRepository.ensureLoaded()
    }

    // The answer to the metered-network question that is open, if any.
    var meteredNetworkAnswer by remember { mutableStateOf<CompletableDeferred<Boolean>?>(null) }

    LaunchedEffect(
        activeTorrentInfoHash,
        activeTorrentFileIdx,
        activeTorrentFilename,
        activeTorrentTrackers,
        activeSeasonNumber,
        activeEpisodeNumber,
        activeVideoId,
        p2pSettingsUiState.p2pEnabled,
        p2pRetryNonce,
    ) {
        val infoHash = activeTorrentInfoHash
        if (infoHash == null) {
            p2pResolvedSourceUrl = null
            P2pStreamingEngine.stopStream()
            return@LaunchedEffect
        }
        if (!P2pSettingsRepository.isVisible || !p2pSettingsUiState.p2pEnabled) {
            p2pResolvedSourceUrl = null
            P2pStreamingEngine.stopStream()
            return@LaunchedEffect
        }

        p2pResolvedSourceUrl = null
        val requestedFileIdx = activeTorrentFileIdx
        val requestedFilename = activeTorrentFilename
        val requestedTrackers = activeTorrentTrackers
        val requestedSeason = activeSeasonNumber
        val requestedEpisode = activeEpisodeNumber
        val requestedVideoId = activeVideoId
        errorMessage = null
        playerController = null
        playerControllerSourceUrl = null
        playbackSnapshot = PlayerPlaybackSnapshot()
        initialLoadCompleted = false

        if (P2pMeteredWarning.isNeeded(p2pSettingsUiState, isP2pNetworkMetered())) {
            // Nothing is downloaded while the question is open.
            P2pStreamingEngine.stopStream()
            val answer = CompletableDeferred<Boolean>()
            meteredNetworkAnswer = answer
            val proceed = try {
                answer.await()
            } finally {
                if (meteredNetworkAnswer === answer) meteredNetworkAnswer = null
            }
            if (!proceed) {
                // The user's own decision: no other source is tried for them.
                autoPlayFallback = null
                errorMessage = getString(Res.string.player_error_p2p_metered_cancelled)
                controlsVisible = !playerControlsLocked
                initialLoadCompleted = true
                return@LaunchedEffect
            }
            P2pMeteredWarning.accept()
        }

        try {
            val localUrl = P2pStreamingEngine.startStream(
                P2pStreamRequest(
                    infoHash = infoHash,
                    fileIdx = requestedFileIdx,
                    filename = requestedFilename,
                    trackers = requestedTrackers,
                    seasonNumber = requestedSeason,
                    episodeNumber = requestedEpisode,
                    startFraction = startFractionOrNull(),
                ),
            )
            if (activeTorrentInfoHash == infoHash && activeTorrentFileIdx == requestedFileIdx &&
                activeTorrentFilename == requestedFilename && activeSeasonNumber == requestedSeason &&
                activeEpisodeNumber == requestedEpisode && activeVideoId == requestedVideoId) {
                activeSourceAudioUrl = null
                activeSourceHeaders = emptyMap()
                activeSourceResponseHeaders = emptyMap()
                p2pResolvedSourceUrl = localUrl
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            // Without a known reason say what helps instead of "Unknown".
            errorMessage = error.toUserMessage("")?.takeIf { it.isNotBlank() }
                ?.let { reason -> getString(Res.string.player_error_failed_start_torrent, reason) }
                ?: getString(Res.string.v151_player_torrent_start_failed)
            controlsVisible = !playerControlsLocked
            initialLoadCompleted = true
        }
    }

    meteredNetworkAnswer?.let { answer ->
        P2pMeteredNetworkDialog(
            onContinue = { answer.complete(true) },
            onCancel = { answer.complete(false) },
        )
    }

    LaunchedEffect(p2pStreamingState, activeTorrentInfoHash) {
        val state = p2pStreamingState
        if (activeTorrentInfoHash != null && state is P2pStreamingState.Error) {
            // Without an engine every other torrent fails the same way.
            if (state.engineFailed) autoPlayFallback = null
            cancelRemoteSeek()
            keepPlayedPositionForRecovery()
            p2pResolvedSourceUrl = null
            playerController = null
            playerControllerSourceUrl = null
            playbackSnapshot = PlayerPlaybackSnapshot()
            initialLoadCompleted = true
            errorMessage = if (state.message.isBlank() || state.message == localizedP2pUnknownTorrentError()) {
                getString(Res.string.v151_player_torrent_failed)
            } else {
                getString(Res.string.player_error_torrent, state.message)
            }
            controlsVisible = !playerControlsLocked
        }
    }

    LaunchedEffect(playbackSnapshot.isPlaying, playbackSnapshot.isLoading, playbackSnapshotKey) {
        if (playbackSnapshot.isPlaying && !playbackSnapshot.isLoading && playbackSnapshotKey == activePlaybackKey) {
            autoPlayFallback = null
        }
    }

    LaunchedEffect(errorMessage, activeSourceUrl) {
        if (errorMessage == null || autoPlayFallback == null) return@LaunchedEffect
        delay(AUTO_PLAY_FALLBACK_SETTLE_MS)
        val failedSourceUrl = activeSourceUrl
        val step = autoPlayFallback?.nextStep(failedSourceUrl) { stream -> autoPlayFallbackSourceUrl(stream) }
        if (step == null) {
            autoPlayFallback = null
            return@LaunchedEffect
        }
        val notice = getString(
            Res.string.player_auto_play_trying_next_source,
            step.stream.streamLabel.replace('\n', ' '),
        )
        autoPlayFallback = step.plan
        showPlayerNotice(notice)
        // The same switch as picking the source in the panel: it keeps the position playback was to start from.
        switchToSource(step.stream)
        if (activeSourceUrl != failedSourceUrl) errorMessage = null
    }

    val playerLifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(activePlaybackKey, activeSourceUrl, p2pRetryNonce) {
        startStallOffered = false
        startStallAnswered = false
        startWaitedMs = 0L
        startKeptWaitingAtMs = 0L
        if (activeTorrentInfoHash == null) return@LaunchedEffect
        var receivedBytes = 0L
        var lastDataAtMs: Long? = null
        while (true) {
            delay(START_STALL_TICK_MS)
            if (errorMessage != null) {
                startStallOffered = false
                continue
            }
            if (initialLoadCompleted) break
            // The engine itself is still opening: another source would only wait for the same engine.
            if ((p2pStreamingState as? P2pStreamingState.Connecting)?.phase == P2P_PHASE_ENGINE_SLOW) continue
            // Time only counts while the user is looking at the opening screen.
            if (meteredNetworkAnswer != null || showSourcesPanel || showEpisodesPanel ||
                !playerLifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            ) continue
            startWaitedMs += START_STALL_TICK_MS
            val bytes = p2pStreamingState.receivedVideoBytes()
            if (bytes > receivedBytes) {
                receivedBytes = bytes
                lastDataAtMs = startWaitedMs
            }
            val canTryNextSource = !startStallAnswered &&
                autoPlayFallback?.nextStep(activeSourceUrl) { stream -> autoPlayFallbackSourceUrl(stream) } != null
            when (startStallAction(startWaitedMs, lastDataAtMs, startKeptWaitingAtMs, canTryNextSource)) {
                StartStallAction.None -> Unit
                // Stays until it is answered or playback starts: buttons must not vanish under the user.
                StartStallAction.Offer -> startStallOffered = true
                // Reported like any failed start; the effect above then switches the source.
                StartStallAction.NextSource -> {
                    val message = getString(startStallMessage(p2pStreamingState))
                    if (!initialLoadCompleted && errorMessage == null) errorMessage = message
                }
            }
        }
        startStallOffered = false
    }

    LaunchedEffect(playbackSession.videoId) {
        subtitleDelayMs = PlayerTrackPreferenceStorage.loadSubtitleDelayMs(playbackSession.videoId) ?: 0
        subtitleAutoSyncState = SubtitleAutoSyncUiState()
    }

    LaunchedEffect(playerController, subtitleDelayMs) {
        playerController?.setSubtitleDelayMs(subtitleDelayMs)
    }

    LaunchedEffect(selectedAddonSubtitleId, useCustomSubtitles, activeSourceUrl) {
        subtitleAutoSyncState = SubtitleAutoSyncUiState()
    }

    LaunchedEffect(playerController, subtitleStyle, playerSettingsUiState.useLibass) {
        playerController?.applySubtitleStyle(subtitleStyle, playerSettingsUiState.useLibass)
    }

    val subtitlePreferenceKey = listOf(
        playerSettingsUiState.preferredSubtitleLanguage,
        playerSettingsUiState.secondaryPreferredSubtitleLanguage.orEmpty(),
        subtitleStyle.useForcedSubtitles,
    ).joinToString("|")
    var lastSubtitlePreferenceKey by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(
        playerController,
        subtitlePreferenceKey,
        preferredSubtitleSelectionApplied,
        selectedSubtitleIndex,
        selectedAddonSubtitleId,
        useCustomSubtitles,
    ) {
        val controller = playerController ?: return@LaunchedEffect
        val preferenceChanged = lastSubtitlePreferenceKey != null &&
            lastSubtitlePreferenceKey != subtitlePreferenceKey
        lastSubtitlePreferenceKey = subtitlePreferenceKey

        controller.applySubtitlePreferences(
            preferredLanguage = playerSettingsUiState.preferredSubtitleLanguage,
            secondaryPreferredLanguage = playerSettingsUiState.secondaryPreferredSubtitleLanguage,
            useForcedSubtitles = subtitleStyle.useForcedSubtitles,
            autoSelectionApplied = preferredSubtitleSelectionApplied,
            hasActiveSubtitle = selectedSubtitleIndex >= 0 || selectedAddonSubtitleId != null,
            useCustomSubtitles = useCustomSubtitles,
        )

        if (preferenceChanged) {
            preferredSubtitleSelectionApplied = false
            refreshTracks()
        }
    }

    LaunchedEffect(
        playerController,
        playerControllerSourceUrl,
        playingSourceUrl,
        title,
        activeStreamTitle,
        activeSeasonNumber,
        activeEpisodeNumber,
        activeEpisodeTitle,
        poster,
        background,
    ) {
        val controller = playerController ?: return@LaunchedEffect
        if (playerControllerSourceUrl != playingSourceUrl) return@LaunchedEffect
        controller.updateNowPlayingMetadata(buildNowPlayingInfo())
    }

    LaunchedEffect(
        activeSourceUrl,
        addonSubtitleFetchKey,
    ) {
        if (activeSourceUrl.startsWith("file:") && externalSubtitles.isNotEmpty()) return@LaunchedEffect
        val fetchKey = addonSubtitleFetchKey ?: return@LaunchedEffect
        if (autoFetchedAddonSubtitlesForKey == fetchKey) return@LaunchedEffect
        autoFetchedAddonSubtitlesForKey = fetchKey
        fetchAddonSubtitlesForActiveItem()
    }

    LaunchedEffect(playerController, playerControllerSourceUrl, playingSourceUrl, preferredAudioLanguageTargets) {
        if (playerControllerSourceUrl == playingSourceUrl) {
            applyPreferredAudioTrack(preferredAudioLanguageTargets)
        }
    }

    LaunchedEffect(playbackSnapshot.isLoading, playerController, preferredAudioLanguageTargets) {
        if (!playbackSnapshot.isLoading && playerController != null) {
            refreshTracks()
        }
    }

    LaunchedEffect(
        playerController,
        playbackSnapshot.isLoading,
        preferredAudioSelectionApplied,
        preferredSubtitleSelectionApplied,
        trackPreferenceRestoreApplied,
        addonSubtitles,
        isLoadingAddonSubtitles,
    ) {
        if (playerController == null || playbackSnapshot.isLoading) {
            return@LaunchedEffect
        }
        if (trackPreferenceRestoreApplied && preferredAudioSelectionApplied && preferredSubtitleSelectionApplied) {
            return@LaunchedEffect
        }

        repeat(10) {
            refreshTracks()
            if (trackPreferenceRestoreApplied && preferredAudioSelectionApplied && preferredSubtitleSelectionApplied) {
                return@LaunchedEffect
            }
            delay(300)
        }
    }

    LaunchedEffect(
        playerController,
        playerControllerSourceUrl,
        playbackSnapshot.isLoading,
        playbackSnapshot.durationMs,
        activeInitialPositionMs,
        activeInitialProgressFraction,
        initialSeekApplied,
    ) {
        val controller = playerController ?: return@LaunchedEffect
        if (playerControllerSourceUrl != playingSourceUrl) return@LaunchedEffect
        // mpv can seek as soon as the file is open (duration known). Waiting for the first buffering
        // to finish only fetched data at position 0 that the resume seek then threw away.
        val canSeekWhileLoading = isDesktop && playbackSnapshot.durationMs > 0L
        if (initialSeekApplied || (playbackSnapshot.isLoading && !canSeekWhileLoading)) return@LaunchedEffect

        val progressFraction = activeInitialProgressFraction
            ?.takeIf { it > 0f }
            ?.coerceIn(0f, 1f)
        val targetPositionMs = when {
            activeInitialPositionMs > 0L -> activeInitialPositionMs
            progressFraction != null && playbackSnapshot.durationMs > 0L -> {
                (playbackSnapshot.durationMs.toDouble() * progressFraction.toDouble()).toLong()
            }
            progressFraction != null -> return@LaunchedEffect
            else -> 0L
        }
        if (targetPositionMs <= 0L) {
            initialSeekApplied = true
            return@LaunchedEffect
        }
        if (isDesktop && activeInitialPositionMs > 0L) {
            initialSeekApplied = true
            return@LaunchedEffect
        }

        controller.seekTo(targetPositionMs)
        initialSeekApplied = true
    }

    BindPlayerUiVisibilityEffects()
    BindPlayerMetadataAndSkipEffects()

    // Time-driven, not recomposition-driven: recomposition stops while the app is in the
    // background (e.g. audio continuing with a now-playing session), a plain delay loop does not.
    LaunchedEffect(Unit) {
        while (true) {
            delay(PlaybackProgressTickCheckIntervalMs)
            persistPlaybackProgressTick()
        }
    }

    // Going to the background pauses the engine, but the pause flush above runs in a recomposition,
    // which does not happen until the app is visible again. Save the position locally right away, so a
    // kill or swipe-away in the background keeps it.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) persistPlaybackProgressNow()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    DisposableEffect(playbackSession.videoId, activeSourceUrl, activeSourceAudioUrl) {
        val effectVideoId = playbackSession.videoId
        val effectSourceUrl = activeSourceUrl
        val effectSourceAudioUrl = activeSourceAudioUrl
        onDispose {
            if (
                playbackSession.videoId == effectVideoId &&
                activeSourceUrl == effectSourceUrl &&
                activeSourceAudioUrl == effectSourceAudioUrl
            ) {
                flushWatchProgress()
            }
        }
    }

    DisposableEffect(Unit) {
        PlayerStreamsRepository.pauseSearchForPlayback()
        onDispose {
            playerController?.clearNowPlayingInfo()
            // Desktop keeps the TorrServer process (and its warm DHT) for the next stream; it stops
            // at application exit. Android drops the torrent here and closes its engine after a grace
            // period (see its shutdown()); iOS shuts its engine down here as before.
            if (isDesktop) P2pStreamingEngine.stopStream() else P2pStreamingEngine.shutdown()
            PlayerStreamsRepository.clearAll()
        }
    }
}

@Composable
private fun PlayerScreenRuntime.BindPlayerUiVisibilityEffects() {
    LaunchedEffect(
        controlsVisible,
        controlsActivityTick,
        isScrubbingTimeline,
        playbackSnapshot.isPlaying,
        playbackSnapshot.isLoading,
        showParentalGuide,
        errorMessage,
        TvMode.isTv && tvOverlayOpen,
    ) {
        if (
            !controlsVisible ||
            isScrubbingTimeline ||
            !playbackSnapshot.isPlaying ||
            playbackSnapshot.isLoading ||
            showParentalGuide ||
            errorMessage != null ||
            // TV: keep the controls while a menu is open, so closing it returns to them.
            (TvMode.isTv && tvOverlayOpen)
        ) {
            return@LaunchedEffect
        }
        delay(3500)
        controlsVisible = false
    }

    LaunchedEffect(playerControlsLocked, lockedOverlayVisible) {
        if (!playerControlsLocked || !lockedOverlayVisible) return@LaunchedEffect
        delay(PlayerLockedOverlayDurationMs)
        lockedOverlayVisible = false
    }

    LaunchedEffect(
        playerSettingsUiState.pauseOverlayEnabled,
        playbackSnapshot.isPlaying,
        playbackSnapshot.isLoading,
        playbackSnapshot.durationMs,
        errorMessage,
    ) {
        pausedOverlayVisible = false
        if (!playerSettingsUiState.pauseOverlayEnabled || playbackSnapshot.isPlaying || playbackSnapshot.isLoading || playbackSnapshot.durationMs <= 0L || errorMessage != null) {
            return@LaunchedEffect
        }
        delay(5000)
        pausedOverlayVisible = true
    }

    LaunchedEffect(
        playbackSnapshot.positionMs,
        playbackSnapshot.isPlaying,
        playbackSnapshot.isLoading,
        playbackSnapshot.isEnded,
        playbackSnapshot.durationMs,
    ) {
        if (playbackSnapshot.isEnded) {
            flushWatchProgress(TrackingScrobbleAction.STOP)
            previousIsPlaying = false
            pendingSeekScrobbleRestart = false
            return@LaunchedEffect
        }

        if (previousIsPlaying && !playbackSnapshot.isPlaying && !playbackSnapshot.isLoading) {
            pendingSeekScrobbleRestart = false
            flushWatchProgress(TrackingScrobbleAction.PAUSE)
        }

        if (playbackSnapshot.isPlaying && pendingSeekScrobbleRestart) {
            pendingSeekScrobbleRestart = false
            if (hasRequestedScrobbleStartForCurrentItem) {
                emitTrackingSeekScrobbleStart()
            } else {
                emitTrackingScrobbleStart()
            }
        } else if (!previousIsPlaying && playbackSnapshot.isPlaying) {
            emitTrackingScrobbleStart()
        }

        if (!playbackSnapshot.isLoading) {
            previousIsPlaying = playbackSnapshot.isPlaying
        }
    }
}

@Composable
private fun PlayerScreenRuntime.BindPlayerMetadataAndSkipEffects() {
    LaunchedEffect(activeVideoId, activeSeasonNumber, activeEpisodeNumber, parentMetaId, parentMetaType) {
        parentalWarnings = emptyList()
        showParentalGuide = false
        parentalGuideHasShown = false
        playbackStartedForParentalGuide = false

        val imdbId = resolveParentalGuideImdbId() ?: return@LaunchedEffect
        val guide = ParentalGuideRepository.getParentalGuide(imdbId) ?: return@LaunchedEffect
        parentalWarnings = buildParentalWarnings(guide, parentalGuideLabels)

        if (playbackSnapshot.isPlaying) {
            tryShowParentalGuide()
        }
    }

    LaunchedEffect(playbackSnapshot.isPlaying, parentalWarnings) {
        if (playbackSnapshot.isPlaying) {
            tryShowParentalGuide()
        }
    }

    LaunchedEffect(
        activeVideoId,
        activeSeasonNumber,
        activeEpisodeNumber,
        parentMetaId,
        parentMetaType,
        contentType,
        playerSettingsUiState.skipIntroEnabled,
    ) {
        skipIntervals = emptyList()
        autoSkippedIntervals.clear()
        lastManualSkipSeekPositions = null
        activeSkipInterval = null
        skipIntervalDismissed = false
        autoSkippedIntervalKeys.clear()
        playerNotificationMessage = ""
        showNextEpisodeCard = false
        nextEpisodeCardDismissed = false
        cancelNextEpisodeAutoPlay()

        if (!playerSettingsUiState.skipIntroEnabled) return@LaunchedEffect

        if ((contentType ?: parentMetaType).equals("movie", ignoreCase = true)) {
            skipIntervals = SkipIntroRepository.getMovieSkipIntervals(parentMetaId, activeVideoId)
            return@LaunchedEffect
        }

        val lookup = resolveSkipIntervalLookup(
            videoId = activeVideoId,
            season = activeSeasonNumber,
            episode = activeEpisodeNumber,
        ) ?: return@LaunchedEffect

        launch {
            val imdbFromContent = parentMetaId.takeIf { it.startsWith("tt") }
                ?: (metaUiState.meta ?: playerMeta)
                    ?.takeIf { it.id == parentMetaId }
                    ?.imdbId
                    ?.takeIf { it.startsWith("tt") }
            val intervals = when (lookup) {
                is SkipIntervalLookup.Imdb -> SkipIntroRepository.getSkipIntervals(
                    imdbId = lookup.imdbId,
                    season = lookup.season,
                    episode = lookup.episode,
                )
                is SkipIntervalLookup.Mal -> SkipIntroRepository.getSkipIntervalsForMal(
                    malId = lookup.malId,
                    episode = lookup.episode,
                    imdbId = imdbFromContent,
                    imdbSeason = activeSeasonNumber,
                    imdbEpisode = activeEpisodeNumber ?: lookup.episode,
                )
                is SkipIntervalLookup.Kitsu -> SkipIntroRepository.getSkipIntervalsForKitsu(
                    kitsuId = lookup.kitsuId,
                    episode = lookup.episode,
                    imdbId = imdbFromContent,
                    imdbSeason = activeSeasonNumber,
                    imdbEpisode = activeEpisodeNumber ?: lookup.episode,
                )
            }
            skipIntervals = intervals
        }
    }

    LaunchedEffect(
        playbackSnapshot.positionMs,
        playbackSnapshot.isLoading,
        skipIntervals,
        playerSettingsUiState.autoSkipSegmentTypes,
        playerController,
        initialLoadCompleted,
        activeInitialPositionMs,
        activeInitialProgressFraction,
        playbackSnapshot.durationMs,
        playbackSnapshot.isPlaying,
        playerSettingsUiState.skipIntroEnabled,
        isScrubbingTimeline,
        initialSeekApplied,
        lastManualSkipSeekPositions,
        playerControllerSourceUrl,
        playingSourceUrl,
    ) {
        if (skipIntervals.isEmpty()) {
            activeSkipInterval = null
            return@LaunchedEffect
        }
        val initialProgressFraction = activeInitialProgressFraction
        val initialPlaybackPositionMs = when {
            activeInitialPositionMs > 0L -> activeInitialPositionMs
            initialProgressFraction != null && playbackSnapshot.durationMs > 0L -> {
                val fraction = initialProgressFraction.coerceIn(0f, 1f)
                (playbackSnapshot.durationMs.toDouble() * fraction.toDouble()).toLong()
            }
            else -> 0L
        }
        autoSkippedIntervalKeys += skipIntervals.autoSkipKeysCompletedBy(initialPlaybackPositionMs)
        val positionSec = playbackSnapshot.positionMs / 1000.0
        lastManualSkipSeekPositions?.let { (fromMs, toMs) ->
            autoSkippedIntervals += skipIntervals.intervalsAtSeekPositions(fromMs, toMs)
        }
        val current = skipIntervals.firstOrNull { interval ->
            positionSec >= interval.startTime && positionSec < interval.endTime &&
                interval.internalSkipAction(skipIntervals, playbackSnapshot.durationMs) != null
        }
        if (current != activeSkipInterval) {
            activeSkipInterval = current
            if (current != null) skipIntervalDismissed = false
        }
        if (current != null) {
            val segmentType = AutoSkipSegmentType.fromSkipIntervalType(current.type)
            val intervalKey = current.autoSkipKey()
            val controller = playerController
            if (
                playerControllerSourceUrl == playingSourceUrl &&
                playerSettingsUiState.skipIntroEnabled &&
                playbackSnapshot.isPlaying &&
                !isScrubbingTimeline && initialSeekApplied &&
                current.shouldAutoSkip(playerSettingsUiState.autoSkipSegmentTypes) &&
                current !in autoSkippedIntervals &&
                initialLoadCompleted &&
                !playbackSnapshot.isLoading &&
                controller != null &&
                segmentType != null &&
                segmentType in playerSettingsUiState.autoSkipSegmentTypes &&
                intervalKey !in autoSkippedIntervalKeys
            ) {
                val durationMs = playbackSnapshot.durationMs
                val rawMs = current.internalSkipAction(skipIntervals, durationMs)?.targetMs ?: return@LaunchedEffect
                val seekPositionMs = if (durationMs > 0L) rawMs.coerceAtMost(durationMs - 1) else rawMs
                if (!controller.trySeekTo(seekPositionMs)) return@LaunchedEffect
                autoSkippedIntervalKeys.add(intervalKey)
                autoSkippedIntervals.add(current)
                scheduleProgressSyncAfterSeek()
                skipIntervalDismissed = true
                showPlayerNotice(
                    getString(
                        when (segmentType) {
                            AutoSkipSegmentType.INTRO -> Res.string.player_auto_skip_intro_notification
                            AutoSkipSegmentType.RECAP -> Res.string.player_auto_skip_recap_notification
                            AutoSkipSegmentType.OUTRO, AutoSkipSegmentType.MOVIE_CREDITS -> Res.string.player_auto_skip_outro_notification
                        },
                        formatPlaybackTime(seekPositionMs),
                    ),
                )
            }
        }
    }

    LaunchedEffect(
        playerMetaVideos,
        activeSeasonNumber,
        activeEpisodeNumber,
        watchProgressUiState.entries,
        watchedUiState.watchedKeys,
    ) {
        if (!isSeries || playerMetaVideos.isEmpty()) {
            nextEpisodeInfo = null
            return@LaunchedEffect
        }
        val curSeason = activeSeasonNumber ?: return@LaunchedEffect
        val curEpisode = activeEpisodeNumber ?: return@LaunchedEffect
        val nextVideo = PlayerNextEpisodeRules.resolveNextEpisode(
            videos = playerMetaVideos,
            currentSeason = curSeason,
            currentEpisode = curEpisode,
        )
        val nextSeason = nextVideo?.season
        val nextEpisode = nextVideo?.episode
        nextEpisodeInfo = if (nextVideo != null && nextSeason != null && nextEpisode != null) {
            val playbackVideoId = buildPlaybackVideoId(
                parentMetaId = parentMetaId,
                seasonNumber = nextSeason,
                episodeNumber = nextEpisode,
                fallbackVideoId = nextVideo.id,
            )
            val isWatched = watchProgressUiState.progressForVideo(
                videoId = playbackVideoId,
                parentMetaId = parentMetaId,
                seasonNumber = nextSeason,
                episodeNumber = nextEpisode,
            )?.isEffectivelyCompleted == true || WatchingState.isEpisodeWatched(
                watchedKeys = watchedUiState.watchedKeys,
                metaType = parentMetaType,
                metaId = parentMetaId,
                episode = nextVideo,
            )
            NextEpisodeInfo(
                videoId = nextVideo.id,
                season = nextSeason,
                episode = nextEpisode,
                title = nextVideo.title,
                thumbnail = nextVideo.thumbnail,
                overview = nextVideo.overview,
                released = nextVideo.released,
                hasAired = PlayerNextEpisodeRules.hasEpisodeAired(nextVideo.released),
                isWatched = isWatched,
                unairedMessage = if (!PlayerNextEpisodeRules.hasEpisodeAired(nextVideo.released)) {
                    "$airsPrefix ${nextVideo.released ?: tbaLabel}"
                } else null,
            )
        } else null
    }

    LaunchedEffect(
        activePlaybackKey,
        playbackSnapshot,
        playbackSnapshotKey,
        initialSeekApplied,
        isScrubbingTimeline,
        errorMessage,
        nextEpisodeInfo,
        skipIntervals,
        playerSettingsUiState.nextEpisodeThresholdMode,
        playerSettingsUiState.nextEpisodeThresholdPercent,
        playerSettingsUiState.nextEpisodeThresholdMinutesBeforeEnd,
        playerSettingsUiState.streamAutoPlayNextEpisodeEnabled,
        nextEpisodeCardDismissed,
    ) {
        searchNextEpisodeSourcesIfDue()
        val shouldShow = nextEpisodeInfo != null && !nextEpisodeCardDismissed && isAtNextEpisodeThreshold()
        if (nextEpisodeAutoPlayAutomatic &&
            (!shouldShow || !playerSettingsUiState.streamAutoPlayNextEpisodeEnabled)
        ) {
            cancelNextEpisodeAutoPlay()
        }
        if (shouldShow && !showNextEpisodeCard) {
            showNextEpisodeCard = true
            if (playerSettingsUiState.streamAutoPlayNextEpisodeEnabled && nextEpisodeInfo?.hasAired == true) {
                playNextEpisode(automatic = true)
            }
        } else if (!shouldShow) {
            showNextEpisodeCard = false
        }
    }
}

/** A short notice over the video. */
private fun PlayerScreenRuntime.showPlayerNotice(message: String) {
    if (isDesktop) {
        // The desktop player draws its own controls; this is their notification.
        playerNotificationMessage = message
        playerNotificationToken += 1L
    } else {
        NuvioToastController.show(message)
    }
}

private fun PlayerScreenRuntime.buildNowPlayingInfo(): PlayerNowPlayingInfo {
    val isEpisode = activeSeasonNumber != null && activeEpisodeNumber != null
    return PlayerNowPlayingInfo(
        title = title.ifBlank { activeStreamTitle },
        subtitle = buildNowPlayingSubtitle(
            isEpisode = isEpisode,
            seasonNumber = activeSeasonNumber,
            episodeNumber = activeEpisodeNumber,
            episodeTitle = activeEpisodeTitle,
        ),
        artworkUrl = firstNonBlankUrl(poster, background),
    )
}

private fun buildNowPlayingSubtitle(
    isEpisode: Boolean,
    seasonNumber: Int?,
    episodeNumber: Int?,
    episodeTitle: String?,
): String? {
    if (!isEpisode) return null

    val episodeParts = buildList {
        if (seasonNumber != null && episodeNumber != null) {
            add("S${seasonNumber}E${episodeNumber}")
        }
        episodeTitle?.takeIf { it.isNotBlank() }?.let { add(it) }
    }

    return when (episodeParts.size) {
        0 -> null
        1 -> episodeParts.first()
        else -> "${episodeParts[0]} - ${episodeParts[1]}"
    }
}

private fun firstNonBlankUrl(vararg values: String?): String? =
    values.firstOrNull { !it.isNullOrBlank() }?.trim()

internal fun PlayerScreenRuntime.removeFailedStreamFromCache() {
    val currentVideoId = activeVideoId ?: return
    val cacheKey = StreamLinkCacheRepository.contentKey(
        type = contentType ?: parentMetaType,
        videoId = currentVideoId,
        parentMetaId = parentMetaId,
        season = activeSeasonNumber,
        episode = activeEpisodeNumber,
    )
    StreamLinkCacheRepository.remove(cacheKey)
}

internal fun PlayerScreenRuntime.tryRefreshCredentialedSourceAfterError(message: String?): Boolean {
    val failedUrl = activeSourceUrl
    if (!failedUrl.hasLikelyExpiringPlaybackCredentials()) return false
    if (credentialRefreshJob?.isActive == true) return true
    if (credentialRefreshAttemptedSourceUrl == failedUrl) return false

    val currentVideoId = activeVideoId ?: return false
    credentialRefreshAttemptedSourceUrl = failedUrl
    removeFailedStreamFromCache()

    val savedPositionMs = playbackSnapshot.positionMs.coerceAtLeast(0L)
    val expectedProviderAddonId = activeProviderAddonId
    val expectedProviderName = activeProviderName
    val expectedStreamTitle = activeStreamTitle
    val expectedBingeGroup = currentStreamBingeGroup
    val type = contentType ?: parentMetaType
    val season = activeSeasonNumber
    val episode = activeEpisodeNumber

    errorMessage = null
    controlsVisible = !playerControlsLocked

    credentialRefreshJob = scope.launch {
        try {
            PlayerStreamsRepository.loadSources(
                type = type,
                videoId = currentVideoId,
                season = season,
                episode = episode,
                forceRefresh = true,
            )

            var refreshedStream: StreamItem? = null
            var pollCount = 0
            while (pollCount < CREDENTIAL_REFRESH_POLL_COUNT && refreshedStream == null) {
                val state = PlayerStreamsRepository.sourceState.value
                refreshedStream = findCredentialRefreshCandidate(
                    streams = state.groups.flatMap { it.streams },
                    failedUrl = failedUrl,
                    expectedProviderAddonId = expectedProviderAddonId,
                    expectedProviderName = expectedProviderName,
                    expectedStreamTitle = expectedStreamTitle,
                    expectedBingeGroup = expectedBingeGroup,
                )
                if (
                    refreshedStream != null ||
                    state.emptyStateReason != null ||
                    (!state.isAnyLoading && state.groups.isNotEmpty())
                ) {
                    break
                }
                delay(CREDENTIAL_REFRESH_POLL_INTERVAL_MS)
                pollCount++
            }

            val stream = refreshedStream
            if (stream == null) {
                errorMessage = message
                controlsVisible = !playerControlsLocked
                return@launch
            }

            val refreshedUrl = stream.playableDirectUrl
            if (refreshedUrl.isNullOrBlank() || refreshedUrl == failedUrl) {
                errorMessage = message
                controlsVisible = !playerControlsLocked
                return@launch
            }

            flushWatchProgress()
            stopActiveP2pStream()
            activeSourceUrl = refreshedUrl
            activeSourceAudioUrl = null
            activeSourceHeaders = sanitizePlaybackHeaders(stream.behaviorHints.proxyHeaders?.request)
            activeSourceResponseHeaders = sanitizePlaybackResponseHeaders(stream.behaviorHints.proxyHeaders?.response)
            activeStreamType = stream.streamType
            activeStreamTitle = stream.streamLabel
            activeStreamSubtitle = stream.streamSubtitle
            activeProviderName = stream.addonName
            activeProviderAddonId = stream.addonId
            currentStreamBingeGroup = stream.behaviorHints.bingeGroup
            activeInitialPositionMs = savedPositionMs
            activeInitialProgressFraction = null
            showSourcesPanel = false
            controlsVisible = true
        } finally {
            PlayerStreamsRepository.stopSourcesLoading()
        }
    }
    return true
}

private fun findCredentialRefreshCandidate(
    streams: List<StreamItem>,
    failedUrl: String,
    expectedProviderAddonId: String?,
    expectedProviderName: String,
    expectedStreamTitle: String,
    expectedBingeGroup: String?,
): StreamItem? =
    streams
        .asSequence()
        .mapNotNull { stream ->
            val refreshedUrl = stream.playableDirectUrl?.takeIf { it.isNotBlank() && it != failedUrl }
                ?: return@mapNotNull null
            val providerMatches = if (!expectedProviderAddonId.isNullOrBlank()) {
                stream.addonId == expectedProviderAddonId
            } else {
                stream.addonName == expectedProviderName
            }
            if (!providerMatches) return@mapNotNull null

            var score = 100
            if (stream.streamLabel == expectedStreamTitle) score += 40
            if (!expectedBingeGroup.isNullOrBlank() && stream.behaviorHints.bingeGroup == expectedBingeGroup) {
                score += 20
            }
            if (refreshedUrl.hasLikelyExpiringPlaybackCredentials()) score += 5
            score to stream
        }
        .maxByOrNull { (score, _) -> score }
        ?.second

private const val CREDENTIAL_REFRESH_POLL_COUNT = 30
private const val CREDENTIAL_REFRESH_POLL_INTERVAL_MS = 500L
