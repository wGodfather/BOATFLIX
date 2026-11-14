package com.nuvio.app.features.downloads

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

/** One platform downloader attempt for one download. Identity only. */
internal class DownloadAttempt(val downloadId: String)

/**
 * Tracks the single live downloader attempt per download id.
 *
 * Cancelling an attempt does not end it: a torrent transfer keeps running until its blocking read
 * returns and its finally block has dropped the TorrServer lease, and its callbacks then arrive on
 * IO threads, possibly after the user has already resumed. The registry fences those late
 * callbacks out of the item state and holds the next attempt back until the previous one has
 * finished, so two attempts never append to the same partial file or overlap their torrent leases.
 */
internal class DownloadAttemptRegistry {
    private class Entry(val attempt: DownloadAttempt) {
        var handle: DownloadsTaskHandle? = null
        var detached = false
    }

    class Completion(
        /** False for an attempt that was detached (paused, cancelled, replaced) before it finished. */
        val wasCurrent: Boolean,
        /** A download that waited for this attempt to finish and should start now. */
        val next: DownloadItem?,
        /** The download was removed while this attempt was still running; its files must be removed now. */
        val removed: DownloadItem? = null,
    )

    private val lock = SynchronizedObject()
    private val live = mutableMapOf<String, Entry>()
    private val queued = mutableMapOf<String, DownloadItem>()
    private val removed = mutableMapOf<String, DownloadItem>()

    /** The attempt that may start now, or null when [item] was queued behind an attempt still unwinding. */
    fun reserve(item: DownloadItem): DownloadAttempt? = synchronized(lock) {
        if (live.containsKey(item.id)) {
            queued[item.id] = item
            return@synchronized null
        }
        DownloadAttempt(item.id).also { live[item.id] = Entry(it) }
    }

    /**
     * Records the handle once the platform downloader returned it. True when the attempt was
     * detached (or already finished) in the meantime and the handle must be cancelled right away.
     */
    fun register(attempt: DownloadAttempt, handle: DownloadsTaskHandle): Boolean = synchronized(lock) {
        val entry = live[attempt.downloadId]?.takeIf { it.attempt === attempt } ?: return@synchronized true
        entry.handle = handle
        entry.detached
    }

    fun isCurrent(attempt: DownloadAttempt): Boolean = synchronized(lock) {
        live[attempt.downloadId]?.let { it.attempt === attempt && !it.detached } == true
    }

    /**
     * Detaches the current attempt of a download and forgets any queued start. The returned handle
     * must be cancelled by the caller; the attempt stays live until it reports [finish].
     */
    fun detach(downloadId: String): DownloadsTaskHandle? = synchronized(lock) {
        queued.remove(downloadId)
        val entry = live[downloadId] ?: return@synchronized null
        if (entry.detached) return@synchronized null
        entry.detached = true
        entry.handle
    }

    /**
     * Detaches the attempt of a download that is being removed (cancel, replace). A running or
     * unwinding attempt still holds its partial file open, so its terminal [finish] returns [item]
     * as [Completion.removed] and the caller removes the files again once the transfer has stopped.
     */
    fun remove(item: DownloadItem): DownloadsTaskHandle? = synchronized(lock) {
        queued.remove(item.id)
        val entry = live[item.id] ?: return@synchronized null
        removed[item.id] = item
        if (entry.detached) return@synchronized null
        entry.detached = true
        entry.handle
    }

    fun detachAll(): List<DownloadsTaskHandle> = synchronized(lock) {
        queued.clear()
        live.values.filterNot { it.detached }.onEach { it.detached = true }.mapNotNull { it.handle }
    }

    /** Terminal callback (success, failure, pause) of [attempt]. */
    fun finish(attempt: DownloadAttempt): Completion = synchronized(lock) {
        val entry = live[attempt.downloadId]?.takeIf { it.attempt === attempt }
            ?: return@synchronized Completion(wasCurrent = false, next = null)
        live.remove(attempt.downloadId)
        Completion(
            wasCurrent = !entry.detached,
            next = queued.remove(attempt.downloadId),
            removed = removed.remove(attempt.downloadId),
        )
    }

    /** True while any attempt of [downloadId] runs or unwinds. */
    fun isLive(downloadId: String): Boolean = synchronized(lock) { live.containsKey(downloadId) }

    /** Ids whose current attempt is running (an attempt that is only unwinding does not count). */
    fun currentIds(): Set<String> = synchronized(lock) {
        live.filterValues { !it.detached }.keys.toSet()
    }
}

/** A paused or resumed download measures its speed again; a stale pre-pause rate would read as 0 B/s. */
internal fun DownloadItem.withoutSpeedSample(): DownloadItem =
    if (downloadSpeedBytesPerSecond == null && speedUpdatedAtEpochMs == null) this
    else copy(downloadSpeedBytesPerSecond = null, speedUpdatedAtEpochMs = null)
