package com.nuvio.app.features.downloads

import com.nuvio.app.features.streams.StreamItem
import kotlin.math.ceil

/** Stable provider/file identity, independent of changing seed counts or display titles. */
internal fun StreamItem.downloadSourceKey(): String {
    val hash = p2pInfoHash
    val parts = if (hash != null) listOf("torrent", addonId, sourceName.orEmpty(), hash.lowercase(),
        p2pFileIdx?.toString().orEmpty(), behaviorHints.filename.orEmpty().trim().replace('\\', '/').lowercase())
    else listOf("direct", addonId, sourceName.orEmpty(), playableDirectUrl.orEmpty())
    return parts.joinToString("|") { "${it.length}:$it" }
}

internal fun DownloadItem.matchesSource(stream: StreamItem): Boolean {
    sourceKey?.let { return it == stream.downloadSourceKey() }
    // Old downloads have no sourceKey. Compare their persisted source, never just the episode.
    if (providerAddonId != null && providerAddonId != stream.addonId) return false
    if (isP2pDownload) {
        if (p2pInfoHash?.lowercase() != stream.p2pInfoHash?.lowercase()) return false
        if (p2pFileIdx != stream.p2pFileIdx) return false
        val oldName = p2pFilename?.trim()?.replace('\\', '/')?.lowercase()
        val newName = stream.behaviorHints.filename?.trim()?.replace('\\', '/')?.lowercase()
        return oldName == newName && !p2pInfoHash.isNullOrBlank()
    }
    return stream.playableDirectUrl == sourceUrl
}

internal data class TorrentDownloadSelection(val filename: String, val fileIndex: Int, val fileBytes: Long, val packBytes: Long?)

/** Measures bytes written to this download, not a torrent-wide peer counter. */
internal class DownloadRateEstimator {
    private var previousBytes: Long? = null
    private var previousAt = 0L
    private var rate: Long? = null
    fun sample(bytes: Long, now: Long): Long? {
        val previous = previousBytes
        if (previous == null || bytes < previous || now < previousAt) {
            previousBytes = bytes; previousAt = now; rate = null
            return null
        }
        val elapsed = now - previousAt
        if (elapsed < 250) return rate
        val instant = ((bytes - previous).toDouble() * 1_000 / elapsed).coerceAtMost(Long.MAX_VALUE.toDouble())
        rate = if (instant == 0.0) 0L else (rate?.takeIf { it > 0 }?.let { it * .65 + instant * .35 } ?: instant).toLong()
        previousBytes = bytes; previousAt = now
        return rate
    }
}

internal fun DownloadItem.currentSpeed(now: Long): Long? {
    if (status != DownloadStatus.Downloading) return null
    val rate = downloadSpeedBytesPerSecond ?: return null
    val at = speedUpdatedAtEpochMs ?: return null
    if (now < at) return null
    // A stalled transfer has zero current throughput, not a new "measuring" phase.
    return if (now - at > 5_000) 0L else rate
}

internal fun DownloadItem.etaSeconds(speed: Long?): Long? {
    val total = totalBytes?.takeIf { it > 0 } ?: return null
    if (speed == null || speed <= 0 || status != DownloadStatus.Downloading) return null
    return ceil((total - downloadedBytes).coerceAtLeast(0).toDouble() / speed).toLong()
}
