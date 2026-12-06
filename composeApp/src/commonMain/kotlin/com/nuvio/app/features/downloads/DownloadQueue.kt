package com.nuvio.app.features.downloads

/** Downloads that run at once unless the user chose another number. */
internal const val DefaultMaxConcurrentDownloads = 2

/** The numbers the user can choose from. */
internal val MaxConcurrentDownloadsRange = 1..4

/**
 * The order in which waiting downloads start: by queue position, which every start, resume and
 * retry assigns anew at the end. Records written before the queue existed have none; they were
 * started before anything that has one, in the order they were created.
 */
internal val downloadQueueComparator: Comparator<DownloadItem> =
    compareBy<DownloadItem> { it.queuePosition ?: 0L }
        .thenBy { it.createdAtEpochMs }
        .thenBy { it.id }

/** The position behind every download that has one. */
internal fun nextQueuePosition(items: List<DownloadItem>): Long =
    (items.maxOfOrNull { it.queuePosition ?: 0L } ?: 0L) + 1L

/**
 * The waiting downloads that may start now, in start order: as many as [limit] leaves free next to
 * the downloads that are Downloading (one that waits for its automatic retry, or for a playing
 * video, still holds its slot). A null [limit] means nothing is held back.
 */
internal fun nextDownloadsToStart(items: List<DownloadItem>, limit: Int?): List<DownloadItem> {
    val waiting = items.filter { it.status == DownloadStatus.Queued }.sortedWith(downloadQueueComparator)
    if (limit == null) return waiting
    val free = limit - items.count { it.status == DownloadStatus.Downloading }
    return if (free <= 0) emptyList() else waiting.take(free)
}

/**
 * The stored list as it continues after a restart. Downloads that were running when the app
 * closed keep their slots in start order; those beyond [limit] (the list of a version without a
 * queue, or a limit lowered since) wait instead, ahead of the downloads that were waiting already
 * because their positions are lower. The list order itself never changes.
 */
internal fun restoreDownloadQueue(items: List<DownloadItem>, limit: Int?): List<DownloadItem> {
    if (limit == null) return items
    val running = items.filter { it.status == DownloadStatus.Downloading }.sortedWith(downloadQueueComparator)
    if (running.size <= limit) return items
    val waiting = running.drop(limit.coerceAtLeast(0)).map { it.id }.toSet()
    return items.map { if (it.id in waiting) it.copy(status = DownloadStatus.Queued) else it }
}
