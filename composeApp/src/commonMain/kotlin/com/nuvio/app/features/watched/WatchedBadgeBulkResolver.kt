package com.nuvio.app.features.watched

import co.touchlab.kermit.Logger
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.simkl.SimklSyncRepository
import com.nuvio.app.features.simkl.toSimklShowIdSiblings
import com.nuvio.app.features.tracking.TrackingProviderId
import com.nuvio.app.features.tracking.TrackingSettingsRepository
import com.nuvio.app.features.tracking.effectiveWatchProgressSource
import com.nuvio.app.features.tracking.providerId
import com.nuvio.app.features.trakt.TraktProgressRepository
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import com.nuvio.app.features.watching.domain.isSeriesLikeWatchingContentType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

private const val BADGE_RESOLUTION_CONCURRENCY = 2
private const val AMBIGUOUS_MARKER = "__ambiguous__"

private val log = Logger.withTag("WatchedBadgeBulk")
private val badgeMemo = WatchedBadgeResolutionMemo()

suspend fun resolveWatchedBadgesBulk(
    watchedItems: List<WatchedItem>,
    progressEntries: List<WatchProgressEntry>,
    todayIsoDate: String = CurrentDateProvider.todayIsoDate(),
): Boolean = withContext(Dispatchers.Default) {
    val completedProgressVideoIds = progressEntries
        .asSequence()
        .filter { entry -> entry.isEffectivelyCompleted }
        .mapTo(mutableSetOf()) { entry -> entry.videoId }
    val touchedSeriesIds = buildSet {
        watchedItems.forEach { item ->
            if (
                item.type.isSeriesLikeWatchingContentType(includeAnime = true) &&
                item.season != null &&
                item.episode != null
            ) {
                add(item.id)
            }
        }
        progressEntries.forEach { entry ->
            if (
                entry.parentMetaType.isSeriesLikeWatchingContentType(includeAnime = true) &&
                entry.isEpisode &&
                entry.isEffectivelyCompleted
            ) {
                add(entry.parentMetaId)
            }
        }
        WatchedRepository.baseFullyWatchedSeriesKeys().mapNotNullTo(this, ::extractContentIdFromWatchedKey)
    }
    if (touchedSeriesIds.isEmpty()) return@withContext true

    // Use the full watchedKeys from UI state which includes extra keys from
    // provider alternate IDs (e.g. Simkl anime alternate MAL/Kitsu keys).
    val watchedKeys = WatchedRepository.uiState.value.watchedKeys

    val scope = currentWatchedBadgeScope()
    val inputsBySeries = watchedBadgeInputs(
        seriesIds = touchedSeriesIds,
        watchedKeys = watchedKeys,
        progressEntries = progressEntries,
        todayIsoDate = todayIsoDate,
    )
    val pendingSeriesIds = badgeMemo.pending(
        scope = scope,
        inputsBySeries = inputsBySeries,
        fullyWatchedContentIds = WatchedRepository.baseFullyWatchedSeriesKeys()
            .mapNotNullTo(mutableSetOf<String>(), ::extractContentIdFromWatchedKey),
        nowEpochMs = WatchedClock.nowEpochMs(),
    )

    log.i { "Bulk badge resolution starting: ${pendingSeriesIds.size} of ${touchedSeriesIds.size} series" }

    val semaphore = Semaphore(BADGE_RESOLUTION_CONCURRENCY)
    val resolutions = Channel<Pair<String, Boolean>>(Channel.UNLIMITED)
    try {
        coroutineScope {
            pendingSeriesIds.forEach { contentId ->
                launch {
                    semaphore.withPermit {
                        val inputs = inputsBySeries.getValue(contentId)
                        val meta = try {
                            MetaDetailsRepository.fetch(type = "series", id = contentId, cacheResult = false)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                            null
                        }
                        if (meta == null || !meta.type.isSeriesLikeWatchingContentType(includeAnime = true) || meta.videos.isEmpty()) {
                            badgeMemo.recordFailed(scope, contentId, inputs, WatchedClock.nowEpochMs())
                            return@withPermit
                        }
                        val isFullyWatched = WatchedRepository.calculateFullyWatchedSeriesState(
                            meta = meta,
                            todayIsoDate = todayIsoDate,
                            isEpisodeWatched = { episode ->
                                val keys = watchedItemKeys(meta.type, meta.id, episode.season, episode.episode)
                                if (keys.any(watchedKeys::contains)) {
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
                            isEpisodeCompleted = { episode ->
                                meta.episodePlaybackId(episode) in completedProgressVideoIds
                            },
                        )
                        resolutions.trySend(watchedItemKey(meta.type, meta.id) to isFullyWatched)
                        badgeMemo.recordResolved(scope, contentId, inputs, meta.id, isFullyWatched)
                    }
                }
            }
        }
    } finally {
        // Also when Home is left half way: what has been loaded by then is not loaded again.
        val resolvedStates = generateSequence { resolutions.tryReceive().getOrNull() }.toMap(linkedMapOf())
        if (currentWatchedBadgeScope() == scope) {
            WatchedRepository.updateFullyWatchedSeriesStates(resolvedStates)
        }
        log.i { "Bulk badge resolution complete: resolved ${resolvedStates.size}/${pendingSeriesIds.size}" }
    }

    expandFullyWatchedWithSiblings()
    badgeMemo.isComplete(touchedSeriesIds)
}

private fun currentWatchedBadgeScope() = WatchedBadgeScope(
    profileId = ProfileRepository.activeProfileId,
    source = WatchProgressRepository.activeSourceState.value,
)

internal fun watchedBadgeInputs(
    seriesIds: Set<String>,
    watchedKeys: Set<String>,
    progressEntries: List<WatchProgressEntry>,
    todayIsoDate: String,
): Map<String, WatchedBadgeInputs> {
    val keysBySeries = watchedKeys.groupBy(::extractContentIdFromWatchedKey)
    val completedBySeries = progressEntries
        .filter { entry -> entry.isEffectivelyCompleted }
        .groupBy(WatchProgressEntry::parentMetaId, WatchProgressEntry::videoId)
    return seriesIds.associateWith { contentId ->
        WatchedBadgeInputs(
            todayIsoDate = todayIsoDate,
            watchedKeys = keysBySeries[contentId].orEmpty().toSet(),
            completedVideoIds = completedBySeries[contentId].orEmpty().toSet(),
        )
    }
}

fun expandFullyWatchedWithSiblings() {
    val siblingMap = getActiveProviderSiblingMap()
    if (siblingMap.isEmpty()) {
        WatchedRepository.setExpandedFullyWatchedSeriesKeys(emptySet())
        return
    }

    // Use base keys (without previous sibling expansion) to avoid feedback loops
    val baseKeys = WatchedRepository.baseFullyWatchedSeriesKeys()
    if (baseKeys.isEmpty()) {
        WatchedRepository.setExpandedFullyWatchedSeriesKeys(emptySet())
        return
    }

    // Compute only the sibling-derived keys (not including base keys themselves)
    val siblingKeys = buildSet {
        for (key in baseKeys) {
            val contentId = extractContentIdFromWatchedKey(key) ?: continue
            val siblings = siblingMap[contentId] ?: continue
            siblings.forEach { siblingId ->
                if (siblingId != contentId && !siblingId.startsWith(AMBIGUOUS_MARKER)) {
                    val siblingKey = rebuildWatchedKeyWithSiblingId(key, siblingId)
                    if (siblingKey != null) add(siblingKey)
                }
            }
        }
    }

    if (siblingKeys != WatchedRepository.currentExpandedSiblingKeys()) {
        log.i { "Sibling expansion: ${baseKeys.size} base keys -> +${siblingKeys.size} sibling keys" }
        WatchedRepository.setExpandedFullyWatchedSeriesKeys(siblingKeys)
    }
}

private fun getActiveProviderSiblingMap(): Map<String, Set<String>> {
    val source = TrackingSettingsRepository.uiState.value.watchProgressSource
    val effectiveSource = effectiveWatchProgressSource(
        requestedSource = source,
        isProviderAuthenticated = { providerId ->
            com.nuvio.app.features.tracking.TrackingProviderRegistry.isAuthenticated(providerId)
        },
    )
    return effectiveSource.providerId?.let {
        com.nuvio.app.features.tracking.TrackingProviderRegistry.progressProvider(it)?.showIdSiblings()
    }.orEmpty()
}

private fun extractContentIdFromWatchedKey(key: String): String? {
    // Format: "type:contentId:season:episode"
    // Split from the end to handle contentIds with colons (like "tmdb:123")
    val parts = key.split(':')
    if (parts.size < 4) return null
    // Last two parts are season and episode (-1:-1)
    // First part is type, everything in between is contentId
    val type = parts.first()
    val season = parts[parts.size - 2]
    val episode = parts.last()
    if (season.toIntOrNull() == null || episode.toIntOrNull() == null) return null
    val contentId = parts.subList(1, parts.size - 2).joinToString(":")
    return contentId.takeIf { it.isNotBlank() }
}

private fun rebuildWatchedKeyWithSiblingId(originalKey: String, siblingId: String): String? {
    val parts = originalKey.split(':')
    if (parts.size < 4) return null
    val type = parts.first()
    return watchedItemKey(type = type, id = siblingId)
}
