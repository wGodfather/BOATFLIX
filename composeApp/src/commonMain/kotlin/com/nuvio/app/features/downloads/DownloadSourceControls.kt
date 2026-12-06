package com.nuvio.app.features.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.TvMode
import com.nuvio.app.core.ui.tvInitialFocus
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/**
 * Width of the download slot on the right side of a source card. The idle
 * download button and the live progress panel share it so the card text does
 * not reflow when a download starts.
 */
internal val DownloadSourceSlotWidth: Dp = 96.dp

/**
 * Compact progress panel for a source card: ring, speed, ETA and the
 * pause / resume and cancel controls on one tonal pill.
 */
@Composable
internal fun DownloadSourcePanel(
    item: DownloadItem?, preparing: Boolean,
    onPause: (String) -> Unit, onResume: (String) -> Unit,
    onRemove: (String) -> Unit, onCancelPreparation: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(16.dp)
    val tone = MaterialTheme.colorScheme.onSurface
    Column(
        modifier.width(DownloadSourceSlotWidth)
            .clip(shape)
            .background(tone.copy(alpha = .06f), shape)
            .border(1.dp, tone.copy(alpha = .10f), shape)
            // This hit target consumes taps so progress cannot accidentally start playback.
            .focusProperties { canFocus = !TvMode.isTv }
            .clickable(interactionSource = null, indication = null) {}
            .padding(horizontal = 6.dp, vertical = 10.dp)
            .testTag("download-source-panel"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        DownloadProgressRing(item, preparing, size = 44.dp)
        DownloadSourceReadout(item, preparing)
        DownloadSourceControls(item, preparing, onPause, onResume, onRemove, onCancelPreparation)
    }
}

@Composable
private fun DownloadSourceReadout(item: DownloadItem?, preparing: Boolean) {
    val strong = MaterialTheme.colorScheme.onSurface
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val style = MaterialTheme.typography.labelSmall
    @Composable fun Line(text: String, color: Color, modifier: Modifier) = Text(text, modifier, color = color, style = style,
        maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    if (preparing || item == null) {
        Line(stringResource(Res.string.downloads_preparing), muted, Modifier.testTag("download-source-speed"))
        return
    }
    val now = rememberDownloadNow(item)
    val speedLabel = downloadSpeedCompactLabel(item, now)
    val pendingSpeed = stringResource(Res.string.downloads_speed_pending)
    when {
        item.status != DownloadStatus.Downloading -> Line(speedLabel,
            if (item.status == DownloadStatus.Failed) MaterialTheme.colorScheme.error else muted,
            Modifier.testTag("download-source-speed"))
        // Nothing measured yet: one placeholder line stands in for both speed and ETA.
        item.currentSpeed(now) == null -> Line(speedLabel, muted,
            Modifier.testTag("download-source-speed").semantics { contentDescription = pendingSpeed })
        else -> {
            Line(speedLabel, strong, Modifier.testTag("download-source-speed"))
            val longEta = downloadEtaLabel(item, now)
            Line(downloadEtaCompactLabel(item, now) ?: "—", muted,
                Modifier.testTag("download-source-eta").semantics { contentDescription = longEta })
        }
    }
}

@Composable
internal fun DownloadSourceControls(
    item: DownloadItem?, preparing: Boolean,
    onPause: (String) -> Unit, onResume: (String) -> Unit,
    onRemove: (String) -> Unit, onCancelPreparation: () -> Unit,
) {
    var confirmRemoval by remember(item?.id) { mutableStateOf(false) }
    val removeLabel = stringResource(if (item?.status == DownloadStatus.Completed)
        Res.string.boat_download_delete else Res.string.boat_download_cancel)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (preparing) {
            DownloadControlButton(Icons.Rounded.Close, stringResource(Res.string.boat_download_cancel),
                onClick = onCancelPreparation, destructive = true, modifier = Modifier.testTag("download-source-cancel"))
        } else if (item != null) {
            when (item.status) {
                // Pausing a waiting download takes it out of the queue.
                DownloadStatus.Downloading, DownloadStatus.Queued -> DownloadControlButton(Icons.Rounded.Pause, stringResource(Res.string.compose_action_pause),
                    onClick = { onPause(item.id) }, modifier = Modifier.testTag("download-source-pause"))
                DownloadStatus.Paused, DownloadStatus.Failed -> DownloadControlButton(Icons.Rounded.PlayArrow, stringResource(Res.string.action_resume),
                    onClick = { onResume(item.id) }, modifier = Modifier.testTag("download-source-resume"))
                DownloadStatus.Completed -> Unit
            }
            DownloadControlButton(if (item.status == DownloadStatus.Completed) Icons.Rounded.Delete else Icons.Rounded.Close,
                removeLabel, onClick = { confirmRemoval = true }, destructive = true,
                modifier = Modifier.testTag("download-source-cancel"))
        }
    }
    if (confirmRemoval && item != null) AlertDialog(
        onDismissRequest = { confirmRemoval = false },
        title = { Text(removeLabel) },
        text = { Text(stringResource(Res.string.boat_download_remove_description)) },
        confirmButton = { TextButton(onClick = { confirmRemoval = false; onRemove(item.id) }) { Text(removeLabel) } },
        dismissButton = { TextButton(onClick = { confirmRemoval = false }, modifier = Modifier.tvInitialFocus()) { Text(stringResource(Res.string.boat_download_keep)) } },
    )
}

/**
 * 32dp tonal icon button. A destructive control stays neutral at rest and
 * takes the error tint only while hovered or focused.
 */
@Composable
private fun DownloadControlButton(
    icon: ImageVector, label: String, onClick: () -> Unit,
    destructive: Boolean = false, modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    val tone = MaterialTheme.colorScheme.onSurface
    val error = MaterialTheme.colorScheme.error
    val highlighted = destructive && (hovered || focused)
    val colors = IconButtonDefaults.filledTonalIconButtonColors(
        containerColor = if (highlighted) error.copy(alpha = .16f) else tone.copy(alpha = .08f),
        contentColor = when {
            highlighted -> error
            destructive -> MaterialTheme.colorScheme.onSurfaceVariant
            else -> tone
        },
    )
    FilledTonalIconButton(onClick = onClick, modifier = modifier.size(32.dp), colors = colors, interactionSource = interaction) {
        Icon(icon, label, modifier = Modifier.size(16.dp))
    }
}
