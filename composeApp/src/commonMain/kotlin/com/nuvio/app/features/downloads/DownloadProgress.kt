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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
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

@Composable
internal fun DownloadProgressRing(item: DownloadItem? = null, preparing: Boolean = false, size: Dp = 64.dp) {
    val status = item?.status
    val caption = if (preparing) stringResource(Res.string.downloads_preparing) else downloadStateLabel(status)
    val known = item?.totalBytes?.let { it > 0 } == true
    val color = if (status == DownloadStatus.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    val foreground = MaterialTheme.colorScheme.onSurface
    val animatedProgress = animateFloatAsState(
        if (status == DownloadStatus.Completed) 1f else item?.progressFraction ?: 0f,
        animationSpec = tween(240, easing = FastOutSlowInEasing), label = "download_progress")
    val track = foreground.copy(alpha = .14f)
    val ringScale = size.value / 64f
    val pulse = if (status == DownloadStatus.Downloading && known)
        rememberInfiniteTransition(label = "download_activity").animateFloat(.45f, 1f,
            infiniteRepeatable(tween(1400), RepeatMode.Reverse), label = "download_glow") else null
    Box(Modifier.size(size).testTag("download-progress-ring")
        .semantics { contentDescription = caption }
        .background(foreground.copy(alpha = .025f), CircleShape)
        .drawWithCache {
            val strokeWidth = 3.dp.toPx() * ringScale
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
            known -> Text("${(item!!.progressFraction * 100).roundToInt()}%", color = foreground,
                style = if (ringScale < .9f) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
internal fun downloadStateLabel(status: DownloadStatus?): String = stringResource(when (status) {
    DownloadStatus.Downloading -> Res.string.downloads_state_downloading
    DownloadStatus.Paused -> Res.string.downloads_state_paused
    DownloadStatus.Completed -> Res.string.downloads_state_completed
    DownloadStatus.Failed -> Res.string.downloads_state_failed
    null -> Res.string.downloads_preparing
})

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
    if (item.status != DownloadStatus.Downloading) return downloadStateLabel(item.status)
    val rate = item.currentSpeed(now)
    return if (rate != null) stringResource(Res.string.downloads_speed_value, formatDownloadBytes(rate))
    else "—"
}

@Composable
internal fun downloadEtaLabel(item: DownloadItem, now: Long): String {
    val seconds = item.etaSeconds(item.currentSpeed(now)) ?: return "—"
    return if (seconds == 0L) stringResource(Res.string.downloads_finishing)
    else stringResource(Res.string.downloads_eta_value, downloadDuration(seconds))
}

@Composable
internal fun downloadDuration(seconds: Long): String = when {
    seconds >= 3600 -> stringResource(Res.string.downloads_duration_hours, seconds / 3600, seconds % 3600 / 60)
    seconds >= 60 -> stringResource(Res.string.downloads_duration_minutes, seconds / 60, seconds % 60)
    else -> stringResource(Res.string.downloads_duration_seconds, seconds)
}

internal fun formatDownloadBytes(bytes: Long): String {
    val value = bytes.coerceAtLeast(0).toDouble()
    val (number, unit) = when {
        value >= 1073741824 -> value / 1073741824 to "GB"
        value >= 1048576 -> value / 1048576 to "MB"
        value >= 1024 -> value / 1024 to "KB"
        else -> value to "B"
    }
    return "${if (unit == "B") bytes.coerceAtLeast(0).toString() else (round(number * 10) / 10).toString()} ${localizedByteUnit(unit)}"
}
