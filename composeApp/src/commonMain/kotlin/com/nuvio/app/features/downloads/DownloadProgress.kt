package com.nuvio.app.features.downloads

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material3.CircularProgressIndicator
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
    Box(Modifier.size(size).testTag("download-progress-ring").semantics { contentDescription = caption }, contentAlignment = Alignment.Center) {
        if (preparing || (status == DownloadStatus.Downloading && !known)) {
            CircularProgressIndicator(Modifier.fillMaxSize(), color = color, strokeWidth = 4.dp)
        } else {
            CircularProgressIndicator(progress = { if (status == DownloadStatus.Completed) 1f else item?.progressFraction ?: 0f },
                modifier = Modifier.fillMaxSize(), color = color, trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = .12f), strokeWidth = 4.dp)
        }
        when (status) {
            DownloadStatus.Completed -> Icon(Icons.Rounded.Check, null, tint = color)
            DownloadStatus.Failed -> Icon(Icons.Rounded.ErrorOutline, null, tint = color)
            DownloadStatus.Paused -> if (!known) Icon(Icons.Rounded.Pause, null) else
                Text("${(item!!.progressFraction * 100).roundToInt()}%", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            else -> if (known && !preparing) Text("${(item!!.progressFraction * 100).roundToInt()}%",
                style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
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
    return now
}

@Composable
internal fun downloadSpeedLabel(item: DownloadItem, now: Long): String {
    if (item.status != DownloadStatus.Downloading) return downloadStateLabel(item.status)
    val rate = item.currentSpeed(now)
    return if (rate != null) stringResource(Res.string.downloads_speed_value, formatDownloadBytes(rate))
    else stringResource(Res.string.downloads_speed_pending)
}

@Composable
internal fun downloadEtaLabel(item: DownloadItem, now: Long): String {
    val seconds = item.etaSeconds(item.currentSpeed(now)) ?: return stringResource(Res.string.downloads_eta_pending)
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
