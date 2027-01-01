package com.nuvio.app.core.diagnostics

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import co.touchlab.kermit.Logger
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.TvMode
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.tvInitialFocus
import com.nuvio.app.features.settings.SettingsDialogSurface
import com.nuvio.app.features.settings.SettingsNavigationRow
import com.nuvio.app.isDesktop
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_close
import nuvio.composeapp.generated.resources.playback_check_description
import nuvio.composeapp.generated.resources.playback_check_description_no_engine
import nuvio.composeapp.generated.resources.playback_check_engine
import nuvio.composeapp.generated.resources.playback_check_engine_failed
import nuvio.composeapp.generated.resources.playback_check_engine_ok
import nuvio.composeapp.generated.resources.playback_check_engine_slow
import nuvio.composeapp.generated.resources.playback_check_internet
import nuvio.composeapp.generated.resources.playback_check_internet_failed
import nuvio.composeapp.generated.resources.playback_check_internet_ok
import nuvio.composeapp.generated.resources.playback_check_network
import nuvio.composeapp.generated.resources.playback_check_network_failed
import nuvio.composeapp.generated.resources.playback_check_network_ok
import nuvio.composeapp.generated.resources.playback_check_running
import nuvio.composeapp.generated.resources.playback_check_running_engine
import nuvio.composeapp.generated.resources.playback_check_running_item
import nuvio.composeapp.generated.resources.playback_check_storage
import nuvio.composeapp.generated.resources.playback_check_storage_failed
import nuvio.composeapp.generated.resources.playback_check_storage_low
import nuvio.composeapp.generated.resources.playback_check_storage_ok
import nuvio.composeapp.generated.resources.playback_check_title
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** Only the desktop engine is a program of its own that can fail to start; elsewhere it is not part of the check. */
internal val playbackCheckDescription: StringResource
    get() = if (isDesktop) Res.string.playback_check_description else Res.string.playback_check_description_no_engine

/** The "Playback check" row and its result dialog. */
@Composable
internal fun PlaybackCheckSettingsRow(probe: PlaybackCheckProbe, isTablet: Boolean) {
    var showDialog by remember { mutableStateOf(false) }
    SettingsNavigationRow(
        title = stringResource(Res.string.playback_check_title),
        description = stringResource(playbackCheckDescription),
        isTablet = isTablet,
        onClick = { showDialog = true },
    )
    if (showDialog) {
        PlaybackCheckDialog(probe = probe, onDismiss = { showDialog = false })
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
internal fun PlaybackCheckDialog(probe: PlaybackCheckProbe, onDismiss: () -> Unit) {
    val results = remember { mutableStateListOf<PlaybackCheckResult>() }
    var running by remember { mutableStateOf(true) }
    LaunchedEffect(probe) {
        val log = Logger.withTag("PlaybackCheck")
        runPlaybackCheck(probe) { result ->
            results += result
            // Warn, because only warnings reach the exported log: whoever helps needs the good lines as well.
            log.w { "${result.item} ${result.status} ${result.detail.orEmpty()}" }
        }
        running = false
    }

    BasicAlertDialog(onDismissRequest = onDismiss) {
        SettingsDialogSurface(title = stringResource(Res.string.playback_check_title)) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    // Long results scroll; the close button below them has to stay visible, also on a phone in landscape.
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s12),
            ) {
                results.forEach { PlaybackCheckResultRow(it) }
                if (running) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s12),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text(
                            text = runningText(runningPlaybackCheckItem(results.lastOrNull()?.item, checksEngine = isDesktop)),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.nuvio.colors.textMuted,
                        )
                    }
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Button(
                    onClick = onDismiss,
                    modifier = Modifier.tvInitialFocus(),
                    shape = MaterialTheme.nuvio.shapes.button,
                ) {
                    Text(stringResource(Res.string.action_close))
                }
            }
        }
    }
}

/** The check that runs after [lastDone]; the items run in their declared order. Null after the last one. */
internal fun runningPlaybackCheckItem(lastDone: PlaybackCheckItem?, checksEngine: Boolean): PlaybackCheckItem? =
    PlaybackCheckItem.entries
        .filter { checksEngine || it != PlaybackCheckItem.Engine }
        .firstOrNull { lastDone == null || it > lastDone }

/** Names the running check: the engine alone can take a minute and must not look stuck. */
@Composable
private fun runningText(item: PlaybackCheckItem?): String = when (item) {
    null -> stringResource(Res.string.playback_check_running)
    PlaybackCheckItem.Engine -> stringResource(Res.string.playback_check_running_engine)
    else -> stringResource(Res.string.playback_check_running_item, stringResource(item.title()))
}

@Composable
private fun PlaybackCheckResultRow(result: PlaybackCheckResult) {
    val tokens = MaterialTheme.nuvio
    Row(
        // A remote scrolls by moving the focus; nothing happens on OK.
        modifier = if (TvMode.isTv) Modifier.focusable() else Modifier,
        horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s12),
    ) {
        Icon(
            imageVector = when (result.status) {
                PlaybackCheckStatus.Ok -> Icons.Rounded.CheckCircle
                PlaybackCheckStatus.Warning -> Icons.Rounded.Warning
                PlaybackCheckStatus.Failed -> Icons.Rounded.Error
            },
            contentDescription = null,
            tint = when (result.status) {
                PlaybackCheckStatus.Ok -> tokens.colors.success
                PlaybackCheckStatus.Warning -> tokens.colors.warning
                PlaybackCheckStatus.Failed -> tokens.colors.danger
            },
            modifier = Modifier.size(20.dp),
        )
        Column(verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s2)) {
            Text(
                text = stringResource(result.item.title()),
                style = MaterialTheme.typography.bodyLarge,
                color = tokens.colors.textPrimary,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = stringResource(result.explanation()),
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.colors.textMuted,
            )
            result.detail?.takeIf(String::isNotBlank)?.let { detail ->
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.colors.textMuted,
                )
            }
        }
    }
}

private fun PlaybackCheckItem.title(): StringResource = when (this) {
    PlaybackCheckItem.Engine -> Res.string.playback_check_engine
    PlaybackCheckItem.Internet -> Res.string.playback_check_internet
    PlaybackCheckItem.TorrentNetwork -> Res.string.playback_check_network
    PlaybackCheckItem.Storage -> Res.string.playback_check_storage
}

private fun PlaybackCheckResult.explanation(): StringResource {
    val ok = status == PlaybackCheckStatus.Ok
    return when (item) {
        PlaybackCheckItem.Engine -> when (status) {
            PlaybackCheckStatus.Ok -> Res.string.playback_check_engine_ok
            PlaybackCheckStatus.Warning -> Res.string.playback_check_engine_slow
            PlaybackCheckStatus.Failed -> Res.string.playback_check_engine_failed
        }
        PlaybackCheckItem.Internet ->
            if (ok) Res.string.playback_check_internet_ok else Res.string.playback_check_internet_failed
        PlaybackCheckItem.TorrentNetwork ->
            if (ok) Res.string.playback_check_network_ok else Res.string.playback_check_network_failed
        PlaybackCheckItem.Storage -> when (status) {
            PlaybackCheckStatus.Ok -> Res.string.playback_check_storage_ok
            PlaybackCheckStatus.Warning -> Res.string.playback_check_storage_low
            PlaybackCheckStatus.Failed -> Res.string.playback_check_storage_failed
        }
    }
}
