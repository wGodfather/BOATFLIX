package com.nuvio.app.features.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil

/**
 * ExoPlayer reports no error when the device cannot show a video: an unsupported video track is just not selected and
 * the sound plays over a black screen, and a track beyond the decoder's profile (10-bit HEVC or H.264 on an 8-bit
 * decoder) is selected "because nothing better exists" and decodes to nothing or to garbage. The bundled FFmpeg
 * extension decodes audio only, so libmpv is the only software video decoder in the app.
 *
 * True when the stream has video that this device has no decoder for. A size or frame rate above the declared limits
 * does not count: such decoders often still cope, and [MissingPictureWatchdog] covers those that do not.
 */
internal fun Tracks.hasUndecodableVideo(decoderHandlesProfile: (Format) -> Boolean = ::deviceDecodesProfile): Boolean {
    val videoGroups = groups.filter { it.type == C.TRACK_TYPE_VIDEO }
    if (videoGroups.isEmpty()) return false
    val selected = videoGroups.firstOrNull { it.isSelected }
        ?: return videoGroups.none { it.isSupported(/* allowExceedsCapabilities = */ true) }
    val index = (0 until selected.length).first { selected.isTrackSelected(it) }
    if (selected.isTrackSupported(index)) return false
    val format = selected.getTrackFormat(index)
    // Dolby Vision may play through its HEVC base layer; the profile check does not tell.
    return format.sampleMimeType != MimeTypes.VIDEO_DOLBY_VISION && !decoderHandlesProfile(format)
}

@OptIn(UnstableApi::class)
private fun deviceDecodesProfile(format: Format): Boolean = runCatching {
    MediaCodecUtil.getDecoderInfosSoftMatch(MediaCodecSelector.DEFAULT, format, false, false)
        .any { it.isFormatFunctionallySupported(format) }
}.getOrDefault(true)

/** The video track the decoder is given, if the stream has one. */
internal fun Tracks.selectedVideoFormat(): Format? =
    groups.firstOrNull { it.type == C.TRACK_TYPE_VIDEO && it.isSelected }
        ?.let { group -> (0 until group.length).firstOrNull(group::isTrackSelected)?.let(group::getTrackFormat) }

/** What a decoder must handle to show [format]: the codec and its bit depth, e.g. "video/hevc 10-bit". */
internal fun softwareVideoKey(format: Format): String {
    val main10 = format.sampleMimeType == MimeTypes.VIDEO_H265 &&
        format.codecs?.split('.')?.getOrNull(1)?.trimStart('A', 'B', 'C') == "2"
    val bitDepth = format.colorInfo?.lumaBitdepth?.takeIf { it > 0 } ?: if (main10) 10 else 8
    return "${format.sampleMimeType ?: "video"} $bitDepth-bit"
}

/**
 * Video kinds the viewer reported as black on this device. A decoder that accepts a video and then shows black frames
 * raises no error and misses no frame, so only the viewer can tell. Kept for the device: not in a profile, backup or sync.
 */
internal class SoftwareVideoMemory(context: Context) {
    private val preferences =
        context.applicationContext.getSharedPreferences("nuvio_software_video", Context.MODE_PRIVATE)

    operator fun contains(kind: String): Boolean = preferences.getBoolean(kind, false)
    fun add(kind: String) = preferences.edit().putBoolean(kind, true).apply()
    fun remove(kind: String) = preferences.edit().remove(kind).apply()
}

/** The device's video decoder gave up on this stream, so another player must not hand the video to it again. */
@OptIn(UnstableApi::class)
internal fun PlaybackException.isVideoDecoderFailure(): Boolean =
    errorCode in PlaybackException.ERROR_CODE_DECODER_INIT_FAILED..PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED &&
        MimeTypes.isVideo((this as? ExoPlaybackException)?.rendererFormat?.sampleMimeType)

/** Counts how long a stream with enough data has gone without its first picture. */
internal class MissingPictureWatchdog(private val limitMs: Long = 8_000L) {
    private var waitedMs = 0L

    /** [waiting]: playback is wanted and visible, a video track is selected, data is there, and no frame was shown yet. */
    fun tick(elapsedMs: Long, waiting: Boolean): Boolean {
        waitedMs = if (waiting) waitedMs + elapsedMs else 0L
        return waitedMs >= limitMs
    }
}
