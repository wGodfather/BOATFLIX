package com.nuvio.app.features.watchprogress

import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.core.ui.TvMode
import com.nuvio.app.features.home.buildHomeNextUpSeedCandidates
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.watched.WatchedItem
import com.nuvio.app.features.watched.WatchedRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.v151_dat_removed_from_continue_watching
import nuvio.composeapp.generated.resources.v151_dat_undo
import org.jetbrains.compose.resources.getString

private const val REMOVAL_UNDO_OFFER_MS = 7_000L

/** What a removal from Continue watching changed, so that it can be taken back. */
internal data class ContinueWatchingRemoval(
    val profileId: Int,
    val removedRows: List<WatchProgressEntry>,
    val dismissedKeys: Set<String>,
) {
    val isEmpty: Boolean
        get() = removedRows.isEmpty() && dismissedKeys.isEmpty()
}

/** Removes a card and offers to put it back. Not on TV, where the remote could not reach the offer in time. */
internal fun removeFromContinueWatchingWithUndo(item: ContinueWatchingItem, scope: CoroutineScope) {
    val removal = removeFromContinueWatching(item)
    if (removal.isEmpty || TvMode.isTv) return
    scope.launch {
        NuvioToastController.show(
            message = getString(Res.string.v151_dat_removed_from_continue_watching),
            durationMillis = REMOVAL_UNDO_OFFER_MS,
            actionLabel = getString(Res.string.v151_dat_undo),
            onAction = { undoContinueWatchingRemoval(removal) },
        )
    }
}

/**
 * Removes a card. The watched marks of a series stay, and without a dismissal they would bring the
 * same episode straight back as "Up next"; playing the series again clears the dismissal.
 */
internal fun removeFromContinueWatching(item: ContinueWatchingItem): ContinueWatchingRemoval {
    ContinueWatchingPreferencesRepository.ensureLoaded()
    val dismissedBefore = ContinueWatchingPreferencesRepository.uiState.value.dismissedNextUpKeys
    val profileId = ProfileRepository.activeProfileId
    val removedRows: List<WatchProgressEntry>
    val keys: Set<String>
    if (item.isNextUp) {
        removedRows = emptyList()
        keys = setOf(
            nextUpDismissKey(item.parentMetaId, item.nextUpSeedSeasonNumber, item.nextUpSeedEpisodeNumber),
        )
    } else {
        // The removal can change the seed: a tracker's history rows come back with its next refresh,
        // the finished rows of this device do not.
        val before = currentNextUpDismissKeys(item.parentMetaId)
        removedRows = WatchProgressRepository.removeProgress(contentId = item.parentMetaId)
        keys = before + currentNextUpDismissKeys(item.parentMetaId)
    }
    keys.forEach(ContinueWatchingPreferencesRepository::addDismissedNextUpKey)
    return ContinueWatchingRemoval(
        profileId = profileId,
        removedRows = removedRows,
        dismissedKeys = keys - dismissedBefore,
    )
}

internal fun undoContinueWatchingRemoval(removal: ContinueWatchingRemoval) {
    if (ProfileRepository.activeProfileId != removal.profileId) return
    ContinueWatchingPreferencesRepository.removeDismissedNextUpKeys(removal.dismissedKeys)
    WatchProgressRepository.restoreRemovedProgress(
        profileId = removal.profileId,
        entries = removal.removedRows,
    )
}

private fun currentNextUpDismissKeys(contentId: String): Set<String> {
    WatchedRepository.ensureLoaded()
    WatchProgressRepository.ensureLoaded()
    return nextUpDismissKeysForContent(
        contentId = contentId,
        progressEntries = WatchProgressRepository.uiState.value.entries,
        watchedItems = WatchedRepository.uiState.value.items,
        providerOwnsCompletedHistory = WatchProgressRepository.activeProviderOwnsCompletedHistoryProjection(),
        preferFurthestEpisode = ContinueWatchingPreferencesRepository.uiState.value.upNextFromFurthestEpisode,
        nowEpochMs = WatchProgressClock.nowEpochMs(),
        shouldUseProgressSeed = WatchProgressRepository::shouldUseAsNextUpSeed,
    )
}

/** The keys that hide the "Up next" card Home would show for [contentId]; empty when it would show none. */
internal fun nextUpDismissKeysForContent(
    contentId: String,
    progressEntries: List<WatchProgressEntry>,
    watchedItems: List<WatchedItem>,
    providerOwnsCompletedHistory: Boolean,
    preferFurthestEpisode: Boolean,
    nowEpochMs: Long,
    shouldUseProgressSeed: (WatchProgressEntry, Long) -> Boolean = { entry, _ ->
        entry.shouldUseAsCompletedSeedForContinueWatching()
    },
): Set<String> = buildHomeNextUpSeedCandidates(
    progressEntries = progressEntries.filter { entry -> entry.parentMetaId == contentId },
    watchedItems = watchedItems.filter { item -> item.id == contentId },
    providerOwnsCompletedHistory = providerOwnsCompletedHistory,
    preferFurthestEpisode = preferFurthestEpisode,
    nowEpochMs = nowEpochMs,
    shouldUseProgressSeed = shouldUseProgressSeed,
).mapTo(linkedSetOf()) { seed ->
    nextUpDismissKey(seed.content.id, seed.seasonNumber, seed.episodeNumber)
}

/**
 * Rows to put back after a removal with a tracker as the source: the rows stored on this device, and
 * the tracker's positions as local rows. The tracker has already been told to delete those, so only
 * this device can bring them back. Where both exist, the tracker row was the newer one.
 */
internal fun restorableProviderRemoval(
    storedRows: List<WatchProgressEntry>,
    shownRows: List<WatchProgressEntry>,
): List<WatchProgressEntry> {
    val storedKeys = storedRows.mapTo(HashSet()) { row -> row.resolvedProgressKey() }
    val trackerRows = shownRows
        .filter { row ->
            row.resolvedProgressKey() !in storedKeys && row.shouldTreatAsInProgressForContinueWatching()
        }
        .map { row -> row.copy(progressKey = null, source = WatchProgressSourceLocal) }
    val coveredEpisodes = trackerRows.mapTo(HashSet()) { row -> row.seasonNumber to row.episodeNumber }
    return storedRows.filterNot { row -> (row.seasonNumber to row.episodeNumber) in coveredEpisodes } + trackerRows
}
