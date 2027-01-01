package com.nuvio.app.features.player

import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.DefaultRenderersFactory
import kotlin.math.abs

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

/** How often a torrent stream that stopped delivering is asked again in the same player before the error is shown. */
internal const val TORRENT_SOURCE_RETRY_LIMIT = 3

/** After this much film without a new failure the retries count from zero again. */
internal const val TORRENT_SOURCE_RETRY_RESET_MS = 30_000L

/**
 * True for errors of reading the source over the network (connection lost or refused, timed out, bad status), as
 * opposed to a problem with the file. The torrent engine closes a request whose piece did not arrive in time, so on
 * a torrent stream these mean "ask again", not "this player cannot play the file".
 */
internal fun isTransientSourceError(errorCode: Int): Boolean = when (errorCode) {
    PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
    PlaybackException.ERROR_CODE_TIMEOUT -> true
    else -> false
}

/** How many times in a row the source was asked again, and the position of the last failure. */
internal data class SourceRetryState(val count: Int = 0, val lastPositionMs: Long = 0L)

/**
 * The bookkeeping after a failure at [positionMs], or null when the retries are used up and the error is shown.
 * Failures count as one run while they are within [TORRENT_SOURCE_RETRY_RESET_MS] of film of each other.
 */
internal fun nextSourceRetry(state: SourceRetryState, positionMs: Long): SourceRetryState? {
    val count = if (abs(positionMs - state.lastPositionMs) > TORRENT_SOURCE_RETRY_RESET_MS) 0 else state.count
    return if (count >= TORRENT_SOURCE_RETRY_LIMIT) null else SourceRetryState(count + 1, positionMs)
}

/**
 * The type the server reports for a stream that failed, when it is news. Starting again with the type that just failed
 * would change nothing: the player would stay stopped without a message.
 */
internal fun newStreamType(knownMimeType: String?, probedMimeType: String?): String? =
    probedMimeType?.takeIf { it != knownMimeType }

/**
 * Where libmpv starts: where ExoPlayer got to with a picture ([played]), else where this playback was to start. Null is
 * the beginning.
 */
internal fun libmpvStart(played: PlayerPlaybackSnapshot?, initialPositionMs: Long?): PlayerPlaybackSnapshot? =
    played ?: initialPositionMs?.takeIf { it > 0L }?.let { PlayerPlaybackSnapshot(positionMs = it) }
