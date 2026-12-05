package com.nuvio.app.features.watchprogress

import com.nuvio.app.features.watching.sync.ProgressSyncRecord
import kotlinx.coroutines.CancellationException

/**
 * Pending deletes ("tombstones") map a progress key to the local deletion time. A tombstone lives
 * until the server delete succeeds, a newer write for the key appears, or this bound drops it.
 *
 * The bound keeps the persisted payload small and stops a delete the server keeps rejecting from
 * being retried forever: a tombstone is retried on every sync cycle for 30 days, and at most the
 * 2,000 newest are kept, which still covers clearing a very long series in one offline action (a
 * key plus a timestamp each, so roughly 100 KB at worst). A dropped tombstone only means the old
 * behavior for that key: the next pull may bring the row back.
 */
internal const val WatchProgressPendingDeleteMaxCount = 2_000
internal const val WatchProgressPendingDeleteMaxAgeMs = 30L * 24L * 60L * 60L * 1_000L

internal fun boundPendingProgressDeletes(
    pendingDeletes: Map<String, Long>,
    nowEpochMs: Long,
): Map<String, Long> {
    val fresh = pendingDeletes.filterValues { deletedAtEpochMs ->
        nowEpochMs - deletedAtEpochMs <= WatchProgressPendingDeleteMaxAgeMs
    }
    if (fresh.size <= WatchProgressPendingDeleteMaxCount) return fresh
    return fresh.entries
        .sortedByDescending { (_, deletedAtEpochMs) -> deletedAtEpochMs }
        .take(WatchProgressPendingDeleteMaxCount)
        .associate { (key, deletedAtEpochMs) -> key to deletedAtEpochMs }
}

/**
 * Deletion time recorded for [entries]. It is never older than the deleted version itself, so a
 * device clock that runs behind cannot make the deleted row look newer than its own delete.
 */
internal fun pendingProgressDeletesFor(
    entries: Collection<WatchProgressEntry>,
    nowEpochMs: Long,
): Map<String, Long> = entries.associate { entry ->
    entry.resolvedProgressKey() to maxOf(nowEpochMs, entry.lastUpdatedEpochMs)
}

/** A remote row is hidden by a pending delete unless it was written after that delete. */
internal fun isRemoteProgressPendingDeletion(
    remoteLastWatchedEpochMs: Long,
    pendingDeleteAtEpochMs: Long?,
): Boolean = pendingDeleteAtEpochMs != null && remoteLastWatchedEpochMs <= pendingDeleteAtEpochMs

internal data class PendingProgressDeleteFilter(
    val serverEntries: List<ProgressSyncRecord>,
    /** Pending deletes that lost against a newer remote write and must be dropped. */
    val supersededKeys: Set<String>,
)

internal fun filterServerProgressPendingDeletion(
    serverEntries: Collection<ProgressSyncRecord>,
    pendingDeletes: Map<String, Long>,
): PendingProgressDeleteFilter {
    val supersededKeys = mutableSetOf<String>()
    val visibleEntries = serverEntries.filter { record ->
        val key = record.resolvedProgressKey()
        val deletedAtEpochMs = pendingDeletes[key] ?: return@filter true
        if (isRemoteProgressPendingDeletion(record.lastWatched, deletedAtEpochMs)) {
            false
        } else {
            supersededKeys += key
            true
        }
    }
    return PendingProgressDeleteFilter(
        serverEntries = visibleEntries,
        supersededKeys = supersededKeys,
    )
}

/** Only rows that still exist locally are pushed; a dirty key without an entry yields nothing. */
internal fun dirtyProgressEntriesToPush(
    localEntries: Collection<WatchProgressEntry>,
    dirtyKeys: Set<String>,
): List<WatchProgressEntry> = localEntries.filter { entry -> entry.resolvedProgressKey() in dirtyKeys }

/** Pending deletes left after the server confirmed [deleted]; a key deleted again since then stays. */
internal fun acknowledgePendingProgressDeletes(
    pendingDeletes: Map<String, Long>,
    deleted: Map<String, Long>,
): Map<String, Long> = pendingDeletes.filterNot { (key, deletedAtEpochMs) -> deleted[key] == deletedAtEpochMs }

/** The sync adapter deletes by progress key only, so a key is enough to rebuild its argument. */
internal fun pendingDeleteEntry(progressKey: String): WatchProgressEntry =
    WatchProgressEntry(
        contentType = "",
        parentMetaId = "",
        parentMetaType = "",
        videoId = "",
        title = "",
        lastPositionMs = 0L,
        durationMs = 0L,
        lastUpdatedEpochMs = 0L,
        progressKey = progressKey,
    )

/**
 * One retry pass: a single push of the dirty rows, then a single delete of the pending deletes.
 * Pending deletes are read after the push so a row deleted while it was being pushed is included.
 * Failures are reported and left for the next sync cycle; nothing is retried here.
 */
internal suspend fun flushPendingProgressSync(
    dirtyEntries: () -> List<WatchProgressEntry>,
    pendingDeletes: () -> Map<String, Long>,
    push: suspend (List<WatchProgressEntry>) -> Unit,
    delete: suspend (Map<String, Long>) -> Unit,
    onFailure: (Throwable) -> Unit,
) {
    val entries = dirtyEntries()
    if (entries.isNotEmpty()) {
        try {
            push(entries)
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
