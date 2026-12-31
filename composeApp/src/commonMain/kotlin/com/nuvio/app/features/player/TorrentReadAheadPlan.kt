package com.nuvio.app.features.player

/**
 * Where the read-ahead reader of a torrent stream should stand. The reader itself is platform code; the rules are
 * here so that they can be tested without a player.
 */

/** The read-ahead reader stays this many seconds of film ahead of the player's own reader. */
internal const val TORRENT_READ_AHEAD_SECONDS = 75L

internal const val TORRENT_READ_AHEAD_MIN_BYTES = 64L * 1024 * 1024

internal const val TORRENT_READ_AHEAD_MAX_BYTES = 768L * 1024 * 1024

/** A read-ahead reader this far beyond its goal is left over from a jump back: it starts again at the player. */
internal const val TORRENT_READ_AHEAD_SLACK_BYTES = 16L * 1024 * 1024

/** The runtime assumed until the player knows the real one: an hour and a half. */
private const val ASSUMED_RUNTIME_SECONDS = 5_400L

private const val MINIMUM_INDEX_BYTES = 8L * 1024 * 1024

/**
 * How many bytes ahead of the player the read-ahead reader pulls in: [TORRENT_READ_AHEAD_SECONDS] of film at the
 * file's average bitrate, within fixed bounds. On a metered network only the minimum is pulled in ahead.
 */
internal fun torrentReadAheadLeadBytes(fileBytes: Long, durationMs: Long, metered: Boolean): Long {
    if (fileBytes <= 0L) return 0L
    if (metered) return TORRENT_READ_AHEAD_MIN_BYTES
    val seconds = if (durationMs > 0L) durationMs / 1000.0 else ASSUMED_RUNTIME_SECONDS.toDouble()
    val bytesPerSecond = fileBytes / seconds.coerceAtLeast(1.0)
    return (bytesPerSecond * TORRENT_READ_AHEAD_SECONDS).toLong()
        .coerceIn(TORRENT_READ_AHEAD_MIN_BYTES, TORRENT_READ_AHEAD_MAX_BYTES)
}

/** The read-ahead reader's place: where it reads next and the offset it may read up to. */
internal data class TorrentReadAheadTarget(val position: Long, val readUntil: Long)

/**
 * Where the read-ahead reader should be for a player reading at [readerPosition], or null when it should stay idle.
 * It keeps its own [pilotPosition] while that is between the player and the goal, so that it reads on without a gap;
 * after a jump (the player overtook it, or went back) it starts again at the player's position. A player reading
 * the end of the file is fetching the container's index, not playing: nothing is pulled in for that.
 */
internal fun torrentReadAheadTarget(
    readerPosition: Long,
    pilotPosition: Long?,
    fileBytes: Long,
    leadBytes: Long,
): TorrentReadAheadTarget? {
    if (fileBytes <= 0L || readerPosition < 0L || leadBytes <= 0L) return null
    if (readerPosition >= fileBytes - maxOf(MINIMUM_INDEX_BYTES, fileBytes / 64)) return null
    val readUntil = minOf(fileBytes, readerPosition + leadBytes)
    val keepsPlace = pilotPosition != null &&
        pilotPosition >= readerPosition &&
        pilotPosition <= readUntil + TORRENT_READ_AHEAD_SLACK_BYTES
    return TorrentReadAheadTarget(
        position = if (keepsPlace && pilotPosition != null) pilotPosition else readerPosition,
        readUntil = readUntil,
    )
}
