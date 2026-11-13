package com.nuvio.app.features.player

import androidx.media3.exoplayer.DefaultLoadControl

/**
 * ExoPlayer buffer sizing. Back-buffer samples stay allocated and count toward [targetBufferBytes], so a
 * time-based back buffer on a high-bitrate stream would eat the whole budget; none is kept. The byte target is
 * a third of the app heap, capped at the library default budget, so it fits a 192 MiB Google TV heap.
 * P2P (loopback torrent) sources wait for more media before starting/resuming to avoid a play/stall loop.
 */
internal data class PlayerBufferPolicy(
    val minBufferMs: Int,
    val maxBufferMs: Int,
    val bufferForPlaybackMs: Int,
    val bufferForPlaybackAfterRebufferMs: Int,
    val targetBufferBytes: Int,
    val backBufferMs: Int,
)

internal fun playerBufferPolicy(maxHeapBytes: Long, isP2p: Boolean, isLowRamDevice: Boolean): PlayerBufferPolicy =
    PlayerBufferPolicy(
        minBufferMs = DefaultLoadControl.DEFAULT_MIN_BUFFER_MS,
        maxBufferMs = if (isLowRamDevice) 70_000 else 120_000,
        bufferForPlaybackMs = if (isP2p) 5_000 else DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS,
        bufferForPlaybackAfterRebufferMs =
            if (isP2p) 10_000 else DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS,
        targetBufferBytes = minOf(maxHeapBytes / 3, DefaultLoadControl.DEFAULT_MUXED_BUFFER_SIZE.toLong()).toInt(),
        backBufferMs = 0,
    )

internal fun PlayerBufferPolicy.toLoadControl(): DefaultLoadControl =
    DefaultLoadControl.Builder()
        .setBackBuffer(backBufferMs, false)
        .setBufferDurationsMs(minBufferMs, maxBufferMs, bufferForPlaybackMs, bufferForPlaybackAfterRebufferMs)
        .setTargetBufferBytes(targetBufferBytes)
        .setPrioritizeTimeOverSizeThresholds(false)
        .build()
