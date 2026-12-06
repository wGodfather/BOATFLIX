package com.nuvio.app.features.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToLong

/**
 * Playback details that only the engine knows, for the stats overlay. A field the engine cannot report stays null
 * and its line is left out.
 */
data class PlayerEngineStats(
    val videoWidth: Int? = null,
    val videoHeight: Int? = null,
    val videoFrameRate: Float? = null,
    val videoCodec: String? = null,
    val audioCodec: String? = null,
    val audioChannels: Int? = null,
    val droppedFrames: Int? = null,
    val bufferedAheadMs: Long? = null,
)

/** Localized line labels of the stats overlay. */
internal data class PlayerStatsLabels(
    val resolution: String,
    val videoCodec: String,
    val audioCodec: String,
    val audioTrack: String,
    val subtitles: String,
    val buffer: String,
    val droppedFrames: String,
    val speed: String,
    val torrent: String,
)

/** Everything the stats overlay shows; the engine part is null when the engine reports nothing. */
internal data class PlayerStatsInput(
    val engine: PlayerEngineStats? = null,
    val snapshotVideoWidth: Int = 0,
    val snapshotVideoHeight: Int = 0,
    val snapshotBufferedAheadMs: Long = 0L,
    val playbackSpeed: Float = 1f,
    val audioTrackName: String? = null,
    val subtitleName: String? = null,
    val torrentStatus: String? = null,
)

/** The overlay text, one "Label: value" line each; lines without a value are left out. */
internal fun buildPlayerStatsLines(input: PlayerStatsInput, labels: PlayerStatsLabels): List<String> = buildList {
    val engine = input.engine
    val width = engine?.videoWidth?.takeIf { it > 0 } ?: input.snapshotVideoWidth.takeIf { it > 0 }
    val height = engine?.videoHeight?.takeIf { it > 0 } ?: input.snapshotVideoHeight.takeIf { it > 0 }
    if (width != null && height != null) {
        val frameRate = engine?.videoFrameRate?.takeIf { it > 0f }?.let { " @ ${formatStatsFrameRate(it)} fps" }.orEmpty()
        add("${labels.resolution}: ${width}x$height$frameRate")
    }
    engine?.videoCodec?.takeIf { it.isNotBlank() }?.let { add("${labels.videoCodec}: $it") }
    engine?.audioCodec?.takeIf { it.isNotBlank() }?.let { codec ->
        val channels = engine.audioChannels?.takeIf { it > 0 }?.let { " · ${formatAudioChannels(it)}" }.orEmpty()
        add("${labels.audioCodec}: $codec$channels")
    }
    input.audioTrackName?.takeIf { it.isNotBlank() }?.let { add("${labels.audioTrack}: $it") }
    input.subtitleName?.takeIf { it.isNotBlank() }?.let { add("${labels.subtitles}: $it") }
    val bufferedAheadMs = engine?.bufferedAheadMs ?: input.snapshotBufferedAheadMs
    add("${labels.buffer}: ${formatStatsSeconds(bufferedAheadMs)}")
    engine?.droppedFrames?.takeIf { it >= 0 }?.let { add("${labels.droppedFrames}: $it") }
    add("${labels.speed}: ${formatPlaybackSpeedLabel(input.playbackSpeed)}")
    input.torrentStatus?.takeIf { it.isNotBlank() }?.let { add("${labels.torrent}: $it") }
}

/** "12.3 s", rounded to a tenth; negative durations show as 0. */
internal fun formatStatsSeconds(durationMs: Long): String {
    val tenths = (durationMs.coerceAtLeast(0L) + 50L) / 100L
    return "${tenths / 10}.${tenths % 10} s"
}

/** "24", "23.976", "29.97": at most three decimals, trailing zeros dropped. */
internal fun formatStatsFrameRate(framesPerSecond: Float): String {
    val thousandths = (framesPerSecond.toDouble() * 1000.0).roundToLong().coerceAtLeast(0L)
    val whole = thousandths / 1000L
    val fraction = thousandths % 1000L
    if (fraction == 0L) return whole.toString()
    return "$whole.${fraction.toString().padStart(3, '0').trimEnd('0')}"
}

/** Channel layout as it is usually written: 2.0, 5.1, 7.1; other counts as "N ch". */
internal fun formatAudioChannels(channelCount: Int): String = when (channelCount) {
    1 -> "1.0"
    2 -> "2.0"
    6 -> "5.1"
    8 -> "7.1"
    else -> "$channelCount ch"
}

/**
 * Readable codec name from a MIME type and an RFC 6381 codecs string ("H.264 (avc1.640028)"). Unknown MIME types
 * show their subtype; null when neither is known.
 */
internal fun playerCodecDisplayName(mimeType: String?, codecs: String?): String? {
    val mime = mimeType?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
    val name = mime?.let { PlayerCodecNamesByMimeType[it] ?: it.substringAfter('/').takeIf { subtype -> subtype.isNotBlank() } }
    val codecString = codecs?.trim()?.takeIf { it.isNotEmpty() }
    return when {
        name != null && codecString != null && !codecString.equals(name, ignoreCase = true) -> "$name ($codecString)"
        name != null -> name
        else -> codecString
    }
}

private val PlayerCodecNamesByMimeType = mapOf(
    "video/avc" to "H.264",
    "video/hevc" to "HEVC",
    "video/av01" to "AV1",
    "video/x-vnd.on2.vp9" to "VP9",
    "video/x-vnd.on2.vp8" to "VP8",
    "video/dolby-vision" to "Dolby Vision",
    "video/mp4v-es" to "MPEG-4",
    "video/mpeg2" to "MPEG-2",
    "audio/mp4a-latm" to "AAC",
    "audio/ac3" to "AC-3",
    "audio/eac3" to "E-AC-3",
    "audio/eac3-joc" to "E-AC-3-JOC",
    "audio/ac4" to "AC-4",
    "audio/true-hd" to "TrueHD",
    "audio/vnd.dts" to "DTS",
    "audio/vnd.dts.hd" to "DTS-HD",
    "audio/opus" to "Opus",
    "audio/vorbis" to "Vorbis",
    "audio/flac" to "FLAC",
    "audio/alac" to "ALAC",
    "audio/mpeg" to "MP3",
    "audio/raw" to "PCM",
)

/** Small text-only stats box. It has no focus target or click handler, so the remote and touch pass it by. */
@Composable
internal fun PlayerStatsOverlay(
    lines: List<String>,
    modifier: Modifier = Modifier,
) {
    if (lines.isEmpty()) return
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Color.Black.copy(alpha = 0.6f))
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        lines.forEach { line ->
            Text(
                text = line,
                color = Color.White,
                fontSize = 11.sp,
                lineHeight = 14.sp,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
            )
        }
    }
}
