package com.nuvio.app.features.watched

import com.nuvio.app.features.tracking.TrackingProviderId
import kotlinx.coroutines.CancellationException

/**
 * Most unsent Nuvio Sync marks pushed by one flush. Dirty keys only exist for marks that are still
 * stored locally, so the set itself is bounded by the local history; this cap only keeps a single
 * request small (it matches the pull page size). The newest marks go first, the rest wait for the
 * next flush.
 */
internal const val WatchedDirtyPushMaxCount = 900

/** Only marks that still exist locally are pushed; a dirty key without an item yields nothing. */
internal fun dirtyWatchedItemsToPush(
    localItems: Map<String, WatchedItem>,
    dirtyKeys: Set<String>,
    maxCount: Int = WatchedDirtyPushMaxCount,
): List<WatchedItem> = dirtyKeys
    .mapNotNull(localItems::get)
    .sortedByDescending { item -> normalizeWatchedMarkedAtEpochMs(item.markedAtEpochMs) }
    .take(maxCount.coerceAtLeast(0))

/**
 * Local marks a confirmed server delete of [deleted] tombstones may also have removed: an item
 * marked again (at or after the deletion time) while the delete was in flight. The server deletes
 * by content id, season and episode only, so a mark of any type alias counts. These keys must be
 * pushed again. An older alias entry that predates the delete is not one of them: it was meant to
 * go with it.
 */
internal fun watchedKeysToRepushAfterDelete(
    currentItems: Map<String, WatchedItem>,
    deleted: Collection<WatchedItem>,
): Set<String> {
    if (currentItems.isEmpty() || deleted.isEmpty()) return emptySet()
    val deletedAtByIdentity = mutableMapOf<Triple<String, Int?, Int?>, Long>()
    deleted.forEach { tombstone ->
        val identity = Triple(tombstone.id, tombstone.season, tombstone.episode)
        val deletedAt = normalizeWatchedMarkedAtEpochMs(tombstone.markedAtEpochMs)
        deletedAtByIdentity[identity] = minOf(deletedAt, deletedAtByIdentity[identity] ?: deletedAt)
    }
    return currentItems
        .filterValues { item ->
            val deletedAt = deletedAtByIdentity[Triple(item.id, item.season, item.episode)]
            deletedAt != null && normalizeWatchedMarkedAtEpochMs(item.markedAtEpochMs) >= deletedAt
        }
        .keys
}

/**
 * One retry pass: a single push of the unsent marks, then a single delete of the pending deletes.
 * Pending deletes are read after the push so an item unmarked while it was being pushed is
 * included. Failures are reported and left for the next sync cycle; nothing is retried here.
 */
internal suspend fun flushPendingWatchedSync(
    dirtyItems: () -> List<WatchedItem>,
    pendingDeletes: () -> Map<String, WatchedItem>,
    push: suspend (List<WatchedItem>) -> Unit,
    delete: suspend (Map<String, WatchedItem>) -> Unit,
    onFailure: (Throwable) -> Unit,
) {
    val items = dirtyItems()
    if (items.isNotEmpty()) {
        try {
            push(items)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            onFailure(error)
        }
    }
    val deletes = pendingDeletes()
    if (deletes.isNotEmpty()) {
        try {
            delete(deletes)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            onFailure(error)
        }
    }
}

/**
 * Tracker tombstones (Trakt, Simkl, MDBList as the watched source). Unlike the Nuvio Sync ones they
 * keep everything the tracker needs to resolve the item again (ids, title, year, video id), because
 * a tracker delete is matched by those fields, not by a stable key. Only the poster is dropped. The
 * deletion time is never older than the deleted mark itself. They share the Nuvio bound
 * ([boundPendingWatchedDeletes]: 30 days, 2,000 newest per tracker).
 */
internal fun pendingProviderWatchedDeletesFor(
    items: Collection<WatchedItem>,
    nowEpochMs: Long,
): Map<String, WatchedItem> = items.associate { item ->
    watchedItemKey(item.type, item.id, item.season, item.episode) to item.copy(
        poster = null,
        markedAtEpochMs = maxOf(nowEpochMs, normalizeWatchedMarkedAtEpochMs(item.markedAtEpochMs)),
    )
}

/**
 * Tracker extra watched keys (alias keys) without the keys of items whose delete is still pending,
 * so a pulled alias key cannot show a tombstoned item as watched again. Only aliases that share the
 * tombstone's content id are known here; aliases under another id (imdb vs tmdb) still pass.
 */
internal fun extraWatchedKeysWithoutPendingDeletes(
    extraKeys: Set<String>,
    pendingDeletes: Map<String, WatchedItem>,
): Set<String> {
    if (extraKeys.isEmpty() || pendingDeletes.isEmpty()) return extraKeys
    val deletedKeys = pendingDeletes.values.flatMapTo(mutableSetOf()) { tombstone ->
        watchedItemKeys(
            type = tombstone.type,
            id = tombstone.id,
            season = tombstone.season,
            episode = tombstone.episode,
        )
    }
    return extraKeys - deletedKeys
}

/**
 * Most tracker tombstones retried by one flush. A tracker delete can cost a lookup per item (Trakt
 * resolves tmdb ids to imdb, Simkl and MDBList resolve their own ids), so a flush sends the newest
 * ones and leaves the rest for the next sync cycle.
 */
internal const val WatchedProviderDeleteFlushMaxCount = 200

/** The tombstones one tracker flush retries: the newest [maxCount] deletes. */
internal fun providerWatchedDeletesToFlush(
    pendingDeletes: Map<String, WatchedItem>,
    maxCount: Int = WatchedProviderDeleteFlushMaxCount,
): Map<String, WatchedItem> {
    if (pendingDeletes.size <= maxCount) return pendingDeletes
    return pendingDeletes.entries
        .sortedByDescending { (_, tombstone) -> tombstone.markedAtEpochMs }
        .take(maxCount.coerceAtLeast(0))
        .associate { (key, tombstone) -> key to tombstone }
}

/** [pendingDeletes] with [providerId]'s tombstones replaced; a tracker without any is dropped. */
internal fun withProviderPendingDeletes(
    pendingDeletes: Map<TrackingProviderId, Map<String, WatchedItem>>,
    providerId: TrackingProviderId,
    tombstones: Map<String, WatchedItem>,
): Map<TrackingProviderId, Map<String, WatchedItem>> =
    if (tombstones.isEmpty()) pendingDeletes - providerId else pendingDeletes + (providerId to tombstones)

/** A new local mark on [providerId] supersedes that tracker's unconfirmed delete of the same item. */
internal fun cancelPendingProviderWatchedDeletes(
    pendingDeletes: Map<TrackingProviderId, Map<String, WatchedItem>>,
    providerId: TrackingProviderId,
    markedItems: Collection<WatchedItem>,
): Map<TrackingProviderId, Map<String, WatchedItem>> {
    val tombstones = pendingDeletes[providerId] ?: return pendingDeletes
    return withProviderPendingDeletes(
        pendingDeletes = pendingDeletes,
        providerId = providerId,
        tombstones = cancelPendingWatchedDeletes(pendingDeletes = tombstones, markedItems = markedItems),
    )
}

/** Restores stored tracker tombstones: bounded, and a stored item always wins over its tombstone. */
internal fun restorePendingProviderWatchedDeletes(
    stored: Map<TrackingProviderId, Collection<WatchedItem>>,
    storedItemKeys: Map<TrackingProviderId, Set<String>>,
    nowEpochMs: Long,
): Map<TrackingProviderId, Map<String, WatchedItem>> = stored
    .mapValues { (providerId, tombstones) ->
        val itemKeys = storedItemKeys[providerId].orEmpty()
        boundPendingWatchedDeletes(
            pendingDeletes = tombstones
                .associateBy { watchedItemKey(it.type, it.id, it.season, it.episode) }
                .filterKeys { key -> key !in itemKeys },
            nowEpochMs = nowEpochMs,
        )
    }
    .filterValues { tombstones -> tombstones.isNotEmpty() }
