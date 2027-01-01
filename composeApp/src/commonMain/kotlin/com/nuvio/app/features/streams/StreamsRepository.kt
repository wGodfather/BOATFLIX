package com.nuvio.app.features.streams

import co.touchlab.kermit.Logger
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.core.network.toUserMessage
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.MANIFEST_WAIT_FOR_SOURCES_MS
import com.nuvio.app.features.addons.ManagedAddon
import com.nuvio.app.features.addons.hasManifestsStillLoading
import com.nuvio.app.features.addons.buildAddonResourceUrl
import com.nuvio.app.features.addons.enabledAddons
import com.nuvio.app.features.debrid.DirectDebridStreamPreparer
import com.nuvio.app.features.debrid.DebridSettings
import com.nuvio.app.features.debrid.DebridSettingsRepository
import com.nuvio.app.features.debrid.DebridStreamPresentation
import com.nuvio.app.features.debrid.LocalDebridAvailabilityService
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.details.parseRuntimeMinutes
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.plugins.PluginRepository
import com.nuvio.app.features.plugins.pluginContentId
import com.nuvio.app.features.plugins.PluginsUiState
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.async

/** Group ids without an addon or plugin behind them. */
private const val EMBEDDED_GROUP_ID = "embedded"
private const val PENDING_MANIFEST_GROUP_PREFIX = "pending-manifest:"

/** The group of an addon whose manifest has not loaded: it is shown by name, as an addon that did not answer. */
private fun ManagedAddon.groupWithoutManifest() = AddonStreamGroup(
    addonName = displayTitle,
    addonId = PENDING_MANIFEST_GROUP_PREFIX + manifestUrl,
    streams = emptyList(),
    error = errorMessage ?: displayTitle,
)

object StreamsRepository {
    private val log = Logger.withTag("StreamsRepo")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _uiState = MutableStateFlow(StreamsUiState())
    val uiState: StateFlow<StreamsUiState> = _uiState.asStateFlow()

    private var activeJob: Job? = null
    private var activeRequestKey: String? = null
    private var activeRequest: StreamLoadRequest? = null
    /** See [StreamsUiState.loadId]. */
    private var lastLoadId = 0L
    private var revealJob: Job? = null
    /** The current request's verification step, reused by "Show anyway". */
    private var revealVerify: StreamVerify? = null
    private val finishedLists = FinishedStreamLists()
    /** What the current list depends on, for [finishedLists]; null when it is not to be kept. */
    private var activeListKey: Any? = null

    /** One request for the sources of a title, as a screen makes it. */
    private data class StreamLoadRequest(
        val type: String,
        val videoId: String,
        val parentMetaId: String?,
        val season: Int?,
        val episode: Int?,
        val manualSelection: Boolean,
        val title: String?,
        val parentMetaType: String?,
    )

    private data class FinishedListKey(
        val requestKey: String,
        val addonIds: List<String>,
        val scraperIds: List<String>,
        val debridSettings: DebridSettings,
        val badgeRules: StreamBadgeRules,
    )

    fun requestToken(
        type: String,
        videoId: String,
        season: Int? = null,
        episode: Int? = null,
        manualSelection: Boolean = false,
    ): String =
        "$type::$videoId::$season::$episode::$manualSelection"

    /** [title] and [parentMetaType] help when the details page was not open and its metadata is therefore not loaded. */
    fun load(type: String, videoId: String, parentMetaId: String? = null, season: Int? = null, episode: Int? = null, manualSelection: Boolean = false, title: String? = null, parentMetaType: String? = null) {
        PluginRepository.setLocalPluginSearchPaused(false)
        load(
            request = StreamLoadRequest(type, videoId, parentMetaId, season, episode, manualSelection, title, parentMetaType),
            forceRefresh = false,
        )
    }

    fun reload(type: String, videoId: String, parentMetaId: String? = null, season: Int? = null, episode: Int? = null, manualSelection: Boolean = false, title: String? = null, parentMetaType: String? = null) {
        PluginRepository.setLocalPluginSearchPaused(false)
        load(
            request = StreamLoadRequest(type, videoId, parentMetaId, season, episode, manualSelection, title, parentMetaType),
            forceRefresh = true,
        )
    }

    /**
     * Goes on with the request that choosing a source stopped ([cancelLoading]), for a source that opened in another
     * app: the screen was never left, so nothing calls [load] when the viewer is back.
     */
    fun resumeInterruptedLoad() {
        val request = activeRequest ?: return
        if (_uiState.value.interruptedAddonIds.isEmpty()) return
        PluginRepository.setLocalPluginSearchPaused(false)
        load(request, forceRefresh = false, resume = true)
    }

    private fun load(
        request: StreamLoadRequest,
        forceRefresh: Boolean,
        manifestsAwaited: Boolean = false,
        resume: Boolean = false,
        autoPlayAllowed: Boolean = true,
    ) {
        val (type, videoId, parentMetaId, season, episode, manualSelection, title, parentMetaType) = request
        val pluginUiState = if (AppFeaturePolicy.pluginsEnabled) {
            PluginRepository.initialize()
            PluginRepository.uiState.value
        } else {
            PluginsUiState(pluginsEnabled = false)
        }
        val requestToken = requestToken(
            type = type,
            videoId = videoId,
            season = season,
            episode = episode,
            manualSelection = manualSelection,
        )
        PlayerSettingsRepository.ensureLoaded()
        val playerSettings = PlayerSettingsRepository.uiState.value
        // An episode is a fraction of a film: it is held to a quarter of the size threshold.
        val listingThresholds = playerSettings.streamListingThresholds().forRequest(isEpisode = season != null && episode != null)
        // Changed listing thresholds are a different request: the sources are filtered again.
        val requestKey = "$requestToken::pluginsGrouped=${pluginUiState.groupStreamsByRepository}::listing=$listingThresholds"
        val currentState = _uiState.value
        val wasInterrupted = !forceRefresh && (resume || activeRequestKey == requestKey) && currentState.wasInterrupted(requestToken)
        if (
            !forceRefresh &&
            !manifestsAwaited &&
            !wasInterrupted &&
            activeRequestKey == requestKey &&
            (currentState.groups.isNotEmpty() || currentState.emptyStateReason != null || currentState.isAnyLoading)
        ) {
            log.d { "Skipping stream reload for unchanged request type=$type id=$videoId" }
            return
        }

        // The viewer has already chosen a source in an interrupted request: nothing starts by itself any more.
        val mayAutoPlay = autoPlayAllowed && !wasInterrupted
        // The providers to go on with. Empty: ask all of them, which is also the way when the list itself is no longer
        // valid (other thresholds) or was stopped before the providers were known.
        val resumedAddonIds = currentState.interruptedAddonIds.takeIf { ids ->
            wasInterrupted && currentState.listingThresholds == listingThresholds &&
                ids.none { it == EMBEDDED_GROUP_ID || it.startsWith(PENDING_MANIFEST_GROUP_PREFIX) }
        }.orEmpty()

        activeRequestKey = requestKey
        activeRequest = request
        activeListKey = null
        activeJob?.cancel()
        revealJob?.cancel()
        revealVerify = null
        // The open details page, else what was fetched for this title before.
        val requestMeta = MetaDetailsRepository.uiState.value.meta
            ?.takeIf { it.id == videoId || it.id == parentMetaId || it.imdbId == videoId.substringBefore(':') }
            ?: MetaDetailsRepository.peek(type = parentMetaType ?: type, id = parentMetaId ?: videoId)
        val runtimeMinutes = requestMeta?.runtime?.let(::parseRuntimeMinutes)
        val ranking = playerSettings.streamRanking(
            // Without metadata the length of what was watched before is as good for judging a file size.
            runtimeMinutes = runtimeMinutes ?: WatchProgressRepository.progressForVideo(videoId, parentMetaId, season, episode)
                ?.durationMs?.takeIf { it > 0L }?.let { (it / 60_000L).toInt() },
        ).copy(
            lastReleaseGroup = if (season != null && episode != null) parentMetaId?.let(BingeGroupCacheRepository::get) else null,
        )
        val loadId = ++lastLoadId
        // Every state of this request carries the thresholds and the source order it is loaded with.
        val requestState = StreamsUiState(requestToken = requestToken, listingThresholds = listingThresholds, ranking = ranking, loadId = loadId)
        if (resumedAddonIds.isEmpty()) _uiState.value = requestState
        // A load that has been replaced or stopped may still be sorting: its result must not end up in the new list.
        fun updateState(change: (StreamsUiState) -> StreamsUiState) =
            _uiState.update { current -> if (current.loadId != loadId) current else change(current) }

        val debridSettings = DebridSettingsRepository.snapshot()
        val streamBadgeRules = StreamBadgeSettingsRepository.snapshot()
        val autoPlayMode = playerSettings.streamAutoPlayMode
        val isAutoPlayEnabled = mayAutoPlay && !manualSelection && autoPlayMode != StreamAutoPlayMode.MANUAL &&
            !(autoPlayMode == StreamAutoPlayMode.REGEX_MATCH &&
                !StreamAutoPlayPolicy.isRegexSelectionConfigured(playerSettings.streamAutoPlayRegex))

        // Look up persisted binge group when both settings are enabled
        val persistedBingeGroup = if (
            playerSettings.streamAutoPlayPreferBingeGroup &&
            playerSettings.streamAutoPlayReuseBingeGroup
        ) {
            parentMetaId?.let { BingeGroupCacheRepository.get(it) }
        } else null

        // Enable direct auto-play flow if normal auto-play is enabled,
        // OR if we have a persisted binge group in MANUAL mode
        val bingeGroupDirectFlow = mayAutoPlay && !manualSelection &&
            persistedBingeGroup != null &&
            autoPlayMode == StreamAutoPlayMode.MANUAL
        val isDirectAutoPlayFlow = isAutoPlayEnabled || bingeGroupDirectFlow

        if (isDirectAutoPlayFlow) {
            _uiState.value = requestState.copy(
                isDirectAutoPlayFlow = true,
                autoPlayDecided = true,
                showDirectAutoPlayOverlay = true,
            )
        }

        val embeddedStreams = MetaDetailsRepository.findEmbeddedStreams(videoId)
        if (embeddedStreams.isNotEmpty() && resumedAddonIds.isEmpty()) {
            log.d { "Using ${embeddedStreams.size} embedded streams for type=$type id=$videoId" }
            val group = AddonStreamGroup(
                addonName = embeddedStreams.first().addonName,
                addonId = EMBEDDED_GROUP_ID,
                streams = embeddedStreams,
                isLoading = false,
            )
            _uiState.value = requestState.copy(
                groups = listOf(group.copy(streams = emptyList(), isLoading = true)),
                isAnyLoading = true, autoPlayDecided = true, activeAddonIds = setOf(EMBEDDED_GROUP_ID),
            )
            activeJob = scope.launch {
                val meta = MetaDetailsRepository.uiState.value.meta
                val context = StreamVerificationContext(type, videoId, listOfNotNull(meta?.name),
                    meta?.releaseInfo?.take(4)?.toIntOrNull(), season, episode,
                    meta?.runtime?.let(::parseRuntimeMinutes))
                val prepared = if (StreamSourceVerifier.enabled) StreamSourceVerifier.prepareContext(context) else context
                revealVerify = { stream -> if (StreamSourceVerifier.enabled) prepareStreamForListing(stream, prepared, listingThresholds) else stream }
                publishEligibleStreams(embeddedStreams,
                    verify = { stream -> if (StreamSourceVerifier.enabled) prepareStreamForListing(stream, prepared, listingThresholds) else stream },
                    publish = { stream ->
                        updateState { current ->
                            current.copy(groups = listOf(group.copy(
                                streams = (current.groups.flatMap { it.streams } + stream).sortedForSourceListing(ranking), isLoading = true,
                            )))
                        }
                    },
                    onFiltered = { recordFiltered(loadId, it) },
                    thresholds = listingThresholds,
                )
                updateState { current ->
                    val finished = current.groups.map { it.copy(isLoading = false) }
                    current.copy(groups = finished, isAnyLoading = false,
                        emptyStateReason = finished.toEmptyStateReason(false, current.filteredStreams.size))
                }
            }
            return
        }

        if (!manifestsAwaited && resumedAddonIds.isEmpty()) AddonRepository.retryFailedManifests(force = forceRefresh)
        if (!manifestsAwaited && resumedAddonIds.isEmpty() && AddonRepository.uiState.value.addons.hasManifestsStillLoading()) {
            // An addon whose manifest is still loading is waited for (bounded) instead of being skipped.
            val pendingAddons = AddonRepository.uiState.value.addons.filter { it.enabled && it.manifest == null && it.isRefreshing }
            updateState { current ->
                current.copy(
                    groups = pendingAddons.map { it.groupWithoutManifest().copy(isLoading = true, error = null) },
                    isAnyLoading = true,
                    autoPlayDecided = true,
                )
            }
            // The viewer who pressed Retry waits for the addon; otherwise one that failed before gets little time.
            val manifestWaitMs = if (forceRefresh) MANIFEST_WAIT_FOR_SOURCES_MS else AddonRepository.manifestWaitForSourcesMs()
            activeJob = scope.launch {
                AddonRepository.awaitPendingManifests(manifestWaitMs)
                // Back on the thread every other load call runs on, so a newer request cannot be overwritten.
                withContext(Dispatchers.Main) {
                    if (activeRequestKey == requestKey && _uiState.value.loadId == loadId) {
                        load(request, forceRefresh, manifestsAwaited = true, autoPlayAllowed = mayAutoPlay)
                    }
                }
            }
            return
        }

        val installedAddons = AddonRepository.uiState.value.addons.enabledAddons()
        val pluginScrapers = if (AppFeaturePolicy.pluginsEnabled) {
            PluginRepository.getEnabledScrapersForType(type)
        } else {
            emptyList()
        }
        val pluginProviderGroups = pluginScrapers.toPluginProviderGroups(
            repositories = pluginUiState.repositories,
            groupByRepository = pluginUiState.groupStreamsByRepository,
        )

        if (installedAddons.isEmpty() && pluginProviderGroups.isEmpty()) {
            _uiState.value = requestState.copy(
                isAnyLoading = false,
                emptyStateReason = StreamsEmptyStateReason.NoAddonsInstalled,
                autoPlayDecided = true,
            )
            return
        }

        val streamAddons = installedAddons
            .mapNotNull { addon ->
                val manifest = addon.manifest ?: return@mapNotNull null
                if (!manifest.supportsStream(type, videoId)) return@mapNotNull null

                InstalledStreamAddonTarget(
                    addonName = addon.displayTitle.ifBlank { manifest.name },
                    addonId = addon.streamAddonInstanceId(manifest.id),
                    manifest = manifest,
                )
            }

        log.d { "Found ${streamAddons.size} addons for stream type=$type id=$videoId" }

        // Whether such an addon has sources is unknown; the screen says that it did not answer instead of leaving it out.
        val addonsWithoutManifest = installedAddons.filter { it.manifest == null }.map { it.groupWithoutManifest() }
        if (streamAddons.isEmpty() && pluginProviderGroups.isEmpty()) {
            _uiState.value = requestState.copy(
                groups = addonsWithoutManifest,
                isAnyLoading = false,
                emptyStateReason = if (addonsWithoutManifest.isEmpty()) StreamsEmptyStateReason.NoCompatibleAddons
                    else StreamsEmptyStateReason.StreamFetchFailed,
                autoPlayDecided = true,
            )
            return
        }

        val listKey = FinishedListKey(
            requestKey = requestKey,
            addonIds = streamAddons.map { it.addonId } + addonsWithoutManifest.map { it.addonId },
            scraperIds = pluginScrapers.map { "${it.id}:${it.version}" },
            debridSettings = debridSettings,
            badgeRules = streamBadgeRules,
        )
        activeListKey = listKey
        if (!forceRefresh && resumedAddonIds.isEmpty() && !isDirectAutoPlayFlow) {
            finishedLists.find(listKey, epochMs())?.let { finished ->
                revealVerify = finished.verify
                _uiState.value = finished.state.withoutAutoPlay().copy(
                    ranking = ranking, loadId = loadId, selectedFilter = null,
                    qualityFilterReveal = QualityFilterReveal.Hidden, revealedStreams = emptyList(),
                )
                return
            }
        }

        // Initialise loading placeholders
        val installedAddonOrder = streamAddons.map { it.addonName }
        val loadingAddons = streamAddons.filter { resumedAddonIds.isEmpty() || it.addonId in resumedAddonIds }
        val loadingProviderGroups = pluginProviderGroups.filter { resumedAddonIds.isEmpty() || it.addonId in resumedAddonIds }
        val initialGroups = StreamAutoPlaySelector.orderAddonStreams(streamAddons.map { addon ->
            AddonStreamGroup(
                addonName = addon.addonName,
                addonId = addon.addonId,
                streams = emptyList(),
                isLoading = true,
            )
        } + pluginProviderGroups.map { providerGroup ->
            AddonStreamGroup(
                addonName = providerGroup.addonName,
                addonId = providerGroup.addonId,
                streams = emptyList(),
                isLoading = true,
            )
        } + addonsWithoutManifest, installedAddonOrder)
        val isInitiallyLoading = initialGroups.any { it.isLoading }
        _uiState.value = if (resumedAddonIds.isNotEmpty()) {
            currentState.resumed(loadingAddons.mapTo(mutableSetOf()) { it.addonId } + loadingProviderGroups.map { it.addonId })
                .copy(ranking = ranking, loadId = loadId)
        } else requestState.copy(
            groups = initialGroups,
            activeAddonIds = initialGroups.map { it.addonId }.toSet(),
            isAnyLoading = isInitiallyLoading,
            emptyStateReason = null,
            isDirectAutoPlayFlow = isDirectAutoPlayFlow,
            autoPlayDecided = true,
            showDirectAutoPlayOverlay = isDirectAutoPlayFlow,
        )
        val alreadyListed: Map<String, Set<String>> = if (resumedAddonIds.isEmpty()) emptyMap() else _uiState.value.groups.associate { group ->
            group.addonId to group.streams.mapTo(mutableSetOf()) { it.listingIdentity() }
        }

        activeJob = scope.launch {
            val verificationContext = async { StreamSourceVerifier.prepareContext(StreamVerificationContext(
                type = type, videoId = videoId, titles = listOfNotNull(requestMeta?.name ?: title?.takeIf { it.isNotBlank() }),
                year = requestMeta?.releaseInfo?.take(4)?.toIntOrNull(), season = season, episode = episode,
                runtimeMinutes = runtimeMinutes,
            )) }
            revealVerify = { stream -> if (StreamSourceVerifier.enabled) prepareStreamForListing(stream, verificationContext.await(), listingThresholds) else stream }
            // Per-source completions can arrive in a burst (especially on mobile).
            // The final completion must never be dropped or the addon would remain loading forever.
            val completions = Channel<StreamLoadCompletion>(capacity = Channel.UNLIMITED)
            val pluginRemainingByAddonId = loadingProviderGroups
                .associate { it.addonId to it.scrapers.size }
                .toMutableMap()
            val pluginFirstErrorByAddonId = mutableMapOf<String, String>()
            val totalTasks = loadingAddons.size +
                loadingProviderGroups.sumOf { it.scrapers.size }

            val installedAddonNames = installedAddonOrder.toSet()
            val installedAddonIds = streamAddons.map { it.addonId }.toSet()
            val debridAvailabilityJobs = mutableListOf<Job>()
            var autoSelectTriggered = false
            var timeoutElapsed = false
            // Staying with the last release is a setting of its own for auto-play, see persistedBingeGroup.
            val autoPlayRanking = ranking.copy(lastReleaseGroup = null)
            fun evaluateAutoPlay(
                bingeGroupOnly: Boolean = false,
                ignoreSizeCapWhenAllLarger: Boolean = true,
            ): StreamAutoPlayEvaluation =
                StreamAutoPlaySelector.evaluateAutoPlayStream(
                    streams = _uiState.value.autoPlayStreams(),
                    mode = autoPlayMode,
                    regexPattern = playerSettings.streamAutoPlayRegex,
                    source = playerSettings.streamAutoPlaySource,
                    installedAddonNames = installedAddonNames,
                    selectedAddons = playerSettings.streamAutoPlaySelectedAddons,
                    selectedPlugins = playerSettings.streamAutoPlaySelectedPlugins,
                    preferredBingeGroup = persistedBingeGroup,
                    preferBingeGroupInSelection = persistedBingeGroup != null,
                    bingeGroupOnly = bingeGroupOnly,
                    debridEnabled = debridSettings.canResolvePlayableLinks,
                    activeResolverProviderId = debridSettings.activeResolverProviderId,
                    ranking = autoPlayRanking,
                    maxFileBytes = playerSettings.streamAutoPlayMaxBytes(),
                    ignoreSizeCapWhenAllLarger = ignoreSizeCapWhenAllLarger,
                )

            fun settleAutoPlay(evaluation: StreamAutoPlayEvaluation) {
                if (autoSelectTriggered) return
                autoSelectTriggered = true
                updateState { current ->
                    if (evaluation.stream == null) {
                        current.copy(
                            autoPlayStream = null,
                            autoPlayCandidates = emptyList(),
                            isDirectAutoPlayFlow = false,
                            showDirectAutoPlayOverlay = false,
                        )
                    } else {
                        current.copy(
                            autoPlayStream = evaluation.stream,
                            autoPlayCandidates = evaluation.readyStreams,
                        )
                    }
                }
            }

            fun updateAutoPlayAfterStreamsChanged() {
                if (!isDirectAutoPlayFlow || autoSelectTriggered) return

                val earlyEvaluation = when {
                    // More sources are still arriving: a file above the size cap must not win just by being first.
                    timeoutElapsed -> evaluateAutoPlay(ignoreSizeCapWhenAllLarger = false)
                    persistedBingeGroup != null -> evaluateAutoPlay(bingeGroupOnly = true)
                    else -> null
                }
                if (earlyEvaluation?.stream != null) {
                    settleAutoPlay(earlyEvaluation)
                    return
                }

                if (
                    _uiState.value.groups.areAutoPlaySourcesLoaded(
                        source = playerSettings.streamAutoPlaySource,
                        installedAddonIds = installedAddonIds,
                    )
                ) {
                    settleAutoPlay(evaluateAutoPlay())
                }
            }

            fun publishCompletion(completion: StreamLoadCompletion) {
                if (completions.trySend(completion).isFailure) {
                    log.d { "Ignoring late stream load completion after channel close" }
                }
            }

            fun presentStreamGroup(group: AddonStreamGroup): AddonStreamGroup {
                val badgeGroup = StreamBadgePresentation.apply(
                    groups = listOf(group),
                    rules = streamBadgeRules,
                ).firstOrNull() ?: group
                return DebridStreamPresentation.apply(
                    groups = listOf(badgeGroup),
                    settings = debridSettings,
                ).firstOrNull() ?: badgeGroup
            }

            fun publishAddonGroup(group: AddonStreamGroup) {
                updateState { current ->
                    val updated = StreamAutoPlaySelector.orderAddonStreams(
                        groups = current.groups.map { currentGroup ->
                            if (currentGroup.addonId == group.addonId) group else currentGroup
                        },
                        installedOrder = installedAddonOrder,
                    )
                    val anyLoading = updated.any { it.isLoading }
                    current.copy(
                        groups = updated,
                        isAnyLoading = anyLoading,
                        emptyStateReason = updated.toEmptyStateReason(anyLoading, current.filteredStreams.size),
                    )
                }
                updateAutoPlayAfterStreamsChanged()
            }

            fun publishAddonGroupAfterCacheCheck(group: AddonStreamGroup) {
                if (group.addonId !in installedAddonIds || group.streams.isEmpty()) {
                    publishAddonGroup(presentStreamGroup(group))
                    return
                }

                val eligibleGroupIds = setOf(group.addonId)
                val shouldWaitForCacheCheck = LocalDebridAvailabilityService.hasPendingCacheCheck(
                    groups = listOf(group),
                    eligibleGroupIds = eligibleGroupIds,
                )
                if (!shouldWaitForCacheCheck) {
                    publishAddonGroup(presentStreamGroup(group))
                    return
                }

                val checkingGroup = LocalDebridAvailabilityService.markChecking(
                    groups = listOf(group),
                    eligibleGroupIds = eligibleGroupIds,
                ).firstOrNull() ?: group

                val availabilityJob = launch {
                    val availabilityGroup = LocalDebridAvailabilityService.annotateCachedAvailability(
                        groups = listOf(checkingGroup),
                        eligibleGroupIds = eligibleGroupIds,
                    ).firstOrNull() ?: checkingGroup
                    availabilityGroup.uncachedDebridStreams().forEach { recordFiltered(loadId, it) }
                    publishAddonGroup(presentStreamGroup(availabilityGroup))
                }
                debridAvailabilityJobs += availabilityJob
            }

            updateAutoPlayAfterStreamsChanged()

            val timeoutJob = if (isDirectAutoPlayFlow) {
                val timeoutSeconds = playerSettings.streamAutoPlayTimeoutSeconds
                val isUnlimitedTimeout = timeoutSeconds == Int.MAX_VALUE
                // Timeout semantics:
                // - 0 (instant): timeoutElapsed immediately, full select on each response
                // - 1-30 (bounded): wait the configured delay, then full select
                // - unlimited (Int.MAX_VALUE): timeoutElapsed immediately, full select on each response,
                //   with 60s hard fallback to stream picker
                if (timeoutSeconds <= 0 || isUnlimitedTimeout) {
                    timeoutElapsed = true
                    // For unlimited: launch a hard 60s fallback to dismiss overlay
                    if (isUnlimitedTimeout) {
                        launch {
                            delay(60_000L)
                            if (!autoSelectTriggered) {
                                settleAutoPlay(evaluateAutoPlay())
                            }
                        }
                    } else {
                        null
                    }
                } else {
                    // Bounded timeout (1-30s)
                    launch {
                        delay(timeoutSeconds * 1_000L)
                        timeoutElapsed = true
                        if (!autoSelectTriggered) {
                            val allStreams = _uiState.value.groups.flatMap { it.streams }
                            if (allStreams.isNotEmpty()) {
                                val evaluation = evaluateAutoPlay()
                                if (evaluation.stream != null || !evaluation.hasPendingDebridCandidate) {
                                    settleAutoPlay(evaluation)
                                }
                            }
                        }
                    }
                }
            } else {
                null
            }

            loadingAddons.forEach { addon ->
                launch {
                    val url = buildAddonResourceUrl(
                        manifestUrl = addon.manifest.transportUrl,
                        resource = "stream",
                        type = type,
                        id = videoId,
                    )
                    log.d { "Fetching streams from: $url" }

                    val displayName = addon.addonName
                    val group = runCatchingUnlessCancelled {
                        val payload = fetchAddonStreamsText(
                            url = url,
                            forceRefresh = forceRefresh,
                        )
                        val streams = StreamParser.parse(
                            payload = payload,
                            addonName = displayName,
                            addonId = addon.addonId,
                            addonLogo = addon.manifest.logoUrl,
                        )
                        publishEligibleStreams(
                            streams = streams,
                            verify = { stream -> if (StreamSourceVerifier.enabled) prepareStreamForListing(stream, verificationContext.await(), listingThresholds) else stream },
                            publish = { verified -> publishCompletion(StreamLoadCompletion.Addon(AddonStreamGroup(
                                addonName = displayName, addonId = addon.addonId,
                                streams = listOf(verified), isLoading = true,
                            ), isFinal = false)) },
                            onFiltered = { recordFiltered(loadId, it) },
                            thresholds = listingThresholds,
                        )
                        emptyList<StreamItem>()
                    }.fold(
                        onSuccess = { streams ->
                            log.d { "Got ${streams.size} streams from ${displayName}" }
                            AddonStreamGroup(
                                addonName = displayName,
                                addonId = addon.addonId,
                                streams = streams,
                                isLoading = false,
                            )
                        },
                        onFailure = { err ->
                            log.w(err) { "Failed to fetch streams from ${displayName}" }
                            val fallback = getString(Res.string.streams_failed_to_load_scraper, displayName)
                            AddonStreamGroup(
                                addonName = displayName,
                                addonId = addon.addonId,
                                streams = emptyList(),
                                isLoading = false,
                                error = err.toUserMessage(fallback) ?: fallback,
                            )
                        },
                    )
                    publishCompletion(StreamLoadCompletion.Addon(group))
                }
            }

            loadingProviderGroups.forEach { providerGroup ->
                providerGroup.scrapers.forEach { scraper ->
                    launch {
                        val partialBatches = Channel<List<com.nuvio.app.features.plugins.PluginRuntimeResult>>(Channel.UNLIMITED)
                        val seen = mutableSetOf<String>()
                        val partialWorker = launch {
                            coroutineScope {
                                for (batch in partialBatches) {
                                    val fresh = batch.filter { result ->
                                        seen.add("${result.infoHash?.lowercase() ?: result.url}:${result.fileIdx}:${result.filename}")
                                    }
                                    if (fresh.isEmpty()) continue
                                    launch {
                                        val streams = fresh.map { it.toStreamItem(
                                            scraper = scraper, addonName = providerGroup.addonName, addonId = providerGroup.addonId,
                                            includeScraperNameInSubtitle = false,
                                        ) }.sortedBySizeAndQuality()
                                        publishEligibleStreams(
                                            streams = streams,
                                            verify = { stream -> if (StreamSourceVerifier.enabled) prepareStreamForListing(stream, verificationContext.await(), listingThresholds) else stream },
                                            publish = { verified -> publishCompletion(StreamLoadCompletion.PluginScraper(
                                                addonId = providerGroup.addonId, streams = listOf(verified), error = null, isFinal = false,
                                            )) },
                                            onFiltered = { recordFiltered(loadId, it) },
                                            thresholds = listingThresholds,
                                        )
                                    }
                                }
                            }
                        }
                        val result = PluginRepository.executeScraper(
                            scraper = scraper,
                            tmdbId = pluginContentId(videoId = videoId, season = season, episode = episode),
                            mediaType = type, season = season, episode = episode,
                            onPartialResults = { partialBatches.trySend(it) },
                        )
                        result.getOrNull()?.let { partialBatches.trySend(it) }
                        partialBatches.close()
                        partialWorker.join() // Finish verification before declaring the provider complete.
                        publishCompletion(StreamLoadCompletion.PluginScraper(
                            addonId = providerGroup.addonId,
                            streams = emptyList(),
                            error = result.exceptionOrNull()?.let { failure ->
                                val fallback = getString(Res.string.streams_failed_to_load_scraper, scraper.name)
                                failure.toUserMessage(fallback) ?: fallback
                            },
                        ))
                    }
                }
            }

            // A resumed provider answers with everything once more; what is still listed from before is skipped.
            fun List<StreamItem>.newFor(addonId: String): List<StreamItem> {
                val known = alreadyListed[addonId]
                return if (known.isNullOrEmpty()) this else filterNot { it.listingIdentity() in known }
            }

            var completedTasks = 0
            while (completedTasks < totalTasks) {
                val arrived = mutableListOf(completions.receive())
                while (true) arrived += completions.tryReceive().getOrNull() ?: break
                for (completion in arrived.joinedPerProvider()) when (completion) {
                    is StreamLoadCompletion.Addon -> {
                        if (completion.isFinal) completedTasks++
                        val previous = _uiState.value.groups.firstOrNull { it.addonId == completion.group.addonId }
                        val result = completion.group.copy(
                            streams = (previous?.streams.orEmpty() + completion.group.streams.newFor(completion.addonId)).sortedForSourceListing(ranking),
                            error = completion.group.error?.takeIf { previous?.streams.isNullOrEmpty() },
                        )
                        if (completion.isFinal) publishAddonGroupAfterCacheCheck(result)
                        else publishAddonGroup(presentStreamGroup(result))
                    }

                    is StreamLoadCompletion.PluginScraper -> {
                        completedTasks += completion.finishedScrapers
                        val remaining = (pluginRemainingByAddonId[completion.addonId] ?: 1) - completion.finishedScrapers
                        pluginRemainingByAddonId[completion.addonId] = remaining.coerceAtLeast(0)
                        if (!completion.error.isNullOrBlank() && pluginFirstErrorByAddonId[completion.addonId].isNullOrBlank()) {
                            pluginFirstErrorByAddonId[completion.addonId] = completion.error
                        }

                        val newStreams = completion.streams.newFor(completion.addonId)
                        updateState { current ->
                            val updated = StreamAutoPlaySelector.orderAddonStreams(
                                groups = current.groups.map { group ->
                                    if (group.addonId != completion.addonId) {
                                        group
                                    } else {
                                        val mergedStreams = if (newStreams.isEmpty()) {
                                            group.streams
                                        } else {
                                            (group.streams + newStreams).sortedForGroupedDisplay()
                                        }
                                        val stillLoading = remaining > 0
                                        val finalError = if (mergedStreams.isEmpty() && !stillLoading) {
                                            pluginFirstErrorByAddonId[completion.addonId]
                                        } else {
                                            null
                                        }
                                        presentStreamGroup(
                                            group.copy(
                                                streams = mergedStreams,
                                                isLoading = stillLoading,
                                                error = finalError,
                                            ),
                                        )
                                    }
                                },
                                installedOrder = installedAddonOrder,
                            )
                            val anyLoading = updated.any { it.isLoading }
                            current.copy(
                                groups = updated,
                                isAnyLoading = anyLoading,
                                emptyStateReason = updated.toEmptyStateReason(anyLoading, current.filteredStreams.size),
                            )
                        }
                        updateAutoPlayAfterStreamsChanged()
                    }

                }
            }

            for (availabilityJob in debridAvailabilityJobs) {
                availabilityJob.join()
            }
            updateState { it.copy(completedAtMs = epochMs()) }

            launch {
                DirectDebridStreamPreparer.prepare(
                    streams = _uiState.value.groups
                        .filter { it.addonId in installedAddonIds }
                        .flatMap { it.streams },
                    season = season,
                    episode = episode,
                    playerSettings = playerSettings,
                    installedAddonNames = installedAddonNames,
                ) { original, prepared ->
                    updateState { current ->
                        current.copy(
                            groups = DirectDebridStreamPreparer.replacePreparedStream(
                                groups = current.groups,
                                original = original,
                                prepared = prepared,
                                eligibleGroupIds = installedAddonIds,
                            ),
                        )
                    }
                    updateAutoPlayAfterStreamsChanged()
                }
            }

            if (isDirectAutoPlayFlow && !autoSelectTriggered) {
                settleAutoPlay(evaluateAutoPlay())
            }
            timeoutJob?.cancel()
        }
    }

    fun selectFilter(addonId: String?) {
        _uiState.update { it.copy(selectedFilter = addonId) }
    }

    fun consumeAutoPlay() {
        activeRequestKey = null
        _uiState.update {
            it.copy(
                autoPlayStream = null,
                autoPlayCandidates = emptyList(),
                isDirectAutoPlayFlow = false,
                showDirectAutoPlayOverlay = false,
            )
        }
    }

    fun skipAutoPlayStream(stream: StreamItem): Boolean {
        var hasNext = false
        _uiState.update { current ->
            val failedIndex = current.autoPlayCandidates.indexOf(stream)
            val remaining = if (failedIndex >= 0) {
                current.autoPlayCandidates.drop(failedIndex + 1)
            } else {
                current.autoPlayCandidates.drop(1)
            }
            hasNext = remaining.isNotEmpty()
            current.copy(
                autoPlayStream = remaining.firstOrNull(),
                autoPlayCandidates = remaining,
                isDirectAutoPlayFlow = remaining.isNotEmpty(),
                showDirectAutoPlayOverlay = remaining.isNotEmpty(),
                overlayMessage = null,
            )
        }
        return hasNext
    }

    /** Stops the providers that are still loading while a source plays; the request remembers them, see [resumeInterruptedLoad]. */
    fun cancelLoading() {
        PluginRepository.setLocalPluginSearchPaused(true)
        activeJob?.cancel()
        activeJob = null
        val loadId = ++lastLoadId
        _uiState.update { it.stopped(loadId) }
    }

    /** Records a source the listing policy removed, for the load that is still on screen. */
    private fun recordFiltered(loadId: Long, filtered: FilteredStream) {
        _uiState.update { current ->
            if (current.loadId != loadId) current
            else current.copy(filteredStreams = current.filteredStreams + filtered)
        }
    }

    /**
     * "Show anyway": lists this request's quality-threshold sources after the normal ones. They pass through
     * verification (when this platform verifies) and the badge/debrid presentation, and stay out of the groups
     * that auto-play reads. Not persisted: the next request starts hidden again.
     */
    fun showQualityFilteredStreams() {
        val state = _uiState.value
        val loadId = state.loadId
        val verify = revealVerify ?: return
        if (state.isAnyLoading || state.qualityFilterReveal != QualityFilterReveal.Hidden) return
        val badgeRules = StreamBadgeSettingsRepository.snapshot()
        val debridSettings = DebridSettingsRepository.snapshot()
        _uiState.update { current ->
            if (current.loadId != loadId) current else current.copy(qualityFilterReveal = QualityFilterReveal.Revealing)
        }
        revealJob?.cancel()
        revealJob = scope.launch {
            revealQualityFilteredStreams(state.filteredStreams, verify) { stream ->
                val group = AddonStreamGroup(addonName = stream.addonName, addonId = stream.addonId, streams = listOf(stream))
                val badged = StreamBadgePresentation.apply(groups = listOf(group), rules = badgeRules)
                // The debrid presentation removes what the service does not have ready; here it was asked for.
                val presented = if (stream.debridCacheStatus?.state == StreamDebridCacheState.NOT_CACHED) badged.flatMap { it.streams }
                else DebridStreamPresentation.apply(groups = badged, settings = debridSettings).flatMap { it.streams }
                _uiState.update { current ->
                    if (current.loadId != loadId) current
                    else current.copy(revealedStreams = (current.revealedStreams + presented).sortedForSourceListing(current.ranking))
                }
            }
            _uiState.update { current ->
                if (current.loadId != loadId) current else current.copy(qualityFilterReveal = QualityFilterReveal.Revealed)
            }
        }
    }

    /** [keepFinished]: the viewer leaves the screen; a finished list stays ready for a few minutes, see [FinishedStreamLists]. */
    fun clear(keepFinished: Boolean = false) {
        if (keepFinished) activeListKey?.let { finishedLists.remember(it, _uiState.value, revealVerify) }
        else finishedLists.clear()
        activeListKey = null
        activeRequest = null
        PluginRepository.setLocalPluginSearchPaused(true)
        activeJob?.cancel()
        activeJob = null
        revealJob?.cancel()
        revealJob = null
        revealVerify = null
        activeRequestKey = null
        _uiState.value = StreamsUiState()
    }

    fun setOverlayVisible(visible: Boolean, message: String? = null) {
        _uiState.update { it.copy(showDirectAutoPlayOverlay = visible, overlayMessage = message) }
    }
}
