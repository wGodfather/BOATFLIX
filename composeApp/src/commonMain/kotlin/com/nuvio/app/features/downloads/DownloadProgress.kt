package com.nuvio.app.features.downloads

import androidx.compose.foundation.layout.Box
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.i18n.localizedByteUnit
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.round
import kotlin.math.roundToInt
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * True when the platform asks for reduced motion (the composition
 * [MotionDurationScale] is zero). Progress then snaps instead of animating.
 */
@Composable
internal fun rememberDownloadReduceMotion(): Boolean {
    val scope = rememberCoroutineScope()
    return (scope.coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f) == 0f
}

@Composable
internal fun DownloadProgressRing(item: DownloadItem? = null, preparing: Boolean = false, size: Dp = 64.dp) {
    val status = item?.status
    val caption = if (preparing) stringResource(Res.string.downloads_preparing) else downloadStateLabel(status)
    val known = item?.totalBytes?.let { it > 0 } == true
    val color = if (status == DownloadStatus.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    val foreground = MaterialTheme.colorScheme.onSurface
    val reduceMotion = rememberDownloadReduceMotion()
    val target = if (status == DownloadStatus.Completed) 1f else item?.progressFraction ?: 0f
    val animatedProgress: State<Float> = if (reduceMotion) rememberUpdatedState(target) else animateFloatAsState(
        target, animationSpec = tween(240, easing = FastOutSlowInEasing), label = "download_progress")
    val track = foreground.copy(alpha = .12f)
    val ringScale = size.value / 64f
    val pulse = if (!reduceMotion && status == DownloadStatus.Downloading && known)
        rememberInfiniteTransition(label = "download_activity").animateFloat(.45f, 1f,
            infiniteRepeatable(tween(1400), RepeatMode.Reverse), label = "download_glow") else null
    Box(Modifier.size(size).testTag("download-progress-ring")
        .semantics { contentDescription = caption }
        .background(foreground.copy(alpha = .025f), CircleShape)
        .drawWithCache {
            // Compact rings keep a full 3dp stroke so the track stays visible on dark surfaces.
            val strokeWidth = 3.dp.toPx() * ringScale.coerceAtLeast(1f)
            val offset = Offset(strokeWidth / 2, strokeWidth / 2)
            val arcSize = Size(this.size.width - strokeWidth, this.size.height - strokeWidth)
            val stroke = Stroke(strokeWidth, cap = StrokeCap.Round)
            onDrawBehind {
                drawArc(track, -90f, 360f, false, offset, arcSize, style = stroke)
                val sweep = animatedProgress.value * 360f
                if (sweep > 0f) {
                    drawArc(color, -90f, sweep, false, offset, arcSize, style = stroke)
                    if (pulse != null) {
                        val angle = (sweep - 90f) * kotlin.math.PI / 180
                        val center = Offset(this.size.width / 2 + (arcSize.width / 2 * kotlin.math.cos(angle)).toFloat(),
                            this.size.height / 2 + (arcSize.height / 2 * kotlin.math.sin(angle)).toFloat())
                        drawCircle(color.copy(alpha = .18f * pulse.value), strokeWidth * 1.7f, center)
                        drawCircle(color.copy(alpha = pulse.value), strokeWidth * .55f, center)
                    }
                }
            }
        }, contentAlignment = Alignment.Center) {
        when {
            preparing || (status == DownloadStatus.Downloading && !known) -> NuvioLoadingIndicator(size = size * .45f, color = foreground)
            status == DownloadStatus.Completed -> Icon(Icons.Rounded.Check, null, tint = foreground)
            status == DownloadStatus.Failed -> Icon(Icons.Rounded.ErrorOutline, null, tint = color)
            status == DownloadStatus.Paused && !known -> Icon(Icons.Rounded.Pause, null, tint = foreground)
            status == DownloadStatus.Queued && !known -> Icon(Icons.Rounded.Schedule, null, tint = foreground)
            known -> Text("${(item!!.progressFraction * 100).roundToInt()}%", color = foreground,
                style = if (ringScale < .9f) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
                fontWeight = if (ringScale < .9f) FontWeight.Bold else FontWeight.SemiBold)
        }
    }
}

@Composable
internal fun downloadStateLabel(status: DownloadStatus?): String = stringResource(when (status) {
    DownloadStatus.Downloading -> Res.string.downloads_state_downloading
    DownloadStatus.Paused -> Res.string.downloads_state_paused
    DownloadStatus.Completed -> Res.string.downloads_state_completed
    DownloadStatus.Failed -> Res.string.downloads_state_failed
    DownloadStatus.Queued -> Res.string.downloads_state_queued
    null -> Res.string.downloads_preparing
})

/** The state label; a download that waits for something says for what instead of looking stalled. */
@Composable
internal fun downloadItemStateLabel(item: DownloadItem): String = when {
    item.status == DownloadStatus.Downloading && item.waitingForInternet ->
        stringResource(Res.string.v151_dwn_waiting_for_internet)
    item.status == DownloadStatus.Downloading && item.waitingForPlayback ->
        stringResource(Res.string.downloads_state_waiting_for_playback)
    else -> downloadStateLabel(item.status)
}

private val DownloadItem.showsTransferSpeed: Boolean
    get() = status == DownloadStatus.Downloading && !waitingForPlayback && !waitingForInternet

@Composable
internal fun rememberDownloadNow(item: DownloadItem): Long {
    val now by produceState(DownloadsClock.nowEpochMs(), item.id, item.status) {
        do { value = DownloadsClock.nowEpochMs(); delay(1_000) }
        while (isActive && item.status == DownloadStatus.Downloading)
    }
    // Progress arrives more often than the one-second UI timer. Do not compare
    // a new sample against an older tick and briefly erase the displayed speed.
    return maxOf(now, DownloadsClock.nowEpochMs())
}

@Composable
internal fun downloadSpeedLabel(item: DownloadItem, now: Long): String {
    if (!item.showsTransferSpeed) return downloadItemStateLabel(item)
    val rate = item.currentSpeed(now)
    return if (rate != null) stringResource(Res.string.downloads_speed_value, formatDownloadBytes(rate))
    else "—"
}

/** Narrow-column speed (`143 KB/s` rather than `143.2 KB/s`); the state label when not downloading. */
@Composable
internal fun downloadSpeedCompactLabel(item: DownloadItem, now: Long): String {
    if (!item.showsTransferSpeed) return downloadItemStateLabel(item)
    val rate = item.currentSpeed(now) ?: return "—"
    return stringResource(Res.string.downloads_speed_value, formatDownloadBytes(rate, compact = true))
}

@Composable
internal fun downloadEtaLabel(item: DownloadItem, now: Long): String {
    val seconds = item.etaSeconds(item.currentSpeed(now)) ?: return "—"
    return if (seconds == 0L) stringResource(Res.string.downloads_finishing)
    else stringResource(Res.string.downloads_eta_value, downloadDuration(seconds))
}

/** Duration only (`12 h 41 min`) without the "About … remaining" prose; null when there is no estimate. */
@Composable
internal fun downloadEtaCompactLabel(item: DownloadItem, now: Long): String? {
    val seconds = item.etaSeconds(item.currentSpeed(now)) ?: return null
    return if (seconds == 0L) stringResource(Res.string.downloads_finishing) else downloadDuration(seconds)
}

@Composable
internal fun downloadDuration(seconds: Long): String = when {
    seconds >= 3600 -> stringResource(Res.string.downloads_duration_hours, seconds / 3600, seconds % 3600 / 60)
    seconds >= 60 -> stringResource(Res.string.downloads_duration_minutes, seconds / 60, seconds % 60)
    else -> stringResource(Res.string.downloads_duration_seconds, seconds)
}

internal fun formatDownloadBytes(bytes: Long, compact: Boolean = false): String {
    val value = bytes.coerceAtLeast(0).toDouble()
    val (number, unit) = when {
        value >= 1073741824 -> value / 1073741824 to "GB"
        value >= 1048576 -> value / 1048576 to "MB"
        value >= 1024 -> value / 1024 to "KB"
        else -> value to "B"
    }
    val text = when {
        unit == "B" -> bytes.coerceAtLeast(0).toString()
        // Compact readouts drop the decimal once it stops carrying information (143 KB, 1.4 MB).
        compact && number >= 10 -> number.roundToInt().toString()
        else -> (round(number * 10) / 10).toString()
    }
    return "$text ${localizedByteUnit(unit)}"
}
