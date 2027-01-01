package com.nuvio.app.features.downloads

import kotlinx.coroutines.runBlocking
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.downloads_error_not_enough_space
import org.jetbrains.compose.resources.getString

/** Free space kept beyond the download itself (the torrent disk cache and the OS need room too). */
private const val DownloadDiskReserveBytes = 256L * 1024 * 1024

/**
 * False only when the remaining size is known and does not fit. An unknown size, or a free-space
 * reading of 0 (Java reports 0 when it cannot tell), never blocks a download.
 */
internal fun hasRoomForDownload(usableBytes: Long, remainingBytes: Long?): Boolean =
    remainingBytes == null || remainingBytes <= 0L || usableBytes <= 0L ||
        usableBytes - DownloadDiskReserveBytes >= remainingBytes

internal fun notEnoughSpaceMessage(remainingBytes: Long): String {
    val needed = formatDownloadBytes(remainingBytes + DownloadDiskReserveBytes)
    return runCatching { runBlocking { getString(Res.string.downloads_error_not_enough_space, needed) } }
        .getOrDefault("Not enough free disk space for this download. It needs $needed more. Free up space and try again.")
}
