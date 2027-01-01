package com.nuvio.app.features.player

import com.nuvio.app.features.watchprogress.WatchProgressRepository
import com.nuvio.app.isDesktop

/**
 * The address the player gets for the current source, and reports back with its controller. A torrent is played from an
 * address of the torrent engine, never from [PlayerScreenRuntime.activeSourceUrl], which then only names the torrent;
 * null until the engine has one.
 */
internal val PlayerScreenRuntime.playingSourceUrl: String?
    get() = if (activeTorrentInfoHash != null) p2pResolvedSourceUrl else activeSourceUrl

/**
 * Called before a new [controller] is taken over. When another engine continues the same source ("No picture?", a decoder
 * that failed) it starts with the tracks the file prefers. The viewer's choices are stored, so they are applied again as
 * soon as they count as not applied yet.
 */
internal fun PlayerScreenRuntime.onControllerReplaced(controller: PlayerEngineController, sourceUrl: String?) {
    val replaced = playerLifecycleController ?: return
    if (isDesktop || controller === replaced || sourceUrl == null || sourceUrl != playerControllerSourceUrl) return
    resetTrackSelectionState()
}

/** Where this playback starts, as a fraction of the video; null at the beginning or when the length is not known. */
internal fun PlayerScreenRuntime.startFractionOrNull(): Float? {
    activeInitialProgressFraction?.takeIf { it > 0f }?.let { return it.coerceAtMost(1f) }
    val positionMs = activeInitialPositionMs.takeIf { it > 0L } ?: return null
    val durationMs = WatchProgressRepository.progressForVideo(
        videoId = playbackSession.videoId,
        parentMetaId = parentMetaId,
        seasonNumber = activeSeasonNumber,
        episodeNumber = activeEpisodeNumber,
    )?.durationMs?.takeIf { it > 0L } ?: return null
    return (positionMs.toDouble() / durationMs).coerceIn(0.0, 1.0).toFloat()
}
