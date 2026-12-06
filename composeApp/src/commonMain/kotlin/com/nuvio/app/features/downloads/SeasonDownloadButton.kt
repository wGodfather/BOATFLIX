package com.nuvio.app.features.downloads

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.core.ui.tvInitialFocus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/**
 * "Download season" on an episode that came from a torrent pack: looks up which other episodes of
 * the season the same torrent holds, asks, and queues them. Shown only where
 * [SeasonDownloads.isOfferedFor] holds.
 */
@Composable
internal fun SeasonDownloadButton(item: DownloadItem) {
    val scope = rememberCoroutineScope()
    var loading by remember(item.id) { mutableStateOf(false) }
    var plan by remember(item.id) { mutableStateOf<List<SeasonDownloadEpisode>?>(null) }
    val lookupFailedText = stringResource(Res.string.downloads_season_lookup_failed)
    val nothingToAddText = stringResource(Res.string.downloads_season_nothing_to_add)

    TextButton(
        onClick = {
            loading = true
            scope.launch {
                try {
                    val episodes = SeasonDownloads.plan(item)
                    if (episodes.isEmpty()) NuvioToastController.show(nothingToAddText) else plan = episodes
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    NuvioToastController.show(lookupFailedText)
                } finally {
                    loading = false
                }
            }
        },
        enabled = !loading,
        modifier = Modifier.testTag("download-season"),
    ) {
        Text(stringResource(if (loading) Res.string.downloads_season_looking_up else Res.string.downloads_season_download))
    }

    val episodes = plan ?: return
    val season = item.seasonNumber ?: return
    AlertDialog(
        onDismissRequest = { plan = null },
        title = { Text(stringResource(Res.string.downloads_season_download)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(Res.string.downloads_season_confirm_message, episodes.size, season,
                    formatDownloadBytes(episodes.sumOf { it.fileBytes.coerceAtLeast(0L) })))
                Text(stringResource(Res.string.downloads_season_confirm_episodes,
                    episodes.joinToString(", ") { it.episodeNumber.toString() }))
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    plan = null
                    val added = DownloadsRepository.enqueueSeasonEpisodes(item.id, episodes)
                    scope.launch {
                        NuvioToastController.show(
                            if (added > 0) getString(Res.string.downloads_season_queued, added) else nothingToAddText,
                        )
                    }
                },
                modifier = Modifier.testTag("download-season-confirm"),
            ) { Text(stringResource(Res.string.downloads_season_confirm_action)) }
        },
        dismissButton = {
            TextButton(onClick = { plan = null }, modifier = Modifier.tvInitialFocus()) {
                Text(stringResource(Res.string.action_cancel))
            }
        },
    )
}
