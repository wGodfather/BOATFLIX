package com.nuvio.app.features.watched

import com.nuvio.app.features.tracking.WatchProgressSource
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

internal data class WatchedBadgeScope(
    val profileId: Int,
    val source: WatchProgressSource,
)

/** Everything the "all episodes watched" badge of one series depends on, except its episode list. */
internal data class WatchedBadgeInputs(
    val todayIsoDate: String,
    val watchedKeys: Set<String>,
    val completedVideoIds: Set<String>,
)

/**
 * Remembers what the badge of each series was last worked out from. Finding it out loads the metadata
 * of the series, so only series whose marks changed are loaded again, and all of them once a day
 * because a new episode takes the badge away. A series that cannot be loaded is tried once more, then
 * every [failureRetryMs].
 */
internal class WatchedBadgeResolutionMemo(
    private val failureRetryMs: Long = 30L * 60L * 1_000L,
) {
    private class Entry(
        val inputs: WatchedBadgeInputs,
        val resolvedContentId: String?,
        val isFullyWatched: Boolean,
        val failures: Int = 0,
        val failedAtEpochMs: Long = 0L,
    )

    private val lock = SynchronizedObject()
    private var scope: WatchedBadgeScope? = null
    private val entries = HashMap<String, Entry>()

    /** The series to load now. [fullyWatchedContentIds] are the ones that carry the badge at present. */
    fun pending(
        scope: WatchedBadgeScope,
        inputsBySeries: Map<String, WatchedBadgeInputs>,
        fullyWatchedContentIds: Set<String>,
        nowEpochMs: Long,
    ): Set<String> = synchronized(lock) {
        if (this.scope != scope) {
            this.scope = scope
            entries.clear()
        }
        inputsBySeries.filter { (contentId, inputs) ->
            val entry = entries[contentId]
            when {
                entry == null || entry.inputs != inputs -> true
                entry.resolvedContentId == null ->
                    entry.failures < 2 || nowEpochMs - entry.failedAtEpochMs !in 0L until failureRetryMs
                else -> (entry.resolvedContentId in fullyWatchedContentIds) != entry.isFullyWatched
            }
        }.keys
    }

    fun recordResolved(
        scope: WatchedBadgeScope,
        contentId: String,
        inputs: WatchedBadgeInputs,
        resolvedContentId: String,
        isFullyWatched: Boolean,
    ) = synchronized(lock) {
        if (this.scope != scope) return@synchronized
        entries[contentId] = Entry(
            inputs = inputs,
            resolvedContentId = resolvedContentId,
            isFullyWatched = isFullyWatched,
        )
    }

    fun recordFailed(
        scope: WatchedBadgeScope,
        contentId: String,
        inputs: WatchedBadgeInputs,
        nowEpochMs: Long,
    ) = synchronized(lock) {
        if (this.scope != scope) return@synchronized
        val previousFailures = entries[contentId]
            ?.takeIf { entry -> entry.inputs == inputs && entry.resolvedContentId == null }
            ?.failures
            ?: 0
        entries[contentId] = Entry(
            inputs = inputs,
            resolvedContentId = null,
            isFullyWatched = false,
            failures = previousFailures + 1,
            failedAtEpochMs = nowEpochMs,
        )
    }

    /** Whether every one of [contentIds] has a result. */
    fun isComplete(contentIds: Collection<String>): Boolean = synchronized(lock) {
        contentIds.all { contentId -> entries[contentId]?.resolvedContentId != null }
    }
}
