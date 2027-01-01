package com.nuvio.app.features.notifications

import co.touchlab.kermit.Logger
import com.nuvio.app.core.deeplink.buildMetaDeepLinkUrl
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.library.LibraryItem
import com.nuvio.app.features.library.LibraryRepository
import com.nuvio.app.features.library.LibraryUiState
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlin.concurrent.Volatile
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString
import kotlinx.serialization.json.Json

object EpisodeReleaseNotificationsRepository {
    private const val metadataFetchConcurrency = 4
    private const val testNotificationDelaySeconds = 1L

    private val log = Logger.withTag("EpisodeReleaseNotifications")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val refreshMutex = Mutex()

    private val _uiState = MutableStateFlow(EpisodeReleaseNotificationsUiState())
    val uiState: StateFlow<EpisodeReleaseNotificationsUiState> = _uiState.asStateFlow()

    @Volatile
    private var hasLoaded = false
    @Volatile
    private var trackedShowsByKey: Map<String, TrackedFollowedShow> = emptyMap()
    @Volatile
    private var loadedProfileId: Int? = null
    @Volatile
    private var lastNewEpisodesCheckEpochMs: Long = 0L

    init {
        scope.launch {
            LibraryRepository.uiState.collectLatest { state ->
                // During a profile switch the library changes first. The switch and the shows here still
                // belong to the previous profile then, and must not be saved for the next one.
                if (!hasLoaded || !isLoadedForActiveProfile()) return@collectLatest

                val changed = reconcileTrackedShows(state)
                if (changed) {
                    persist()
                }

                if (_uiState.value.isEnabled) {
                    refreshScheduledNotifications()
                }
            }
        }
    }

    fun ensureLoaded() {
        if (hasLoaded) return
        loadFromDisk()
        scope.launch {
            syncAuthorizationState(refreshIfEnabled = true)
        }
    }

    fun onProfileChanged() {
        loadFromDisk()
        scope.launch {
            syncAuthorizationState(refreshIfEnabled = true)
        }
    }

    fun clearLocalState() {
        hasLoaded = false
        loadedProfileId = null
        trackedShowsByKey = emptyMap()
        _uiState.value = EpisodeReleaseNotificationsUiState()
        scope.launch {
            runCatching { EpisodeReleaseNotificationPlatform.clearScheduledEpisodeReleaseNotifications() }
                .onFailure { error ->
                    log.w { "Failed to clear scheduled episode release notifications: ${error.message}" }
                }
        }
    }

    internal fun applyFromSyncEnabled(enabled: Boolean) {
        ensureLoaded()
        if (_uiState.value.isEnabled == enabled) return

        _uiState.update { state -> state.copy(
            isEnabled = enabled,
            isLoading = false,
            isSendingTest = false,
            statusMessage = null,
            errorMessage = null,
        ) }
        persist()

        scope.launch {
            refreshScheduledNotifications()
        }
    }

    fun setEnabled(enabled: Boolean) {
        ensureLoaded()
        scope.launch {
            if (!enabled) {
                runCatching { EpisodeReleaseNotificationPlatform.clearScheduledEpisodeReleaseNotifications() }
                    .onFailure { error ->
                        log.w { "Failed to clear episode release notifications: ${error.message}" }
                    }
                _uiState.update { state -> state.copy(
                    isEnabled = false,
                    isLoading = false,
                    scheduledCount = 0,
                    statusMessage = null,
                    errorMessage = null,
                ) }
                persist()
                return@launch
            }

            _uiState.update { state -> state.copy(
                isLoading = true,
                errorMessage = null,
            ) }

            val granted = runCatching { EpisodeReleaseNotificationPlatform.requestAuthorization() }
                .onFailure { error ->
                    log.e(error) { "Failed to request episode release notification permission" }
                }
                .getOrDefault(false)

            if (!granted) {
                _uiState.update { state -> state.copy(
                    isEnabled = false,
                    isLoading = false,
                    permissionGranted = false,
                    scheduledCount = 0,
                    statusMessage = null,
                    errorMessage = getString(Res.string.settings_notifications_permission_disabled),
                ) }
                persist()
                return@launch
            }

            _uiState.update { state -> state.copy(
                isEnabled = true,
                isLoading = false,
                permissionGranted = true,
                statusMessage = null,
                errorMessage = null,
            ) }
            persist()
            refreshScheduledNotifications()
        }
    }

    fun sendTestNotification() {
        ensureLoaded()
        scope.launch {
            val target = currentTestTarget()
            if (target == null) {
                _uiState.update { state -> state.copy(
                    isSendingTest = false,
                    statusMessage = null,
                    errorMessage = getString(Res.string.settings_notifications_test_requires_saved_show),
                ) }
                return@launch
            }

            _uiState.update { state -> state.copy(
                isSendingTest = true,
                statusMessage = null,
                errorMessage = null,
            ) }

            val granted = runCatching { EpisodeReleaseNotificationPlatform.requestAuthorization() }
                .onFailure { error ->
                    log.e(error) { "Failed to request permission for test notification" }
                }
                .getOrDefault(false)

            if (!granted) {
                _uiState.update { state -> state.copy(
                    isSendingTest = false,
                    permissionGranted = false,
                    statusMessage = null,
                    errorMessage = getString(Res.string.settings_notifications_permission_disabled),
                ) }
                return@launch
            }

            val request = EpisodeReleaseNotificationRequest(
                requestId = "episode-release-test-${ProfileRepository.activeProfileId}-${EpisodeReleaseDatePlatform.nowEpochMs()}",
                notificationTitle = target.name,
                notificationBody = getString(Res.string.notifications_test_preview_body),
                releaseDateIso = CurrentDateProvider.todayIsoDate(),
                deepLinkUrl = buildMetaDeepLinkUrl(type = target.type, id = target.id),
                backdropUrl = target.banner ?: target.poster,
            )

            runCatching {
                EpisodeReleaseNotificationPlatform.showTestNotification(request)
            }.onFailure { error ->
                log.e(error) { "Failed to send test notification" }
            }.onSuccess {
                _uiState.update { state -> state.copy(
                    isSendingTest = false,
                    permissionGranted = true,
                    statusMessage = getString(Res.string.notifications_test_sent_for, target.name),
                    errorMessage = null,
                ) }
            }.onFailure {
                _uiState.update { state -> state.copy(
                    isSendingTest = false,
                    permissionGranted = true,
                    statusMessage = null,
                    errorMessage = getString(Res.string.notifications_test_send_failed),
                ) }
            }
        }
    }

    fun refreshAsync() {
        ensureLoaded()
        scope.launch {
            refreshScheduledNotifications()
        }
    }

    /** When the active profile was last told about new episodes at start; 0 when it never was. */
    internal fun lastNewEpisodesCheckEpochMs(): Long {
        ensureLoaded()
        return lastNewEpisodesCheckEpochMs
    }

    internal fun recordNewEpisodesCheck(profileId: Int, epochMs: Long) {
        ensureLoaded()
        if (loadedProfileId != profileId) return
        lastNewEpisodesCheckEpochMs = epochMs
        persist()
    }

    private fun isLoadedForActiveProfile(): Boolean =
        loadedProfileId == ProfileRepository.activeProfileId

    private fun loadFromDisk() {
        hasLoaded = true
        val profileId = ProfileRepository.activeProfileId

        val payload = EpisodeReleaseNotificationsStorage.loadPayload().orEmpty().trim()
        val stored = payload.takeIf { it.isNotEmpty() }
            ?.let { rawPayload ->
                runCatching {
                    json.decodeFromString<StoredEpisodeReleaseNotificationsPayload>(rawPayload)
                }.onFailure { error ->
                    log.w { "Failed to decode episode release notifications payload: ${error.message}" }
                }.getOrNull()
            }

        trackedShowsByKey = buildMap {
            stored?.followedShows.orEmpty().forEach { trackedShow ->
                put(buildTrackedShowKey(trackedShow.contentType, trackedShow.contentId), trackedShow)
            }
        }

        _uiState.value = EpisodeReleaseNotificationsUiState(
            isEnabled = stored?.enabled ?: false,
            permissionGranted = false,
            scheduledCount = 0,
            testTargetTitle = null,
            errorMessage = null,
        )
        lastNewEpisodesCheckEpochMs = stored?.lastNewEpisodesCheckEpochMs ?: 0L
        loadedProfileId = profileId
        updateTestTargetState()
    }

    private fun persist() {
        if (!isLoadedForActiveProfile()) return
        EpisodeReleaseNotificationsStorage.savePayload(
            json.encodeToString(
                StoredEpisodeReleaseNotificationsPayload(
                    enabled = _uiState.value.isEnabled,
                    followedShows = trackedShowsByKey.values
                        .sortedWith(compareBy(TrackedFollowedShow::contentType, TrackedFollowedShow::contentId)),
                    lastNewEpisodesCheckEpochMs = lastNewEpisodesCheckEpochMs,
                ),
            ),
        )
    }

    /** Runs beside a profile switch: the state is changed in place, so the next profile's own switch is never overwritten. */
    private suspend fun syncAuthorizationState(refreshIfEnabled: Boolean) {
        val granted = runCatching { EpisodeReleaseNotificationPlatform.notificationsAuthorized() }
            .onFailure { error ->
                log.w { "Failed to read episode release notification permission: ${error.message}" }
            }
            .getOrDefault(false)

        _uiState.update { state -> state.copy(
            permissionGranted = granted,
            testTargetTitle = currentTestTarget()?.name,
            errorMessage = when {
                state.isEnabled && !granted -> runBlocking { getString(Res.string.settings_notifications_permission_disabled) }
                else -> state.errorMessage
            },
        ) }

        if (refreshIfEnabled && _uiState.value.isEnabled) {
            refreshScheduledNotifications()
        }
    }

    private fun reconcileTrackedShows(state: LibraryUiState): Boolean {
        if (!state.isLoaded) return false

        val seriesItems = state.items.filter { item -> isSeriesLibraryType(item.type) }
        val nextTrackedShows = linkedMapOf<String, TrackedFollowedShow>()

        seriesItems.forEach { item ->
            val key = buildTrackedShowKey(item.type, item.id)
            nextTrackedShows[key] = trackedShowsByKey[key]
                ?: TrackedFollowedShow(
                    contentId = item.id,
                    contentType = item.type,
                    followedOnIsoDate = inferFollowedOnIsoDate(item),
                )
        }

        val changed = nextTrackedShows != trackedShowsByKey
        if (changed) {
            trackedShowsByKey = nextTrackedShows.toMap()
        }
        updateTestTargetState()
        return changed
    }

    private fun inferFollowedOnIsoDate(item: LibraryItem): String {
        if (item.savedAtEpochMs >= MinReasonableSavedAtEpochMs) {
            return EpisodeReleaseNotificationsClock.isoDateFromEpochMs(item.savedAtEpochMs)
        }
        return CurrentDateProvider.todayIsoDate()
    }

    private suspend fun refreshScheduledNotifications() {
        refreshMutex.withLock {
            // A refresh that waited through a profile switch is covered by the switch's own refresh.
            val profileId = loadedProfileId
            if (!isLoadedForActiveProfile()) return
            LibraryRepository.ensureLoaded()

            val currentLibraryState = LibraryRepository.uiState.value
            val trackedShowsChanged = reconcileTrackedShows(currentLibraryState)
            if (trackedShowsChanged) {
                persist()
            }

            val permissionGranted = runCatching { EpisodeReleaseNotificationPlatform.notificationsAuthorized() }
                .onFailure { error ->
                    log.w { "Failed to refresh episode release notification permission: ${error.message}" }
                }
                .getOrDefault(false)

            if (!_uiState.value.isEnabled || !permissionGranted) {
                runCatching { EpisodeReleaseNotificationPlatform.clearScheduledEpisodeReleaseNotifications() }
                    .onFailure { error ->
                        log.w { "Failed to clear scheduled episode release notifications: ${error.message}" }
                    }
                _uiState.update { state -> state.copy(
                    isLoading = false,
                    permissionGranted = permissionGranted,
                    scheduledCount = 0,
                    testTargetTitle = currentTestTarget()?.name,
                    errorMessage = if (state.isEnabled && !permissionGranted) {
                        runBlocking { getString(Res.string.settings_notifications_permission_disabled) }
                    } else {
                        null
                    },
                ) }
                return
            }

            _uiState.update { state -> state.copy(
                isLoading = true,
                permissionGranted = true,
                errorMessage = null,
            ) }

            if (trackedShowsByKey.isEmpty()) {
                runCatching { EpisodeReleaseNotificationPlatform.clearScheduledEpisodeReleaseNotifications() }
                _uiState.update { state -> state.copy(
                    isLoading = false,
                    scheduledCount = 0,
                    testTargetTitle = currentTestTarget()?.name,
                    errorMessage = null,
                ) }
                return
            }

            AddonRepository.initialize()
            withTimeoutOrNull(10_000L) {
                AddonRepository.awaitManifestsLoaded()
            }

            val semaphore = Semaphore(metadataFetchConcurrency)
            val requestsByShow = trackedShowsByKey.values.map { trackedShow ->
                scope.async {
                    semaphore.withPermit {
                        trackedShow to buildRequestsForShow(trackedShow)
                    }
                }
            }.awaitAll()
            if (loadedProfileId != profileId || !isLoadedForActiveProfile()) return
            val requests = requestsByShow.flatMap { (_, showRequests) -> showRequests.orEmpty() }
            // Offline or a provider down: what was scheduled for these shows earlier still holds.
            val unresolvedShowIdPrefixes = requestsByShow
                .filter { (_, showRequests) -> showRequests == null }
                .mapTo(mutableSetOf()) { (trackedShow, _) ->
                    episodeReleaseNotificationIdPrefix(
                        profileId = ProfileRepository.activeProfileId,
                        contentType = trackedShow.contentType,
                        contentId = trackedShow.contentId,
                    )
                }

            runCatching {
                EpisodeReleaseNotificationPlatform.scheduleEpisodeReleaseNotifications(
                    requests = requests,
                    keepIdPrefixes = unresolvedShowIdPrefixes,
                )
            }.onFailure { error ->
                log.e(error) { "Failed to schedule episode release notifications" }
            }

            _uiState.update { state -> state.copy(
                isLoading = false,
                permissionGranted = true,
                scheduledCount = requests.size,
                testTargetTitle = currentTestTarget()?.name,
                errorMessage = null,
            ) }
        }
    }

    private fun updateTestTargetState() {
        _uiState.update { state -> state.copy(
            testTargetTitle = currentTestTarget()?.name,
        ) }
    }

    private fun currentTestTarget(): LibraryItem? {
        LibraryRepository.ensureLoaded()
        val libraryItems = LibraryRepository.uiState.value.items
        return libraryItems.firstOrNull { item -> isSeriesLibraryType(item.type) }
            ?: libraryItems.firstOrNull()
    }

    /** Null when the metadata of the show could not be loaded, unlike a show without dated episodes. */
    private suspend fun buildRequestsForShow(trackedShow: TrackedFollowedShow): List<EpisodeReleaseNotificationRequest>? {
        val meta = runCatching {
            MetaDetailsRepository.fetch(
                type = trackedShow.contentType,
                id = trackedShow.contentId,
                cacheResult = false,
            )
        }.onFailure { error ->
            log.w { "Failed to resolve metadata for ${trackedShow.contentType}:${trackedShow.contentId}: ${error.message}" }
        }.getOrNull() ?: return null

        val showTitle = meta.name.ifBlank { trackedShow.contentId }
        return meta.videos.mapNotNull { episode ->
            val releaseDate = releaseDateIso(episode.released) ?: return@mapNotNull null
            if (releaseDate < trackedShow.followedOnIsoDate) return@mapNotNull null
            if (episode.season == null && episode.episode == null) return@mapNotNull null

            EpisodeReleaseNotificationRequest(
                requestId = buildEpisodeReleaseNotificationId(
                    profileId = ProfileRepository.activeProfileId,
                    contentType = trackedShow.contentType,
                    contentId = trackedShow.contentId,
                    episodeId = episode.id,
                    releaseDateIso = releaseDate,
                ),
                notificationTitle = showTitle,
                notificationBody = buildEpisodeReleaseNotificationBody(
                    seasonNumber = episode.season,
                    episodeNumber = episode.episode,
                    episodeTitle = episode.title,
                ),
                releaseDateIso = releaseDate,
                deepLinkUrl = buildMetaDeepLinkUrl(
                    type = trackedShow.contentType,
                    id = trackedShow.contentId,
                ),
                backdropUrl = meta.background ?: episode.thumbnail ?: episode.seasonPoster ?: meta.poster,
            )
        }
    }
}
