package com.nuvio.app.features.player

import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.DefaultRenderersFactory

internal enum class DecoderErrorAction {
    /** Re-prepare the same player; the decoders stay as they are and playback continues from the error position. */
    RetryWithSameDecoders,

    /** Rebuild the player for this stream only with the app (extension) decoders preferred. */
    FallBackToAppDecoders,

    /** Not a decoder problem this code can recover from. */
    Report,
}

/**
 * Init failures and unsupported/over-capability formats mean the platform decoder cannot handle the stream, so the
 * stream falls back to the app decoders. Decode failures, reclaimed codecs and capability-query failures are often
 * transient: the same decoders get one more try first, and only a repeat on the same stream falls back.
 * The fallback needs the "app decoders as fallback" setting and happens at most once per stream.
 */
internal fun decoderErrorAction(
    errorCode: Int,
    decoderPrioritySetting: Int,
    effectiveDecoderPriority: Int,
    sameDecoderRetryUsed: Boolean,
): DecoderErrorAction {
    val canFallBack = decoderPrioritySetting == DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON &&
        effectiveDecoderPriority != DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
    return when (errorCode) {
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ->
            if (canFallBack) DecoderErrorAction.FallBackToAppDecoders else DecoderErrorAction.Report
        PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED -> when {
            !sameDecoderRetryUsed -> DecoderErrorAction.RetryWithSameDecoders
            canFallBack -> DecoderErrorAction.FallBackToAppDecoders
            else -> DecoderErrorAction.Report
        }
        else -> DecoderErrorAction.Report
    }
}

/**
 * Where a reloaded stream starts after an error: the position the viewer had reached, else the initial resume
 * position, else the default position (null). Live streams never resume at a stale position.
 */
internal fun retryStartPositionMs(lastKnownPositionMs: Long?, initialPositionMs: Long?, isLive: Boolean): Long? =
    lastKnownPositionMs?.takeIf { !isLive && it > 0L } ?: initialPositionMs?.takeIf { it > 0L }
