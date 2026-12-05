package com.nuvio.app.features.watched

/**
 * Pending Nuvio Sync deletes ("tombstones"), keyed by [watchedItemKey]. A tombstone is a
 * [WatchedItem] reduced to its identity whose [WatchedItem.markedAtEpochMs] holds the local
 * deletion time. It lives until the server delete succeeds, the item is marked again, or this
 * bound drops it.
 *
 * The bound keeps the persisted payload small and stops a delete the server keeps rejecting from
 * being retried forever: a tombstone is retried on every sync cycle for 30 days, and at most the
 * 2,000 newest are kept, which still covers unmarking a very long series in one offline action
 * (roughly 200 KB at worst). A dropped tombstone only means the old behavior for that item: the
 * next pull may bring it back.
 */
internal const val WatchedPendingDeleteMaxCount = 2_000
internal const val WatchedPendingDeleteMaxAgeMs = 30L * 24L * 60L * 60L * 1_000L

internal fun boundPendingWatchedDeletes(
    pendingDeletes: Map<String, WatchedItem>,
    nowEpochMs: Long,
): Map<String, WatchedItem> {
    val fresh = pendingDeletes.filterValues { tombstone ->
        nowEpochMs - tombstone.markedAtEpochMs <= WatchedPendingDeleteMaxAgeMs
    }
    if (fresh.size <= WatchedPendingDeleteMaxCount) return fresh
    return fresh.entries
        .sortedByDescending { (_, tombstone) -> tombstone.markedAtEpochMs }
        .take(WatchedPendingDeleteMaxCount)
        .associate { (key, tombstone) -> key to tombstone }
}

/**
 * Tombstones for [items]. The deletion time is never older than the deleted mark itself, so a
 * device clock that runs behind cannot make the deleted item look newer than its own delete.
 */
internal fun pendingWatchedDeletesFor(
    items: Collection<WatchedItem>,
    nowEpochMs: Long,
): Map<String, WatchedItem> = items.associate { item ->
    watchedItemKey(item.type, item.id, item.season, item.episode) to WatchedItem(
        id = item.id,
        type = item.type,
        name = "",
        season = item.season,
        episode = item.episode,
        markedAtEpochMs = maxOf(nowEpochMs, normalizeWatchedMarkedAtEpochMs(item.markedAtEpochMs)),
    )
}

/** A remote item is hidden by a pending delete unless it was marked after that delete. */
internal fun isRemoteWatchedPendingDeletion(
    remoteMarkedAtEpochMs: Long,
    pendingDelete: WatchedItem?,
): Boolean = pendingDelete != null &&
    normalizeWatchedMarkedAtEpochMs(remoteMarkedAtEpochMs) <= pendingDelete.markedAtEpochMs

internal data class PendingWatchedDeleteFilter(
    val serverItems: List<WatchedItem>,
    /** Pending deletes that lost against a newer remote mark and must be dropped. */
    val supersededKeys: Set<String>,
)

internal fun filterServerWatchedPendingDeletion(
    serverItems: Collection<WatchedItem>,
    pendingDeletes: Map<String, WatchedItem>,
): PendingWatchedDeleteFilter {
    val supersededKeys = mutableSetOf<String>()
    val visibleItems = serverItems.filter { item ->
        val key = watchedItemKey(item.type, item.id, item.season, item.episode)
        val pendingDelete = pendingDeletes[key] ?: return@filter true
        if (isRemoteWatchedPendingDeletion(item.markedAtEpochMs, pendingDelete)) {
            false
        } else {
            supersededKeys += key
            true
        }
    }
    return PendingWatchedDeleteFilter(
        serverItems = visibleItems,
        supersededKeys = supersededKeys,
    )
}

/**
 * Pending deletes left after [markedItems] were marked locally. The server deletes by content id,
 * season and episode only, so a new mark cancels a pending delete of any type alias.
 */
internal fun cancelPendingWatchedDeletes(
    pendingDeletes: Map<String, WatchedItem>,
    markedItems: Collection<WatchedItem>,
): Map<String, WatchedItem> {
    if (pendingDeletes.isEmpty()) return pendingDeletes
    val markedIdentities = markedItems.mapTo(mutableSetOf()) { item ->
        Triple(item.id, item.season, item.episode)
    }
    return pendingDeletes.filterValues { tombstone ->
        Triple(tombstone.id, tombstone.season, tombstone.episode) !in markedIdentities
    }
}

/** Pending deletes left after the server confirmed [deleted]; an item deleted again since then stays. */
internal fun acknowledgePendingWatchedDeletes(
    pendingDeletes: Map<String, WatchedItem>,
    deleted: Map<String, WatchedItem>,
): Map<String, WatchedItem> = pendingDeletes.filterNot { (key, tombstone) ->
    deleted[key]?.markedAtEpochMs == tombstone.markedAtEpochMs
}
