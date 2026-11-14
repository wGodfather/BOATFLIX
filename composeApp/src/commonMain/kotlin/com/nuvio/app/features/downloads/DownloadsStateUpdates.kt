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
    )

internal fun shouldPersistDownloads(progressOnly: Boolean, nowEpochMs: Long, lastPersistAtEpochMs: Long): Boolean =
    !progressOnly ||
        nowEpochMs < lastPersistAtEpochMs ||
        nowEpochMs - lastPersistAtEpochMs >= DownloadProgressPersistIntervalMs

/** Pause before automatic retry [attempt] + 1: 2 s, then 4 s. */
internal fun downloadRetryDelayMs(attempt: Int): Long = 2_000L shl (attempt - 1).coerceIn(0, 4)
