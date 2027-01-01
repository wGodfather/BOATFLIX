package com.nuvio.app.features.watched

import co.touchlab.kermit.Logger
import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.auth.AuthState
import com.nuvio.app.core.tracking.ensureTrackingProvidersRegistered
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.settings.backup.BackupMergeResult
import com.nuvio.app.features.tracking.TrackingProviderId
import com.nuvio.app.features.tracking.TrackingProviderRegistry
import com.nuvio.app.features.tracking.TrackingSettingsRepository
import com.nuvio.app.features.tracking.WatchProgressSource
import com.nuvio.app.features.tracking.effectiveWatchProgressSource
import com.nuvio.app.features.tracking.providerId
import com.nuvio.app.features.watching.domain.isSeriesLikeWatchingContentType
import com.nuvio.app.features.watching.sync.SupabaseWatchedSyncAdapter
import com.nuvio.app.features.watching.sync.WatchedDeltaEvent
import com.nuvio.app.features.watching.sync.WatchedSyncAdapter
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal enum class WatchedTrackerHistorySync {
    Mirror,
    Skip,
}

internal data class WatchedPushOutcome(
    val nuvioSyncSucceeded: Boolean = false,
    val succeededTrackerProviderIds: Set<TrackingProviderId> = emptySet(),
)

internal data class WatchedDeleteOutcome(
    val nuvioSyncSucceeded: Boolean = false,
    val succeededTrackerProviderIds: Set<TrackingProviderId> = emptySet(),
)

internal fun shouldMirrorWatchedMarkToTrackers(
    sync: WatchedTrackerHistorySync,
    hasConnectedTracker: Boolean,
): Boolean = sync == WatchedTrackerHistorySync.Mirror && hasConnectedTracker

internal data class WatchedSourceOperation(
    val source: WatchProgressSource,
    val generation: Long,
)

internal fun isWatchedSourceOperationCurrent(
    operation: WatchedSourceOperation,
    activeSource: WatchProgressSource,
    activeGeneration: Long,
): Boolean = operation.source == activeSource && operation.generation == activeGeneration

internal fun watchedItemsForSource(
    source: WatchProgressSource,
    nuvioItems: Collection<WatchedItem>,
    providerItems: Map<TrackingProviderId, Collection<WatchedItem>>,
): Collection<WatchedItem> = source.providerId
    ?.let { providerId -> providerItems[providerId].orEmpty() }
    ?: nuvioItems

internal fun shouldAcknowledgeNuvioWatchedPush(
    source: WatchProgressSource,
    outcome: WatchedPushOutcome,
): Boolean = source.providerId == null && outcome.nuvioSyncSucceeded

internal fun replaceWatchedItemsForSource(
    source: WatchProgressSource,
    nuvioItems: MutableMap<String, WatchedItem>,
    providerItems: MutableMap<TrackingProviderId, MutableMap<String, WatchedItem>>,
    replacement: Map<String, WatchedItem>,
) {
    val target = source.providerId
        ?.let { providerId -> providerItems.getOrPut(providerId, ::mutableMapOf) }
        ?: nuvioItems
    target.clear()
    target.putAll(replacement)
}

internal suspend fun <T> watchedProviderRefreshOrNull(
    refresh: suspend () -> T,
    onFailure: (Throwable) -> Unit,
): T? = try {
    refresh()
} catch (error: CancellationException) {
    throw error
} catch (error: Throwable) {
    onFailure(error)
    null
}

internal fun extraWatchedKeysChanged(
    previous: Set<String>?,
    current: Set<String>,
): Boolean = previous.orEmpty() != current

// Leaves room for the 20,000 titles a backup may restore; a longer payload is dropped at start.
private const val maxRestorableWatchedPayloadChars = 8 * 1024 * 1024

internal fun shouldRestoreWatchedPayload(payloadLength: Int): Boolean =
    payloadLength <= maxRestorableWatchedPayloadChars

object WatchedRepository {
    private data class WatchedRefreshOperation(
        val profileId: Int,
        val profileGeneration: Long,
        val sourceOperation: WatchedSourceOperation,
    )

    private const val watchedItemsPageSize = 900
    private const val watchedItemsDeltaPageSize = 900
    private const val watchedDeltaOperationUpsert = "upsert"
    private const val watchedDeltaOperationDelete = "delete"
    private const val watchedDiagnosticSampleLimit = 10

    private val accountScopeLock = SynchronizedObject()
    private var accountScopeJob: Job = SupervisorJob()
    private var accountScope = CoroutineScope(accountScopeJob + Dispatchers.Default)
    private val log = Logger.withTag("WatchedRepository")
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    private val _uiState = MutableStateFlow(WatchedUiState())
    val uiState: StateFlow<WatchedUiState> = _uiState.asStateFlow()
    private val _fullyWatchedSeriesKeys = MutableStateFlow<Set<String>>(emptySet())
    val fullyWatchedSeriesKeys: StateFlow<Set<String>> = _fullyWatchedSeriesKeys.asStateFlow()

    private var hasLoaded = false
    private var currentProfileId: Int = 1
    private var profileGeneration: Long = 0L
    private var activeSource: WatchProgressSource = WatchProgressSource.NUVIO_SYNC
    private var sourceGeneration: Long = 0L
    private val itemsStore = WatchedItemsStore()
    private var nuvioFullyWatchedSeriesKeys: Set<String> = emptySet()
    private var providerFullyWatchedSeriesKeys: MutableMap<TrackingProviderId, Set<String>> = mutableMapOf()
    private var expandedSiblingKeys: Set<String> = emptySet()
    private var providerExtraWatchedKeys: MutableMap<TrackingProviderId, Set<String>> = mutableMapOf()
    private var nuvioHasLoaded: Boolean = false
    private var loadedProviders: MutableSet<TrackingProviderId> = mutableSetOf()
    private var nuvioHasLoadedRemote: Boolean = false
    private var providersLoadedFromRemote: MutableSet<TrackingProviderId> = mutableSetOf()
    private var lastSuccessfulPushEpochMs: Long = 0L
    private var deltaCursorEventId: Long = 0L
    private var deltaInitialized: Boolean = false
    internal var syncAdapter: WatchedSyncAdapter = SupabaseWatchedSyncAdapter
    private var extraKeysObserverJob: Job? = null
    private val pendingDeletesLock = SynchronizedObject()
    private var pendingNuvioDeletes: Map<String, WatchedItem> = emptyMap()
    private var pendingProviderDeletes: Map<TrackingProviderId, Map<String, WatchedItem>> = emptyMap()
    private val pendingSyncFlushMutex = Mutex()

    /**
     * Held while the state is read and saved, and while a profile is loaded. Saves therefore reach the
     * disk in the order of the changes, and never hold the marks of another profile.
     */
    private val persistLock = SynchronizedObject()

    fun ensureLoaded() {
        ensureTrackingProvidersRegistered()
        TrackingProviderRegistry.ensureLoaded()
        TrackingSettingsRepository.ensureLoaded()
        if (!hasLoaded) {
            loadFromDisk(ProfileRepository.activeProfileId)
            activateEffectiveSource(
                effectiveWatchedSource(
                    requestedSource = TrackingSettingsRepository.uiState.value.watchProgressSource,
                    connectedProviderIds = connectedWatchedProviderIds(),
                ),
            )
        }
        startExtraKeysObserverIfNeeded()
    }

    fun onProfileChanged(profileId: Int) {
        if (profileId == currentProfileId && hasLoaded) return
        loadFromDisk(profileId)
    }

    fun clearLocalState() {
        val previousAccountJob = synchronized(accountScopeLock) {
            accountScopeJob.also {
                accountScopeJob = SupervisorJob()
                accountScope = CoroutineScope(accountScopeJob + Dispatchers.Default)
            }
        }
        previousAccountJob.cancel()
        extraKeysObserverJob = null
        hasLoaded = false
        currentProfileId = 1
        profileGeneration += 1L
        activeSource = WatchProgressSource.NUVIO_SYNC
        sourceGeneration += 1L
        itemsStore.update { nuvioItems, providerItems, dirtyNuvioKeys, dirtyProviderKeys ->
            nuvioItems.clear()
            providerItems.clear()
            dirtyNuvioKeys.clear()
            dirtyProviderKeys.clear()
        }
        replacePendingNuvioDeletes(emptyMap())
        replacePendingProviderDeletes(emptyMap())
        nuvioFullyWatchedSeriesKeys = emptySet()
        providerFullyWatchedSeriesKeys.clear()
        expandedSiblingKeys = emptySet()
        providerExtraWatchedKeys.clear()
        nuvioHasLoaded = false
        loadedProviders.clear()
        nuvioHasLoadedRemote = false
        providersLoadedFromRemote.clear()
        lastSuccessfulPushEpochMs = 0L
        deltaCursorEventId = 0L
        deltaInitialized = false
        _fullyWatchedSeriesKeys.value = emptySet()
        _uiState.value = WatchedUiState()
    }

    private fun loadFromDisk(profileId: Int) {
        synchronized(persistLock) {
            // Another thread may have loaded this profile while this one waited.
            if (hasLoaded && currentProfileId == profileId) return
            hasLoaded = false
            replaceStateFromDisk(profileId)
            hasLoaded = true
            publish()
        }
    }

    private fun replaceStateFromDisk(profileId: Int) {
        currentProfileId = profileId
        profileGeneration += 1L
        activeSource = WatchProgressSource.NUVIO_SYNC
        sourceGeneration += 1L
        itemsStore.update { nuvioItems, providerItems, dirtyNuvioKeys, dirtyProviderKeys ->
            nuvioItems.clear()
            providerItems.clear()
            dirtyNuvioKeys.clear()
            dirtyProviderKeys.clear()
        }
        replacePendingNuvioDeletes(emptyMap())
        replacePendingProviderDeletes(emptyMap())
        nuvioFullyWatchedSeriesKeys = emptySet()
        providerFullyWatchedSeriesKeys.clear()
        expandedSiblingKeys = emptySet()
        providerExtraWatchedKeys.clear()
        nuvioHasLoaded = true
        loadedProviders.clear()
        nuvioHasLoadedRemote = false
        providersLoadedFromRemote.clear()

        val payload = WatchedStorage.loadPayload(profileId).orEmpty().trim()
        if (payload.isNotEmpty()) {
            val storedPayload = if (shouldRestoreWatchedPayload(payload.length)) {
                runCatching {
                    json.decodeFromString<StoredWatchedPayload>(payload)
                }.getOrElse { error ->
                    log.w { "Stored watched history of profile $profileId is damaged: ${error::class.simpleName}" }
                    WatchedStorage.keepDamagedPayload(profileId, payload)
                    StoredWatchedPayload()
                }
            } else {
                runCatching { WatchedStorage.savePayload(profileId, "") }
                StoredWatchedPayload()
            }
            lastSuccessfulPushEpochMs = storedPayload.lastSuccessfulPushEpochMs
            deltaCursorEventId = storedPayload.deltaCursorEventId
            deltaInitialized = storedPayload.deltaInitialized
            val restoredItems = storedPayload.items
                .map(WatchedItem::normalizedMarkedAt)
                .associateBy { watchedItemKey(it.type, it.id, it.season, it.episode) }
            val restoredProviderPayloads = storedPayload.providerPayloads.mapNotNull { (storageId, providerPayload) ->
                TrackingProviderId.fromStorage(storageId)?.let { providerId -> providerId to providerPayload }
            }.toMap()
            itemsStore.update { nuvioItems, providerItems, dirtyNuvioKeys, dirtyProviderKeys ->
                nuvioItems.putAll(restoredItems)
                dirtyNuvioKeys += storedPayload.dirtyWatchedKeys.filter { key -> key in restoredItems }
                restoredProviderPayloads.forEach { (providerId, providerPayload) ->
                    val providerItemsByKey = (providerPayload.items + expandProviderWatchedItems(providerPayload.itemGroups))
                        .map(WatchedItem::normalizedMarkedAt)
                        .associateBy { watchedItemKey(it.type, it.id, it.season, it.episode) }
                    providerItems[providerId] = providerItemsByKey.toMutableMap()
                    dirtyProviderKeys[providerId] = providerPayload.dirtyWatchedKeys
                        .filterTo(mutableSetOf()) { key -> key in providerItemsByKey }
                }
            }
            replacePendingNuvioDeletes(
                boundPendingWatchedDeletes(
                    pendingDeletes = storedPayload.pendingDeletes
                        .associateBy { watchedItemKey(it.type, it.id, it.season, it.episode) }
                        // A stored item always wins over a pending delete of the same key.
                        .filterKeys { key -> key !in restoredItems },
                    nowEpochMs = WatchedClock.nowEpochMs(),
                ),
            )
            val restoredProviderItemKeys = itemsStore.read { _, providerItems, _, _ ->
                providerItems.mapValues { (_, itemsByKey) -> itemsByKey.keys.toSet() }
            }
            replacePendingProviderDeletes(
                restorePendingProviderWatchedDeletes(
                    stored = restoredProviderPayloads.mapValues { (_, providerPayload) ->
                        providerPayload.pendingDeletes
                    },
                    storedItemKeys = restoredProviderItemKeys,
                    nowEpochMs = WatchedClock.nowEpochMs(),
                ),
            )
            nuvioFullyWatchedSeriesKeys = storedPayload.fullyWatchedSeriesKeys
            expandedSiblingKeys = storedPayload.expandedSiblingKeys
            restoredProviderPayloads.forEach { (providerId, providerPayload) ->
                providerFullyWatchedSeriesKeys[providerId] = providerPayload.fullyWatchedSeriesKeys
                providerExtraWatchedKeys[providerId] =
                    providerPayload.extraWatchedKeys + expandExtraWatchedKeys(providerPayload.extraWatchedKeyGroups)
            }
            loadedProviders += restoredProviderPayloads.keys
        } else {
            lastSuccessfulPushEpochMs = 0L
            deltaCursorEventId = 0L
            deltaInitialized = false
            nuvioFullyWatchedSeriesKeys = emptySet()
        }
    }

    internal fun activateSource(source: WatchProgressSource): WatchProgressSource {
        if (!hasLoaded) {
            loadFromDisk(ProfileRepository.activeProfileId)
        }
        return activateEffectiveSource(source)
    }

    private fun activateEffectiveSource(source: WatchProgressSource): WatchProgressSource {
        if (activeSource == source) {
            log.i {
                "Watched source activation unchanged source=$source generation=$sourceGeneration " +
                    "items=${itemCountForSource(source)} loaded=${hasLoadedSource(source)}"
            }
            return source
        }
        val previousSource = activeSource
        activeSource = source
        sourceGeneration += 1L
        stopExtraKeysObserver()
        log.i {
            "Watched source activated previous=$previousSource current=$source generation=$sourceGeneration " +
                "provider=${source.providerId?.storageId}"
        }
        publish()
        startExtraKeysObserverIfNeeded()
        return source
    }

    private fun newRefreshOperation(profileId: Int): WatchedRefreshOperation? {
        if (ProfileRepository.activeProfileId != profileId) return null
        if (!hasLoaded || currentProfileId != profileId) return null
        return WatchedRefreshOperation(
            profileId = profileId,
            profileGeneration = profileGeneration,
            sourceOperation = WatchedSourceOperation(
                source = activeSource,
                generation = sourceGeneration,
            ),
        )
    }

    private fun isActiveOperation(operation: WatchedRefreshOperation): Boolean =
        currentProfileId == operation.profileId &&
            profileGeneration == operation.profileGeneration &&
            ProfileRepository.activeProfileId == operation.profileId &&
            isWatchedSourceOperationCurrent(
                operation = operation.sourceOperation,
                activeSource = activeSource,
                activeGeneration = sourceGeneration,
            )

    suspend fun pullFromServer(profileId: Int) {
        TrackingProviderRegistry.ensureLoaded()
        TrackingSettingsRepository.ensureLoaded()
        refreshForSource(
            profileId = profileId,
            source = effectiveWatchedSource(
                requestedSource = TrackingSettingsRepository.uiState.value.watchProgressSource,
                connectedProviderIds = connectedWatchedProviderIds(),
            ),
            forceSnapshot = false,
        )
    }

    suspend fun forceSnapshotRefreshFromServer(profileId: Int) {
        TrackingProviderRegistry.ensureLoaded()
        TrackingSettingsRepository.ensureLoaded()
        refreshForSource(
            profileId = profileId,
            source = effectiveWatchedSource(
                requestedSource = TrackingSettingsRepository.uiState.value.watchProgressSource,
                connectedProviderIds = connectedWatchedProviderIds(),
            ),
            forceSnapshot = true,
        )
    }

    internal suspend fun refreshForSource(
        profileId: Int,
        source: WatchProgressSource,
        forceSnapshot: Boolean = true,
    ): Boolean {
        TrackingProviderRegistry.ensureLoaded()
        TrackingSettingsRepository.ensureLoaded()
        if (ProfileRepository.activeProfileId != profileId) {
            log.d { "Skipping watched refresh for inactive profile $profileId" }
            return false
        }
        if (!hasLoaded || currentProfileId != profileId) {
            loadFromDisk(profileId)
        }

        val effectiveSource = activateEffectiveSource(source)
        val operation = newRefreshOperation(profileId) ?: return false
        log.i {
            "Watched refresh request profile=$profileId requestedSource=$source effectiveSource=$effectiveSource " +
                "forceSnapshot=$forceSnapshot profileGeneration=$profileGeneration " +
                "sourceGeneration=$sourceGeneration"
        }
        if (effectiveSource.providerId == null) {
            val authState = AuthRepository.state.value
            if (authState !is AuthState.Authenticated || authState.isAnonymous) {
                // Local watched state is authoritative when this account has no Nuvio upstream.
                nuvioHasLoaded = true
                nuvioHasLoadedRemote = true
                publish()
                return true
            }
        }
        val refreshed = try {
            effectiveSource.providerId?.let { providerId ->
                val provider = TrackingProviderRegistry.watchedProvider(providerId)
                    ?: run {
                        log.w { "Watched provider missing provider=${providerId.storageId} source=$effectiveSource" }
                        return false
                    }
                pullSnapshotFromAdapter(
                    adapter = provider,
                    operation = operation,
                    profileId = profileId,
                    resetDeltaState = true,
                )
            } ?: if (forceSnapshot) {
                refreshNuvioSnapshot(
                    operation = operation,
                    profileId = profileId,
                )
            } else {
                pullSupabaseDeltaFromServer(
                    operation = operation,
                    profileId = profileId,
                )
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            log.e(error) { "Failed to refresh watched items from $effectiveSource" }
            false
        }
        if (refreshed) {
            val refreshedProviderId = effectiveSource.providerId
            if (refreshedProviderId == null) {
                flushPendingNuvioSync(
                    profileId = profileId,
                    operationGeneration = operation.profileGeneration,
                )
            } else {
                flushPendingProviderDeletes(
                    providerId = refreshedProviderId,
                    profileId = profileId,
                    operationGeneration = operation.profileGeneration,
                )
            }
        }
        return refreshed
    }

    /**
     * Retries what earlier Nuvio Sync writes could not deliver: marks still dirty and pending
     * deletes. It runs once after each successful Nuvio pull (the pull has already settled which
     * side is newer), never concurrently with itself, and does not reschedule itself on failure.
     * Only marks that still exist locally are pushed, at most [WatchedDirtyPushMaxCount] per flush,
     * and a local unmark waits for a running flush.
     */
    private fun flushPendingNuvioSync(profileId: Int, operationGeneration: Long) {
        accountScopeSnapshot().launch {
            if (!pendingSyncFlushMutex.tryLock()) return@launch
            try {
                flushPendingWatchedSync(
                    dirtyItems = {
                        if (profileId == currentProfileId && operationGeneration == profileGeneration) {
                            itemsStore.read { nuvioItems, _, dirtyNuvioKeys, _ ->
                                dirtyWatchedItemsToPush(localItems = nuvioItems, dirtyKeys = dirtyNuvioKeys)
                            }
                        } else {
                            emptyList()
                        }
                    },
                    pendingDeletes = {
                        if (profileId == currentProfileId && operationGeneration == profileGeneration) {
                            pendingNuvioDeletesSnapshot()
                        } else {
                            emptyMap()
                        }
                    },
                    push = { items ->
                        syncAdapter.push(profileId = profileId, items = items)
                        recordSuccessfulPush(
                            profileId = profileId,
                            operationGeneration = operationGeneration,
                            items = items,
                        )
                    },
                    delete = { deletes ->
                        syncAdapter.delete(profileId = profileId, items = deletes.values)
                        recordSuccessfulDelete(
                            profileId = profileId,
                            operationGeneration = operationGeneration,
                            deletes = deletes,
                        )
                    },
                    onFailure = { error ->
                        log.w { "Failed to flush pending watched sync: ${error.message}" }
                    },
                )
            } finally {
                pendingSyncFlushMutex.unlock()
            }
        }
    }

    /**
     * Retries tracker deletes that an earlier attempt could not deliver. It runs once after each
     * successful pull from that tracker, never concurrently with another flush, and does not
     * reschedule itself on failure. A tombstone stays until the tracker accepts the delete, a newer
     * mark pulled from the tracker supersedes it, or the bound drops it.
     */
    private fun flushPendingProviderDeletes(
        providerId: TrackingProviderId,
        profileId: Int,
        operationGeneration: Long,
    ) {
        accountScopeSnapshot().launch {
            if (!pendingSyncFlushMutex.tryLock()) return@launch
            try {
                if (profileId != currentProfileId || operationGeneration != profileGeneration) return@launch
                val pendingDeletes = providerWatchedDeletesToFlush(pendingProviderDeletesSnapshot(providerId))
                if (pendingDeletes.isEmpty()) return@launch
                val provider = TrackingProviderRegistry.connectedWatchedProviders()
                    .firstOrNull { it.providerId == providerId }
                    ?: return@launch
                provider.delete(profileId = profileId, items = pendingDeletes.values)
                recordSuccessfulProviderDelete(
                    providerId = providerId,
                    profileId = profileId,
                    operationGeneration = operationGeneration,
                    deletes = pendingDeletes,
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                log.w { "Failed to retry pending ${providerId.storageId} watched deletes: ${error.message}" }
            } finally {
                pendingSyncFlushMutex.unlock()
            }
        }
    }

    private suspend fun refreshNuvioSnapshot(
        operation: WatchedRefreshOperation,
        profileId: Int,
    ): Boolean {
        val cursorBeforeSnapshot = try {
            syncAdapter.getDeltaCursor(profileId)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Throwable) {
            null
        }
        if (!isActiveOperation(operation)) return false

        val applied = pullSnapshotFromAdapter(
            adapter = syncAdapter,
            operation = operation,
            profileId = profileId,
            resetDeltaState = cursorBeforeSnapshot == null,
        )
        if (!applied || !isActiveOperation(operation)) return false
        if (cursorBeforeSnapshot != null) {
            deltaCursorEventId = cursorBeforeSnapshot
            deltaInitialized = true
            persist()
        }
        return true
    }

    private suspend fun pullSnapshotFromAdapter(
        adapter: WatchedSyncAdapter,
        operation: WatchedRefreshOperation,
        profileId: Int,
        resetDeltaState: Boolean,
    ): Boolean {
        val serverItems = adapter.pull(
            profileId = profileId,
            pageSize = watchedItemsPageSize,
        )
        val fullyWatchedSeriesKeys = adapter.pullFullyWatchedSeriesKeys(profileId)
        val extraWatchedKeys = adapter.pullExtraWatchedKeys(profileId)
        val source = operation.sourceOperation.source
        log.i {
            "Watched adapter result source=$source provider=${source.providerId?.storageId ?: "nuvio"} " +
                "profile=$profileId serverItems=${serverItems.size} " +
                "movies=${serverItems.count { it.type == "movie" }} " +
                "episodes=${serverItems.count { it.season != null && it.episode != null }} " +
                "seriesSummaries=${serverItems.count { it.type != "movie" && it.season == null }} " +
                "fullyWatchedSeries=${fullyWatchedSeriesKeys?.size} " +
                "itemKeys=[${diagnosticItemKeySample(serverItems)}] " +
                "fullyWatchedKeys=[${fullyWatchedSeriesKeys.orEmpty().take(watchedDiagnosticSampleLimit).joinToString(",")}]"
        }
        if (!isActiveOperation(operation)) {
            log.w {
                "Watched adapter result discarded source=$source profile=$profileId " +
                    "operationProfileGeneration=${operation.profileGeneration} currentProfileGeneration=$profileGeneration " +
                    "operationSourceGeneration=${operation.sourceOperation.generation} currentSourceGeneration=$sourceGeneration " +
                    "activeSource=$activeSource"
            }
            return false
        }
        // Items unmarked locally whose Nuvio Sync or tracker delete is still pending must not come back.
        val pendingDeleteFilter = filterServerWatchedPendingDeletion(
            serverItems = serverItems,
            pendingDeletes = pendingDeletesSnapshotForSource(source),
        )
        clearPendingDeletesForSource(source, pendingDeleteFilter.supersededKeys)
        itemsStore.update { nuvioItems, providerItems, dirtyNuvioKeys, dirtyProviderKeys ->
            val items = source.providerId
                ?.let { providerId -> providerItems[providerId]?.values.orEmpty() }
                ?: nuvioItems.values
            val dirtyKeys = source.providerId
                ?.let { providerId -> dirtyProviderKeys.getOrPut(providerId, ::mutableSetOf) }
                ?: dirtyNuvioKeys
            val merged = mergeWatchedSnapshot(
                serverItems = pendingDeleteFilter.serverItems,
                localItems = items.toList(),
                dirtyKeys = dirtyKeys,
                acknowledgeDirtyByPresence = source.providerId != null,
            )
            replaceWatchedItemsForSource(
                source = source,
                nuvioItems = nuvioItems,
                providerItems = providerItems,
                replacement = merged.items,
            )
            dirtyKeys.clear()
            dirtyKeys += merged.dirtyKeys
        }
        fullyWatchedSeriesKeys?.let { keys ->
            setFullyWatchedSeriesKeysForSource(source, keys)
        }
        source.providerId?.let { providerId ->
            providerExtraWatchedKeys[providerId] = extraWatchedKeysWithoutPendingDeletes(
                extraKeys = extraWatchedKeys,
                pendingDeletes = pendingProviderDeletesSnapshot(providerId),
            )
            loadedProviders += providerId
            providersLoadedFromRemote += providerId
        } ?: run {
            nuvioHasLoaded = true
            nuvioHasLoadedRemote = true
            if (resetDeltaState) {
                deltaCursorEventId = 0L
                deltaInitialized = false
            }
        }
        publish()
        persist()
        return true
    }

    private suspend fun pullSupabaseDeltaFromServer(
        operation: WatchedRefreshOperation,
        profileId: Int,
    ): Boolean {
        if (!isActiveOperation(operation)) return false
        if (!deltaInitialized) {
            val cursorBeforeSnapshot = try {
                syncAdapter.getDeltaCursor(profileId)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Throwable) {
                null
            }
            if (!isActiveOperation(operation)) return false
            if (cursorBeforeSnapshot == null) {
                return pullSnapshotFromAdapter(
                    adapter = syncAdapter,
                    operation = operation,
                    profileId = profileId,
                    resetDeltaState = true,
                )
            }
            val applied = pullSnapshotFromAdapter(
                adapter = syncAdapter,
                operation = operation,
                profileId = profileId,
                resetDeltaState = false,
            )
            if (!applied || !isActiveOperation(operation)) return false
            deltaCursorEventId = cursorBeforeSnapshot
            deltaInitialized = true
            persist()
            return true
        }

        var cursor = deltaCursorEventId
        var changed = false

        while (true) {
            val events = syncAdapter.pullDelta(
                profileId = profileId,
                sinceEventId = cursor,
                limit = watchedItemsDeltaPageSize,
            )
            if (!isActiveOperation(operation)) return false
            if (events.isEmpty()) break

            val pendingDeletes = pendingNuvioDeletesSnapshot()
            val supersededDeleteKeys = itemsStore.update { nuvioItems, _, dirtyNuvioKeys, _ ->
                applyWatchedDeltaEvents(
                    targetItems = nuvioItems,
                    dirtyKeys = dirtyNuvioKeys,
                    events = events,
                    pendingDeletes = pendingDeletes,
                )
            }
            clearPendingNuvioDeletes(supersededDeleteKeys)
            cursor = maxOf(cursor, events.maxOf { it.eventId })
            deltaCursorEventId = cursor
            deltaInitialized = true
            changed = true

            if (events.size < watchedItemsDeltaPageSize) break
        }

        if (!isActiveOperation(operation)) return false
        nuvioHasLoaded = true
        val remoteReadinessChanged = !nuvioHasLoadedRemote
        nuvioHasLoadedRemote = true
        if (changed || remoteReadinessChanged) {
            publish()
        }
        if (changed) {
            persist()
        }
        return true
    }

    private fun applyWatchedDeltaEvents(
        targetItems: MutableMap<String, WatchedItem>,
        dirtyKeys: MutableSet<String>,
        events: Collection<WatchedDeltaEvent>,
        pendingDeletes: Map<String, WatchedItem>,
    ): Set<String> {
        var upsertCount = 0
        var deleteCount = 0
        var removedCount = 0
        var removedByFallbackKeyCount = 0
        var preservedDirtyCount = 0
        var acknowledgedDirtyCount = 0
        var ignoredCount = 0
        val supersededDeleteKeys = mutableSetOf<String>()

        events.forEach { event ->
            val key = watchedItemKey(event.contentType, event.contentId, event.season, event.episode)
            when (event.operation.lowercase()) {
                watchedDeltaOperationUpsert -> {
                    upsertCount += 1
                    val remoteItem = WatchedItem(
                        id = event.contentId,
                        type = event.contentType,
                        name = event.title,
                        season = event.season,
                        episode = event.episode,
                        markedAtEpochMs = normalizeWatchedMarkedAtEpochMs(event.watchedAt),
                    )
                    val pendingDelete = pendingDeletes[key]
                    if (
                        key !in targetItems &&
                        isRemoteWatchedPendingDeletion(remoteItem.markedAtEpochMs, pendingDelete)
                    ) {
                        // Unmarked locally and the Nuvio Sync delete is still pending.
                        ignoredCount += 1
                        return@forEach
                    }
                    if (pendingDelete != null) {
                        supersededDeleteKeys += key
                    }
                    val localItem = targetItems[key]?.normalizedMarkedAt()
                    if (
                        key in dirtyKeys &&
                        localItem != null &&
                        remoteItem.markedAtEpochMs < localItem.markedAtEpochMs
                    ) {
                        preservedDirtyCount += 1
                    } else {
                        targetItems[key] = remoteItem
                        if (dirtyKeys.remove(key)) {
                            acknowledgedDirtyCount += 1
                        }
                    }
                }
                watchedDeltaOperationDelete -> {
                    deleteCount += 1
                    val matchingKey = if (key in targetItems) {
                        key
                    } else {
                        findWatchedItemStableDeleteKey(
                            targetItems = targetItems,
                            contentId = event.contentId,
                            contentType = event.contentType,
                            season = event.season,
                            episode = event.episode,
                        )
                    }
                    if (matchingKey == null) {
                        return@forEach
                    }
                    if (matchingKey in dirtyKeys) {
                        preservedDirtyCount += 1
                        return@forEach
                    }
                    val removedItem = targetItems.remove(matchingKey)
                    if (removedItem != null) {
                        removedCount += 1
                        if (matchingKey != key) {
                            removedByFallbackKeyCount += 1
                        }
                    }
                }
                else -> {
                    ignoredCount += 1
                }
            }
        }

        log.i {
            "Applied watched delta events total=${events.size} upserts=$upsertCount deletes=$deleteCount " +
                "removed=$removedCount removedByFallbackKey=$removedByFallbackKeyCount " +
                "preservedDirty=$preservedDirtyCount acknowledgedDirty=$acknowledgedDirtyCount " +
                "ignored=$ignoredCount"
        }
        return supersededDeleteKeys
    }

    private fun findWatchedItemStableDeleteKey(
        targetItems: Map<String, WatchedItem>,
        contentId: String,
        contentType: String,
        season: Int?,
        episode: Int?,
    ): String? = targetItems.entries.firstOrNull { (_, item) ->
        item.id == contentId &&
            watchedDeleteTypesCompatible(remoteType = contentType, localType = item.type) &&
            item.season == season &&
            item.episode == episode
    }?.key

    private fun watchedDeleteTypesCompatible(remoteType: String, localType: String): Boolean {
        if (remoteType.equals(localType, ignoreCase = true)) return true
        return remoteType.isSeriesLikeWatchingContentType() && localType.isSeriesLikeWatchingContentType()
    }

    private fun itemsForSourceSnapshot(source: WatchProgressSource): List<WatchedItem> =
        itemsStore.read { nuvioItems, providerItems, _, _ ->
            val items = source.providerId
                ?.let { providerId -> providerItems[providerId]?.values.orEmpty() }
                ?: nuvioItems.values
            items.toList()
        }

    private fun fullyWatchedSeriesKeysForSource(source: WatchProgressSource): Set<String> =
        source.providerId
            ?.let { providerId -> providerFullyWatchedSeriesKeys[providerId].orEmpty() }
            ?: nuvioFullyWatchedSeriesKeys

    private fun setFullyWatchedSeriesKeysForSource(
        source: WatchProgressSource,
        keys: Set<String>,
    ) {
        source.providerId?.let { providerId ->
            providerFullyWatchedSeriesKeys[providerId] = keys
        } ?: run {
            nuvioFullyWatchedSeriesKeys = keys
        }
    }

    private fun hasLoadedSource(source: WatchProgressSource): Boolean =
        source.providerId?.let(loadedProviders::contains) ?: nuvioHasLoaded

    private fun itemCountForSource(source: WatchProgressSource): Int =
        itemsStore.read { nuvioItems, providerItems, _, _ ->
            source.providerId
                ?.let { providerId -> providerItems[providerId]?.size ?: 0 }
                ?: nuvioItems.size
        }

    fun toggleWatched(item: WatchedItem) {
        ensureLoaded()
        val isMarked = isWatched(
            id = item.id,
            type = item.type,
            season = item.season,
            episode = item.episode,
        )
        if (isMarked) {
            unmarkWatched(item)
        } else {
            markWatched(item)
        }
    }

    fun markWatched(item: WatchedItem) {
        markWatched(listOf(item))
    }

    fun markWatched(items: Collection<WatchedItem>) {
        markWatched(items = items, trackerHistorySync = WatchedTrackerHistorySync.Mirror)
    }

    internal fun markWatchedFromPlaybackCompletion(item: WatchedItem, syncRemote: Boolean = true) {
        markWatched(
            items = listOf(item),
            trackerHistorySync = WatchedTrackerHistorySync.Skip,
            syncRemote = syncRemote,
        )
    }

    private fun markWatched(
        items: Collection<WatchedItem>,
        trackerHistorySync: WatchedTrackerHistorySync,
        syncRemote: Boolean = true,
    ) {
        ensureLoaded()
        if (items.isEmpty()) return
        val source = activeSource
        val markedAt = WatchedClock.nowEpochMs()
        val timestampedItems = items.map { watchedItem ->
            watchedItem.copy(markedAtEpochMs = markedAt)
        }
        itemsStore.update { nuvioItems, providerItems, dirtyNuvioKeys, dirtyProviderKeys ->
            val targetItems = source.providerId
                ?.let { providerId -> providerItems.getOrPut(providerId, ::mutableMapOf) }
                ?: nuvioItems
            val dirtyKeys = source.providerId
                ?.let { providerId -> dirtyProviderKeys.getOrPut(providerId, ::mutableSetOf) }
                ?: dirtyNuvioKeys
            timestampedItems.forEach { watchedItem ->
                val key = watchedItemKey(watchedItem.type, watchedItem.id, watchedItem.season, watchedItem.episode)
                targetItems[key] = watchedItem
                dirtyKeys += key
            }
        }
        // A new local mark supersedes an unconfirmed delete of the same item.
        val markedProviderId = source.providerId
        if (markedProviderId == null) {
            synchronized(pendingDeletesLock) {
                pendingNuvioDeletes = cancelPendingWatchedDeletes(
                    pendingDeletes = pendingNuvioDeletes,
                    markedItems = timestampedItems,
                )
            }
        } else {
            synchronized(pendingDeletesLock) {
                pendingProviderDeletes = cancelPendingProviderWatchedDeletes(
                    pendingDeletes = pendingProviderDeletes,
                    providerId = markedProviderId,
                    markedItems = timestampedItems,
                )
            }
        }
        publish()
        persist()
        if (syncRemote) {
            pushMarksToServer(
                items = timestampedItems,
                trackerHistorySync = trackerHistorySync,
                source = source,
            )
        }
    }

    /** The marks stored on this device, also while a tracker is the watched source. */
    internal fun exportBackupItems(profileId: Int): List<WatchedItem> {
        ensureLoaded()
        check(currentProfileId == profileId) { "Profile $profileId is not active" }
        return itemsStore.read { nuvioItems, _, _, _ -> nuvioItems.values.map(WatchedItem::normalizedMarkedAt) }
    }

    /**
     * Merges backup marks into the local history and leaves tracker history alone. The new marks stay
     * dirty, so with an account they reach the server on the next sync. Throws, with nothing changed, if
     * they cannot be saved.
     */
    internal fun importBackupItems(profileId: Int, items: Collection<WatchedItem>): BackupMergeResult {
        ensureLoaded()
        check(currentProfileId == profileId) { "Profile $profileId is not active" }
        val application = itemsStore.update { nuvioItems, _, dirtyNuvioKeys, _ ->
            val changes = watchedBackupChanges(localByKey = nuvioItems, imported = items)
            val previous = nuvioItems.filterKeys { key -> key in changes }
            nuvioItems.putAll(changes)
            WatchedBackupApplication(
                applied = changes,
                previous = previous,
                newlyDirtyKeys = changes.keys.filterTo(mutableSetOf()) { key -> dirtyNuvioKeys.add(key) },
            )
        }
        if (application.applied.isEmpty()) return BackupMergeResult.Unchanged
        val previousDeletes = pendingNuvioDeletesSnapshot()
        synchronized(pendingDeletesLock) {
            pendingNuvioDeletes = cancelPendingWatchedDeletes(
                pendingDeletes = pendingNuvioDeletes,
                markedItems = application.applied.values,
            )
        }
        val undo: () -> Unit = {
            itemsStore.update { nuvioItems, _, dirtyNuvioKeys, _ ->
                application.applied.forEach { (key, item) ->
                    if (nuvioItems[key] != item) return@forEach
                    val previous = application.previous[key]
                    if (previous == null) nuvioItems.remove(key) else nuvioItems[key] = previous
                    if (key in application.newlyDirtyKeys) dirtyNuvioKeys.remove(key)
                }
            }
            replacePendingNuvioDeletes(previousDeletes)
            publish()
            persist()
        }
        try {
            // A larger payload would be thrown away on the next start, with the history already here.
            check(shouldRestoreWatchedPayload(encodedPayload().length)) { "Watched history would become too large" }
            persistOrThrow()
        } catch (error: Throwable) {
            runCatching(undo)
            throw error
        }
        publish()
        return BackupMergeResult(changedCount = application.applied.size, undo = undo)
    }

    fun unmarkWatched(item: WatchedItem) {
        unmarkWatched(listOf(item))
    }

    fun unmarkWatched(
        id: String,
        type: String,
        season: Int? = null,
        episode: Int? = null,
    ) {
        unmarkWatched(
            listOf(
                WatchedItem(
                    id = id,
                    type = type,
                    name = "",
                    season = season,
                    episode = episode,
                    markedAtEpochMs = 0L,
                ),
            ),
        )
    }

    fun unmarkWatched(items: Collection<WatchedItem>) {
        ensureLoaded()
        if (items.isEmpty()) return
        val source = activeSource
        val (removedItems, removedExtraKeys) = itemsStore.update { nuvioItems, providerItems, dirtyNuvioKeys, dirtyProviderKeys ->
            val targetItems = source.providerId
                ?.let { providerId -> providerItems.getOrPut(providerId, ::mutableMapOf) }
                ?: nuvioItems
            val dirtyKeys = source.providerId
                ?.let { providerId -> dirtyProviderKeys.getOrPut(providerId, ::mutableSetOf) }
                ?: dirtyNuvioKeys
            var extraKeysChanged = false
            val removed = items.mapNotNull { watchedItem ->
                val keys = watchedItemKeys(
                    type = watchedItem.type,
                    id = watchedItem.id,
                    season = watchedItem.season,
                    episode = watchedItem.episode,
                )
                val matchingKey = keys.firstOrNull(targetItems::containsKey)
                source.providerId?.let { providerId ->
                    providerExtraWatchedKeys[providerId]?.let { extraKeys ->
                        val updated = extraKeys - keys
                        if (updated != extraKeys) {
                            providerExtraWatchedKeys[providerId] = updated
                            extraKeysChanged = true
                        }
                    }
                }
                matchingKey?.let(targetItems::remove)?.let { storeItem ->
                    if (watchedItem.videoId != null && storeItem.videoId == null) {
                        storeItem.copy(videoId = watchedItem.videoId)
                    } else {
                        storeItem
                    }
                }?.also { dirtyKeys.remove(matchingKey) }
            }
            removed to extraKeysChanged
        }
        if (removedItems.isNotEmpty()) {
            val pendingDeletes = markDeletesPending(items = removedItems, source = source)
            publish()
            persist()
            pushDeleteToServer(items = removedItems, source = source, pendingDeletes = pendingDeletes)
        } else if (source.providerId != null) {
            if (removedExtraKeys) {
                publish()
                persist()
            }
            pushDeleteToServer(items = items.toList(), source = source)
        }
    }

    fun isWatched(
        id: String,
        type: String,
        season: Int? = null,
        episode: Int? = null,
    ): Boolean {
        ensureLoaded()
        val source = activeSource
        val keys = watchedItemKeys(type = type, id = id, season = season, episode = episode)
        val stored = itemsStore.read { nuvioItems, providerItems, _, _ ->
            source.providerId?.let { providerId ->
                providerItems[providerId]?.let { itemsByKey -> keys.any(itemsByKey::containsKey) } == true
            } ?: keys.any(nuvioItems::containsKey)
        }
        if (stored) return true
        val providerId = source.providerId ?: return false
        return providerExtraWatchedKeys[providerId]?.let { extraKeys -> keys.any(extraKeys::contains) } == true
    }

    fun isFullyWatchedSeries(id: String, type: String): Boolean {
        val keys = watchedItemKeys(type = type, id = id)
        return keys.any(_fullyWatchedSeriesKeys.value::contains)
    }

    fun reconcileSeriesWatchedState(
        meta: MetaDetails,
        todayIsoDate: String,
        isEpisodeCompleted: (com.nuvio.app.features.details.MetaVideo) -> Boolean = { false },
    ) {
        if (!meta.type.isSeriesLikeWatchingContentType()) return

        ensureLoaded()
        val shouldMarkSeriesWatched = reconcileFullyWatchedSeriesState(
            meta = meta,
            todayIsoDate = todayIsoDate,
            isEpisodeCompleted = isEpisodeCompleted,
        )
        val seriesWatchedItem = meta.toSeriesWatchedItem()
        val hasSeriesWatchedMarker = isWatched(id = meta.id, type = meta.type)
        log.i {
            "Watched series reconciliation source=$activeSource content=${meta.type}:${meta.id} " +
                "episodes=${meta.videos.size} shouldMarkSeries=$shouldMarkSeriesWatched " +
                "hasSeriesMarker=$hasSeriesWatchedMarker " +
                "matchingItems=${itemsForSourceSnapshot(activeSource).count { it.id == meta.id }}"
        }
        if (shouldMarkSeriesWatched) {
            if (!hasSeriesWatchedMarker) {
                markWatched(seriesWatchedItem)
            }
        } else if (hasSeriesWatchedMarker) {
            unmarkWatched(seriesWatchedItem)
        }
    }

    fun reconcileFullyWatchedSeriesState(
        meta: MetaDetails,
        todayIsoDate: String,
        isEpisodeWatched: (MetaVideo) -> Boolean = { episode ->
            val keys = watchedItemKeys(meta.type, meta.id, episode.season, episode.episode)
            if (keys.any(_uiState.value.watchedKeys::contains)) {
                true
            } else {
                val episodeNumber = episode.episode
                if (episodeNumber != null) {
                    com.nuvio.app.features.simkl.SimklAnimeWatchedFallback.isWatched(episode.id, episodeNumber)
                } else {
                    false
                }
            }
        },
        isEpisodeCompleted: (MetaVideo) -> Boolean = { false },
    ): Boolean {
        if (!meta.type.isSeriesLikeWatchingContentType()) return false

        val shouldMarkSeriesWatched = calculateFullyWatchedSeriesState(
            meta = meta,
            todayIsoDate = todayIsoDate,
            isEpisodeWatched = isEpisodeWatched,
            isEpisodeCompleted = isEpisodeCompleted,
        )
        updateFullyWatchedSeriesStates(
            mapOf(watchedItemKey(meta.type, meta.id) to shouldMarkSeriesWatched),
        )
        return shouldMarkSeriesWatched
    }

    internal fun calculateFullyWatchedSeriesState(
        meta: MetaDetails,
        todayIsoDate: String,
        isEpisodeWatched: (MetaVideo) -> Boolean,
        isEpisodeCompleted: (MetaVideo) -> Boolean,
    ): Boolean {
        if (!meta.type.isSeriesLikeWatchingContentType()) return false

        ensureLoaded()
        return meta.hasWatchedAllMainSeasonEpisodes(todayIsoDate) { episode ->
            isEpisodeWatched(episode) || isEpisodeCompleted(episode)
        }
    }

    fun updateFullyWatchedSeries(
        id: String,
        type: String,
        isFullyWatched: Boolean,
    ) {
        if (!type.isSeriesLikeWatchingContentType()) return
        ensureLoaded()
        updateFullyWatchedSeriesKey(
            key = watchedItemKey(type, id),
            isFullyWatched = isFullyWatched,
        )
    }

    private fun updateFullyWatchedSeriesKey(
        key: String,
        isFullyWatched: Boolean,
    ) {
        updateFullyWatchedSeriesStates(mapOf(key to isFullyWatched))
    }

    internal fun updateFullyWatchedSeriesStates(states: Map<String, Boolean>) {
        if (states.isEmpty()) return
        ensureLoaded()
        val source = activeSource
        val current = fullyWatchedSeriesKeysForSource(source)
        val updated = current.toMutableSet().apply {
            states.forEach { (key, isFullyWatched) ->
                if (isFullyWatched) add(key) else remove(key)
            }
        }
        if (updated == current) return
        setFullyWatchedSeriesKeysForSource(source = source, keys = updated)
        publish()
        persist()
    }

    fun setExpandedFullyWatchedSeriesKeys(keys: Set<String>) {
        if (expandedSiblingKeys == keys) return
        expandedSiblingKeys = keys
        publish()
        persist()
    }

    fun currentExpandedSiblingKeys(): Set<String> = expandedSiblingKeys

    /**
     * Returns the base fully-watched series keys from the active source,
     * without sibling expansion. Used by sibling expansion to avoid feedback loops.
     */
    fun baseFullyWatchedSeriesKeys(): Set<String> = fullyWatchedSeriesKeysForSource(activeSource)

    private fun pushMarksToServer(
        items: Collection<WatchedItem>,
        trackerHistorySync: WatchedTrackerHistorySync,
        source: WatchProgressSource,
    ) {
        val profileId = currentProfileId
        val operationGeneration = profileGeneration
        accountScopeSnapshot().launch {
            runCatching {
                if (items.isEmpty()) return@runCatching
                val outcome = pushToTargetsForSource(
                    profileId = profileId,
                    items = items,
                    trackerHistorySync = trackerHistorySync,
                    source = source,
                )
                if (shouldAcknowledgeNuvioWatchedPush(source = source, outcome = outcome)) {
                    recordSuccessfulPush(
                        profileId = profileId,
                        operationGeneration = operationGeneration,
                        items = items,
                    )
                }
            }.onFailure { e ->
                log.e(e) { "Failed to push watched items" }
            }
        }
    }

    private fun pushDeleteToServer(
        items: Collection<WatchedItem>,
        source: WatchProgressSource,
        pendingDeletes: Map<String, WatchedItem> = emptyMap(),
    ) {
        val profileId = currentProfileId
        val operationGeneration = profileGeneration
        accountScopeSnapshot().launch {
            runCatching {
                if (items.isEmpty()) return@runCatching
                // Wait for a running flush: it may still be pushing one of these items, and this
                // delete must reach the server after that push, not before it.
                val outcome = pendingSyncFlushMutex.withLock {
                    deleteFromTargetsForSource(
                        profileId = profileId,
                        items = items,
                        source = source,
                    )
                }
                val sourceProviderId = source.providerId
                if (sourceProviderId == null) {
                    if (outcome.nuvioSyncSucceeded) {
                        recordSuccessfulDelete(
                            profileId = profileId,
                            operationGeneration = operationGeneration,
                            deletes = pendingDeletes,
                        )
                    }
                } else if (sourceProviderId in outcome.succeededTrackerProviderIds) {
                    recordSuccessfulProviderDelete(
                        providerId = sourceProviderId,
                        profileId = profileId,
                        operationGeneration = operationGeneration,
                        deletes = pendingDeletes,
                    )
                }
            }.onFailure { e ->
                log.e(e) { "Failed to push watched item delete" }
            }
        }
    }

    /**
     * Remembers deletes until the source (Nuvio Sync or the tracker) confirms them, so a pull cannot
     * bring the items back and the next flush can retry. Returns the recorded tombstones by watched
     * key.
     */
    private fun markDeletesPending(
        items: Collection<WatchedItem>,
        source: WatchProgressSource,
    ): Map<String, WatchedItem> {
        source.providerId?.let { providerId ->
            val nowEpochMs = WatchedClock.nowEpochMs()
            val deletes = pendingProviderWatchedDeletesFor(items = items, nowEpochMs = nowEpochMs)
            synchronized(pendingDeletesLock) {
                pendingProviderDeletes = withProviderPendingDeletes(
                    pendingDeletes = pendingProviderDeletes,
                    providerId = providerId,
                    tombstones = boundPendingWatchedDeletes(
                        pendingDeletes = pendingProviderDeletes[providerId].orEmpty() + deletes,
                        nowEpochMs = nowEpochMs,
                    ),
                )
            }
            return deletes
        }
        val authState = AuthRepository.state.value
        // Without a Nuvio account there is no upstream item to delete later.
        if (authState !is AuthState.Authenticated || authState.isAnonymous) return emptyMap()
        val nowEpochMs = WatchedClock.nowEpochMs()
        val deletes = pendingWatchedDeletesFor(items = items, nowEpochMs = nowEpochMs)
        synchronized(pendingDeletesLock) {
            pendingNuvioDeletes = boundPendingWatchedDeletes(
                pendingDeletes = pendingNuvioDeletes + deletes,
                nowEpochMs = nowEpochMs,
            )
        }
        return deletes
    }

    private fun recordSuccessfulDelete(
        profileId: Int,
        operationGeneration: Long,
        deletes: Map<String, WatchedItem>,
    ) {
        if (deletes.isEmpty()) return
        if (profileId != currentProfileId || operationGeneration != profileGeneration) return
        val changed = synchronized(pendingDeletesLock) {
            val remaining = acknowledgePendingWatchedDeletes(
                pendingDeletes = pendingNuvioDeletes,
                deleted = deletes,
            )
            val stateChanged = remaining.size != pendingNuvioDeletes.size
            pendingNuvioDeletes = remaining
            stateChanged
        }
        // An item marked again while its delete was in flight may have been removed on the server
        // by that delete; keep it dirty so the next flush pushes it again.
        val repushed = itemsStore.update { nuvioItems, _, dirtyNuvioKeys, _ ->
            watchedKeysToRepushAfterDelete(currentItems = nuvioItems, deleted = deletes.values)
                .count { key -> dirtyNuvioKeys.add(key) } > 0
        }
        if (changed || repushed) persist()
    }

    private fun recordSuccessfulProviderDelete(
        providerId: TrackingProviderId,
        profileId: Int,
        operationGeneration: Long,
        deletes: Map<String, WatchedItem>,
    ) {
        if (deletes.isEmpty()) return
        if (profileId != currentProfileId || operationGeneration != profileGeneration) return
        val changed = synchronized(pendingDeletesLock) {
            val current = pendingProviderDeletes[providerId].orEmpty()
            val remaining = acknowledgePendingWatchedDeletes(
                pendingDeletes = current,
                deleted = deletes,
            )
            val stateChanged = remaining.size != current.size
            pendingProviderDeletes = withProviderPendingDeletes(
                pendingDeletes = pendingProviderDeletes,
                providerId = providerId,
                tombstones = remaining,
            )
            stateChanged
        }
        if (changed) persist()
    }

    private fun pendingNuvioDeletesSnapshot(): Map<String, WatchedItem> =
        synchronized(pendingDeletesLock) {
            pendingNuvioDeletes
        }

    private fun pendingProviderDeletesSnapshot(providerId: TrackingProviderId): Map<String, WatchedItem> =
        synchronized(pendingDeletesLock) {
            pendingProviderDeletes[providerId].orEmpty()
        }

    private fun pendingDeletesSnapshotForSource(source: WatchProgressSource): Map<String, WatchedItem> {
        val providerId = source.providerId ?: return pendingNuvioDeletesSnapshot()
        return pendingProviderDeletesSnapshot(providerId)
    }

    private fun clearPendingDeletesForSource(source: WatchProgressSource, keys: Set<String>) {
        val providerId = source.providerId
        if (providerId == null) {
            clearPendingNuvioDeletes(keys)
        } else {
            clearPendingProviderDeletes(providerId, keys)
        }
    }

    private fun replacePendingProviderDeletes(
        pendingDeletes: Map<TrackingProviderId, Map<String, WatchedItem>>,
    ) {
        synchronized(pendingDeletesLock) {
            pendingProviderDeletes = pendingDeletes
        }
    }

    private fun clearPendingProviderDeletes(providerId: TrackingProviderId, keys: Set<String>) {
        if (keys.isEmpty()) return
        synchronized(pendingDeletesLock) {
            pendingProviderDeletes = withProviderPendingDeletes(
                pendingDeletes = pendingProviderDeletes,
                providerId = providerId,
                tombstones = pendingProviderDeletes[providerId].orEmpty().filterKeys { key -> key !in keys },
            )
        }
    }

    private fun replacePendingNuvioDeletes(pendingDeletes: Map<String, WatchedItem>) {
        synchronized(pendingDeletesLock) {
            pendingNuvioDeletes = pendingDeletes
        }
    }

    private fun clearPendingNuvioDeletes(keys: Set<String>) {
        if (keys.isEmpty()) return
        synchronized(pendingDeletesLock) {
            pendingNuvioDeletes = pendingNuvioDeletes.filterKeys { key -> key !in keys }
        }
    }

    private fun publish() {
        val (nuvioItems, providerItems) = itemsStore.read { storedNuvioItems, storedProviderItems, _, _ ->
            storedNuvioItems.values.toList() to storedProviderItems.mapValues { (_, itemsByKey) ->
                itemsByKey.values.toList()
            }
        }
        val items = watchedItemsForSource(
            source = activeSource,
            nuvioItems = nuvioItems,
            providerItems = providerItems,
        )
            .map(WatchedItem::normalizedMarkedAt)
            .sortedByDescending { it.markedAtEpochMs }
        val fullyWatchedSeriesKeys = fullyWatchedSeriesKeysForSource(activeSource)
        val watchedKeys = items.mapTo(linkedSetOf()) {
            watchedItemKey(it.type, it.id, it.season, it.episode)
        }
        // Merge extra watched keys from providers (e.g. Simkl anime alternate IDs)
        activeSource.providerId?.let { providerId ->
            providerExtraWatchedKeys[providerId]?.let { extraKeys -> watchedKeys += extraKeys }
        }
        val isLoaded = hasLoadedSource(activeSource)
        val hasLoadedRemoteItems = activeSource.providerId
            ?.let(providersLoadedFromRemote::contains)
            ?: nuvioHasLoadedRemote
        _fullyWatchedSeriesKeys.value = fullyWatchedSeriesKeys + expandedSiblingKeys
        _uiState.value = WatchedUiState(
            items = items,
            watchedKeys = watchedKeys,
            isLoaded = isLoaded,
            hasLoadedRemoteItems = hasLoadedRemoteItems,
        )
        log.i {
            "Watched publish source=$activeSource provider=${activeSource.providerId?.storageId ?: "nuvio"} " +
                "items=${items.size} keys=${watchedKeys.size} fullyWatchedSeries=${fullyWatchedSeriesKeys.size} " +
                "isLoaded=$isLoaded hasLoadedRemote=$hasLoadedRemoteItems " +
                "itemKeys=[${diagnosticItemKeySample(items)}] " +
                "fullyWatchedKeys=[${fullyWatchedSeriesKeys.take(watchedDiagnosticSampleLimit).joinToString(",")}]"
        }
    }

    private fun diagnosticItemKeySample(items: Collection<WatchedItem>): String = items
        .asSequence()
        .take(watchedDiagnosticSampleLimit)
        .joinToString(separator = ",") { item ->
            watchedItemKey(item.type, item.id, item.season, item.episode)
        }

    /**
     * Observes provider extra watched keys (e.g. Simkl anime alternate IDs).
     * When the provider's snapshot changes (after mutations, syncs), recomputes
     * extra keys, re-pulls watched items, and re-publishes so watchedKeys and
     * items stay reactive and current.
     */
    private fun startExtraKeysObserverIfNeeded() {
        if (extraKeysObserverJob != null) return
        val providerId = activeSource.providerId ?: return
        val adapter = TrackingProviderRegistry.connectedWatchedProviders()
            .firstOrNull { it.providerId == providerId } ?: return
        extraKeysObserverJob = accountScopeSnapshot().launch {
            adapter.observeExtraWatchedKeys(currentProfileId)
                .distinctUntilChanged()
                .collectLatest { extraKeys ->
                    val keysChanged = extraWatchedKeysChanged(
                        previous = providerExtraWatchedKeys[providerId],
                        current = extraKeys,
                    )
                    if (keysChanged) {
                        val freshItems = watchedProviderRefreshOrNull(
                            refresh = {
                                adapter.pull(
                                    profileId = currentProfileId,
                                    pageSize = watchedItemsPageSize,
                                )
                            },
                            onFailure = { error ->
                                log.w(error) { "Failed to refresh watched items from ${providerId.storageId}" }
                            },
                        ) ?: return@collectLatest
                        val pendingDeleteFilter = filterServerWatchedPendingDeletion(
                            serverItems = freshItems,
                            pendingDeletes = pendingProviderDeletesSnapshot(providerId),
                        )
                        clearPendingProviderDeletes(providerId, pendingDeleteFilter.supersededKeys)
                        providerExtraWatchedKeys[providerId] = extraWatchedKeysWithoutPendingDeletes(
                            extraKeys = extraKeys,
                            pendingDeletes = pendingProviderDeletesSnapshot(providerId),
                        )
                        itemsStore.update { _, providerItems, _, dirtyProviderKeys ->
                            val dirtyKeys = dirtyProviderKeys.getOrPut(providerId, ::mutableSetOf)
                            val merged = mergeWatchedSnapshot(
                                serverItems = pendingDeleteFilter.serverItems,
                                localItems = providerItems[providerId]?.values.orEmpty().toList(),
                                dirtyKeys = dirtyKeys,
                                acknowledgeDirtyByPresence = true,
                            )
                            providerItems[providerId] = merged.items.toMutableMap()
                            dirtyKeys.clear()
                            dirtyKeys += merged.dirtyKeys
                        }
                        loadedProviders += providerId
                        providersLoadedFromRemote += providerId
                        publish()
                        persist()
                    }
                }
        }
    }

    private fun stopExtraKeysObserver() {
        extraKeysObserverJob?.cancel()
        extraKeysObserverJob = null
    }

    /** A save that fails (disk full, file locked) is made up for by the next one; it must not stop the caller. */
    private fun persist() {
        runCatching(::persistOrThrow)
            .onFailure { error -> log.w { "Failed to save the watched history: ${error.message}" } }
    }

    private fun persistOrThrow() {
        synchronized(persistLock) {
            WatchedStorage.savePayload(currentProfileId, encodedPayload())
        }
    }

    private fun encodedPayload(): String {
        val pendingDeletes = pendingNuvioDeletesSnapshot().values.toList()
        val providerPendingDeletes = synchronized(pendingDeletesLock) { pendingProviderDeletes }
        val storedPayload = itemsStore.read { nuvioItems, providerItems, dirtyNuvioKeys, dirtyProviderKeys ->
            val providerIds = buildSet {
                addAll(providerItems.keys)
                addAll(providerPendingDeletes.keys)
                addAll(dirtyProviderKeys.keys)
                addAll(providerFullyWatchedSeriesKeys.keys)
                addAll(providerExtraWatchedKeys.keys)
                addAll(loadedProviders)
            }
            StoredWatchedPayload(
                items = nuvioItems.values
                    .map(WatchedItem::normalizedMarkedAt)
                    .sortedByDescending { it.markedAtEpochMs },
                fullyWatchedSeriesKeys = nuvioFullyWatchedSeriesKeys,
                expandedSiblingKeys = expandedSiblingKeys,
                lastSuccessfulPushEpochMs = lastSuccessfulPushEpochMs,
                deltaCursorEventId = deltaCursorEventId,
                deltaInitialized = deltaInitialized,
                dirtyWatchedKeys = dirtyNuvioKeys.toSet(),
                providerPayloads = providerIds.associate { providerId ->
                    val items = providerItems[providerId]
                        .orEmpty()
                        .values
                        .map(WatchedItem::normalizedMarkedAt)
                    providerId.storageId to StoredProviderWatchedPayload(
                        itemGroups = compactProviderWatchedItems(items),
                        fullyWatchedSeriesKeys = providerFullyWatchedSeriesKeys[providerId].orEmpty(),
                        extraWatchedKeyGroups = compactExtraWatchedKeys(
                            providerExtraWatchedKeys[providerId].orEmpty(),
                        ),
                        dirtyWatchedKeys = dirtyProviderKeys[providerId].orEmpty(),
                        pendingDeletes = providerPendingDeletes[providerId].orEmpty().values.toList(),
                    )
                },
                pendingDeletes = pendingDeletes,
            )
        }
        return json.encodeToString(storedPayload)
    }

    private fun recordSuccessfulPush(
        profileId: Int,
        operationGeneration: Long,
        items: Collection<WatchedItem>,
    ) {
        if (profileId != currentProfileId || operationGeneration != profileGeneration) return
        val latestPushed = items
            .asSequence()
            .map { item -> normalizeWatchedMarkedAtEpochMs(item.markedAtEpochMs) }
            .maxOrNull()
            ?: return
        val changed = itemsStore.update { nuvioItems, _, dirtyNuvioKeys, _ ->
            val acknowledgedDirtyKeys = acknowledgeSuccessfulWatchedPush(
                currentItems = nuvioItems,
                dirtyKeys = dirtyNuvioKeys,
                pushedItems = items,
            )
            val updatedLastSuccessfulPushEpochMs = maxOf(lastSuccessfulPushEpochMs, latestPushed)
            if (
                acknowledgedDirtyKeys == dirtyNuvioKeys &&
                updatedLastSuccessfulPushEpochMs == lastSuccessfulPushEpochMs
            ) {
                false
            } else {
                dirtyNuvioKeys.clear()
                dirtyNuvioKeys += acknowledgedDirtyKeys
                lastSuccessfulPushEpochMs = updatedLastSuccessfulPushEpochMs
                true
            }
        }
        if (changed) persist()
    }

    private suspend fun pushToTargetsForSource(
        profileId: Int,
        items: Collection<WatchedItem>,
        trackerHistorySync: WatchedTrackerHistorySync,
        source: WatchProgressSource,
    ): WatchedPushOutcome {
        var nuvioSyncSucceeded = false
        val succeededTrackerProviderIds = linkedSetOf<TrackingProviderId>()
        if (source.providerId == null) {
            try {
                syncAdapter.push(profileId = profileId, items = items)
                nuvioSyncSucceeded = true
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                log.e(error) { "Failed to push watched items to Nuvio Sync" }
            }
        }

        if (trackerHistorySync == WatchedTrackerHistorySync.Mirror) {
            TrackingProviderRegistry.connectedWatchedProviders().forEach { provider ->
                try {
                    provider.push(profileId = profileId, items = items)
                    succeededTrackerProviderIds += provider.providerId
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Throwable) {
                    log.e(error) { "Failed to push watched items to ${provider.providerId.storageId}" }
                }
            }
        }
        return WatchedPushOutcome(
            nuvioSyncSucceeded = nuvioSyncSucceeded,
            succeededTrackerProviderIds = succeededTrackerProviderIds,
        )
    }

    private suspend fun deleteFromTargetsForSource(
        profileId: Int,
        items: Collection<WatchedItem>,
        source: WatchProgressSource,
    ): WatchedDeleteOutcome {
        var nuvioSyncSucceeded = false
        val succeededTrackerProviderIds = linkedSetOf<TrackingProviderId>()
        if (source.providerId == null) {
            try {
                syncAdapter.delete(profileId = profileId, items = items)
                nuvioSyncSucceeded = true
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                log.e(error) { "Failed to delete watched items from Nuvio Sync" }
            }
        }

        TrackingProviderRegistry.connectedWatchedProviders().forEach { provider ->
            try {
                provider.delete(profileId = profileId, items = items)
                succeededTrackerProviderIds += provider.providerId
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                log.e(error) { "Failed to delete watched items from ${provider.providerId.storageId}" }
            }
        }
        return WatchedDeleteOutcome(
            nuvioSyncSucceeded = nuvioSyncSucceeded,
            succeededTrackerProviderIds = succeededTrackerProviderIds,
        )
    }

    private fun accountScopeSnapshot(): CoroutineScope =
        synchronized(accountScopeLock) {
            accountScope
        }

    private fun connectedWatchedProviderIds(): Set<TrackingProviderId> =
        TrackingProviderRegistry.connectedWatchedProviders()
            .mapTo(linkedSetOf()) { provider -> provider.providerId }
}

internal data class WatchedSnapshotMerge(
    val items: Map<String, WatchedItem>,
    val dirtyKeys: Set<String>,
)

internal fun mergeWatchedSnapshot(
    serverItems: Collection<WatchedItem>,
    localItems: Collection<WatchedItem>,
    dirtyKeys: Set<String>,
    acknowledgeDirtyByPresence: Boolean = false,
): WatchedSnapshotMerge {
    val remoteByKey = serverItems
        .map(WatchedItem::normalizedMarkedAt)
        .associateBy { watchedItemKey(it.type, it.id, it.season, it.episode) }
        .toMutableMap()
    val localByKey = localItems
        .map(WatchedItem::normalizedMarkedAt)
        .associateBy { watchedItemKey(it.type, it.id, it.season, it.episode) }
    val remainingDirtyKeys = dirtyKeys
        .filterTo(mutableSetOf()) { key -> key in localByKey }

    remainingDirtyKeys.toList().forEach { key ->
        val localItem = localByKey.getValue(key)
        val remoteItem = remoteByKey[key]
        if (remoteItem == null) {
            remoteByKey[key] = localItem
        } else if (acknowledgeDirtyByPresence || remoteItem.markedAtEpochMs >= localItem.markedAtEpochMs) {
            remainingDirtyKeys -= key
        } else {
            remoteByKey[key] = localItem
        }
    }

    return WatchedSnapshotMerge(
        items = remoteByKey,
        dirtyKeys = remainingDirtyKeys,
    )
}

internal fun acknowledgeSuccessfulWatchedPush(
    currentItems: Map<String, WatchedItem>,
    dirtyKeys: Set<String>,
    pushedItems: Collection<WatchedItem>,
): Set<String> {
    val remainingDirtyKeys = dirtyKeys.toMutableSet()
    pushedItems
        .map(WatchedItem::normalizedMarkedAt)
        .forEach { pushedItem ->
            val key = watchedItemKey(
                type = pushedItem.type,
                id = pushedItem.id,
                season = pushedItem.season,
                episode = pushedItem.episode,
            )
            val currentItem = currentItems[key]?.normalizedMarkedAt()
            if (currentItem == null || currentItem.markedAtEpochMs <= pushedItem.markedAtEpochMs) {
                remainingDirtyKeys -= key
            }
        }
    return remainingDirtyKeys
}

internal fun effectiveWatchedSource(
    requestedSource: WatchProgressSource,
    connectedProviderIds: Set<TrackingProviderId>,
): WatchProgressSource = effectiveWatchProgressSource(
    requestedSource = requestedSource,
    isProviderAuthenticated = { providerId -> providerId in connectedProviderIds },
)
