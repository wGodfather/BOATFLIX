package com.nuvio.app.features.p2p

/**
 * The torrent engine writes every piece of the file it plays to storage and frees nothing while that file is
 * playing; its cache size only limits what is kept of films played earlier. A film larger than the free space
 * therefore fills the device: the engine then stops downloading without a word and the picture freezes.
 * These checks turn that into a message before it happens.
 */

/** Kept free beyond the file itself, for the system and the app's own writes. */
internal const val TORRENT_STORAGE_RESERVE_BYTES = 256L * 1024 * 1024

/** Below this much free space a running stream is stopped before storage is completely full. */
internal const val TORRENT_STORAGE_STOP_BYTES = 96L * 1024 * 1024

/** What a file still has to write ([neededBytes]) against what its volume has free. */
internal data class TorrentStorageShortage(val neededBytes: Long, val freeBytes: Long)

/**
 * The shortage for a file of [fileBytes] of which [storedBytes] are on storage already, or null when it fits.
 * [startFraction] is where playback starts: what lies before it is not downloaded, apart from the container's index.
 * An unknown file size or free space (zero or negative) never blocks playback.
 */
internal fun torrentStorageShortage(
    fileBytes: Long,
    storedBytes: Long,
    freeBytes: Long,
    startFraction: Float = 0f,
): TorrentStorageShortage? {
    if (fileBytes <= 0L || freeBytes < 0L) return null
    val restBytes = fileBytes - storedBytes.coerceIn(0L, fileBytes)
    // Nobody knows which part is stored, so the two do not add up: each is an upper bound of its own.
    val fromStartBytes = (fileBytes * (1.0 - startFraction.coerceIn(0f, 1f))).toLong() + fileBytes / 64
    val neededBytes = minOf(restBytes, fromStartBytes)
    return if (neededBytes + TORRENT_STORAGE_RESERVE_BYTES > freeBytes) {
        TorrentStorageShortage(neededBytes = neededBytes, freeBytes = freeBytes)
    } else {
        null
    }
}

/** True when a running stream that still has [remainingBytes] to write should stop: storage is about to be full. */
internal fun torrentStorageExhausted(remainingBytes: Long, freeBytes: Long): Boolean =
    freeBytes in 0L until TORRENT_STORAGE_STOP_BYTES && remainingBytes > freeBytes
