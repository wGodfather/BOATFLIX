package com.nuvio.app.core.network

private val remoteMediaSchemes = setOf("http", "https", "rtmp", "rtmps", "rtsp", "rtp", "udp", "srt")

/**
 * Whether an address supplied by an addon, plugin or catalog points to the network. Anything else is
 * refused: opening a file or share address from such a source would read local files, and on Windows
 * a share address signs in to a foreign file server.
 */
internal fun String.isRemoteMediaUrl(): Boolean =
    trim().substringBefore("://", missingDelimiterValue = "").lowercase() in remoteMediaSchemes
