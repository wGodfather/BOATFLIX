package com.nuvio.app.features.downloads

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.flow.MutableStateFlow

/** Pure progress (bytes, speed, waiting) is written to disk at most this often; state changes at once. */
internal const val DownloadProgressPersistIntervalMs = 1_000L

/**
 * The single write path for the downloads list. Downloader callbacks arrive on several IO threads;
 * each update reads, changes and writes the list under one lock, so a progress update of one
 * download can never overwrite another download's state change made at the same moment.
 */
internal class SerializedDownloadsState(private val state: MutableStateFlow<DownloadsUiState>) {
    private val lock = SynchronizedObject()

    fun set(items: List<DownloadItem>) {
        synchronized(lock) { state.value = DownloadsUiState(items = items) }
    }

    fun update(transform: (List<DownloadItem>) -> List<DownloadItem>): List<DownloadItem> = synchronized(lock) {
        transform(state.value.items).also { state.value = DownloadsUiState(items = it) }
    }

    /** Changes one item; (before, after), or null when no item has [downloadId]. */
    fun mutate(downloadId: String, transform: (DownloadItem) -> DownloadItem): Pair<DownloadItem, DownloadItem>? =
        synchronized(lock) {
            val items = state.value.items
            val index = items.indexOfFirst { it.id == downloadId }
            if (index < 0) return@synchronized null
            val before = items[index]
            val after = transform(before)
            if (after != before) {
                state.value = DownloadsUiState(items = items.toMutableList().also { it[index] = after })
            }
            before to after
        }
}

/** True when only transfer progress changed: the UI shows it at once, the disk copy may lag a second. */
internal fun isProgressOnlyDownloadChange(before: DownloadItem, after: DownloadItem): Boolean =
    after == before.copy(
        downloadedBytes = after.downloadedBytes,
        totalBytes = after.totalBytes,
        updatedAtEpochMs = after.updatedAtEpochMs,
        downloadSpeedBytesPerSecond = after.downloadSpeedBytesPerSecond,
        speedUpdatedAtEpochMs = after.speedUpdatedAtEpochMs,
        waitingForPlayback = after.waitingForPlayback,
        waitingForInternet = after.waitingForInternet,
    )

internal fun shouldPersistDownloads(progressOnly: Boolean, nowEpochMs: Long, lastPersistAtEpochMs: Long): Boolean =
    !progressOnly ||
        nowEpochMs < lastPersistAtEpochMs ||
        nowEpochMs - lastPersistAtEpochMs >= DownloadProgressPersistIntervalMs

/** Failed attempts in a row without new bytes after which a download is marked failed. */
internal const val MaxDownloadFailuresWithoutProgress = 3

/** Automatic retry state of one download, carried from one attempt to the next. */
internal data class DownloadRetryBudget(
    /** Failed attempts in a row that reached no byte beyond [bestBytes]. */
    val failuresWithoutProgress: Int = 0,
    /** The most bytes any earlier attempt reported. */
    val bestBytes: Long = 0L,
    /** Waits for the internet since the last progress. */
    val outages: Int = 0,
)

/**
 * The budget for the next automatic attempt after one that failed having reported [startBytes]
 * first and [reachedBytes] at most, or null when the download is to be marked failed. An attempt
 * that got past every earlier one does not count against the limit; only bytes beyond [bestBytes]
 * count, so a source that restarts from zero each time cannot retry forever.
 */
internal fun nextDownloadRetryBudget(
    budget: DownloadRetryBudget,
    startBytes: Long,
    reachedBytes: Long,
): DownloadRetryBudget? {
    val madeProgress = reachedBytes > maxOf(startBytes, budget.bestBytes)
    val failures = if (madeProgress) 0 else budget.failuresWithoutProgress + 1
    if (failures >= MaxDownloadFailuresWithoutProgress) return null
    return DownloadRetryBudget(
        failuresWithoutProgress = failures,
        bestBytes = maxOf(budget.bestBytes, reachedBytes),
        outages = if (madeProgress) 0 else budget.outages,
    )
}

/** Pause before the next automatic attempt: 5 s after progress, then 10 s, 20 s, ..., at most 60 s. */
internal fun downloadRetryDelayMs(failuresWithoutProgress: Int): Long =
    minOf(5_000L shl failuresWithoutProgress.coerceIn(0, 4), 60_000L)

/** The first and the highest byte count one attempt reported. Downloader callbacks run on IO threads. */
internal class DownloadAttemptBytes {
    private val lock = SynchronizedObject()
    private var first: Long? = null
    private var highest = 0L

    fun record(bytes: Long) {
        synchronized(lock) {
            if (first == null) first = bytes
            highest = maxOf(highest, bytes)
        }
    }

    /** (first, highest); (0, 0) when nothing was reported. */
    fun startAndReached(): Pair<Long, Long> = synchronized(lock) {
        val start = first ?: 0L
        start to maxOf(start, highest)
    }
}
