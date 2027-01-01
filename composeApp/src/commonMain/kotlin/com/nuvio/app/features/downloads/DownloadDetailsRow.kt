package com.nuvio.app.features.downloads

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioAsyncImage
import com.nuvio.app.core.ui.TvMode
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DownloadDetailsRow(item: DownloadItem, subtitle: String, onOpen: () -> Unit,
    onPause: () -> Unit, onResume: () -> Unit, onRetry: () -> Unit, onDelete: () -> Unit) {
    val now = rememberDownloadNow(item)
    var expanded by rememberSaveable(item.id) { mutableStateOf(item.status != DownloadStatus.Completed) }
    val title = if (item.isEpisode) item.episodeTitle?.takeIf { it.isNotBlank() } ?: item.title else item.title
    Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
        .testTag("download-row-${item.id}").clickable(enabled = item.isPlayable && !TvMode.isTv, onClick = onOpen),
        shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                DownloadProgressRing(item, size = 68.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(downloadItemStateLabel(item), style = MaterialTheme.typography.labelMedium,
                        color = if (item.status == DownloadStatus.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                }
                BoxWithConstraints {
                    val image = item.episodeThumbnail ?: item.poster
                    if (!image.isNullOrBlank()) NuvioAsyncImage(image, null,
                        modifier = Modifier.size(64.dp).clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Crop)
                }
            }
            Text(if (item.totalBytes?.let { it > 0 } == true)
                stringResource(Res.string.downloads_byte_progress, formatDownloadBytes(item.downloadedBytes), formatDownloadBytes(item.totalBytes!!))
                else "${formatDownloadBytes(item.downloadedBytes)} · ${stringResource(Res.string.downloads_size_pending)}",
                style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (item.status == DownloadStatus.Downloading) {
                    DownloadStat(stringResource(Res.string.downloads_state_downloading), downloadSpeedLabel(item, now))
                    DownloadStat(stringResource(Res.string.downloads_bytes_remaining), downloadEtaLabel(item, now))
                }
                item.totalBytes?.takeIf { it > 0 }?.let { total ->
                    DownloadStat(stringResource(Res.string.downloads_file_size), formatDownloadBytes(total))
                    if (item.status != DownloadStatus.Completed) DownloadStat(stringResource(Res.string.downloads_bytes_remaining),
                        formatDownloadBytes((total - item.downloadedBytes).coerceAtLeast(0)))
                }
            }
            item.errorMessage?.takeIf { item.status == DownloadStatus.Failed }?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { expanded = !expanded }, modifier = Modifier.weight(1f)) {
                    Text(stringResource(if (expanded) Res.string.downloads_details_hide else Res.string.downloads_details_show))
                }
                when (item.status) {
                    // Pausing a waiting download takes it out of the queue.
                    DownloadStatus.Downloading, DownloadStatus.Queued -> IconButton(onPause) { Icon(Icons.Rounded.Pause, stringResource(Res.string.compose_action_pause)) }
                    DownloadStatus.Paused -> IconButton(onResume) { Icon(Icons.Rounded.PlayArrow, stringResource(Res.string.action_resume)) }
                    DownloadStatus.Failed -> IconButton(onRetry) { Icon(Icons.Rounded.Refresh, stringResource(Res.string.action_retry)) }
                    DownloadStatus.Completed -> IconButton(onOpen) { Icon(Icons.Rounded.PlayArrow, stringResource(Res.string.action_play)) }
                }
                IconButton(onDelete) { Icon(Icons.Rounded.Delete, stringResource(Res.string.action_delete)) }
            }
            if (expanded) {
                HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = .1f))
                DownloadDetail(stringResource(Res.string.downloads_source_release), item.streamTitle)
                DownloadDetail(stringResource(Res.string.downloads_provider), item.providerName)
                val selected = item.selectedTorrentFilename
                if (selected != null) DownloadDetail(stringResource(Res.string.downloads_selected_file), selected)
                else item.p2pFilename?.let { DownloadDetail(stringResource(Res.string.downloads_source_file_hint), it) }
                DownloadDetail(stringResource(Res.string.downloads_saved_filename), item.fileName)
                item.torrentPackBytes?.takeIf { it > (item.totalBytes ?: 0) }?.let {
                    DownloadDetail(stringResource(Res.string.downloads_pack_size), formatDownloadBytes(it))
                }
                if (item.isEpisode && selected != null) Text(stringResource(Res.string.downloads_episode_only),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (SeasonDownloads.isOfferedFor(item)) SeasonDownloadButton(item)
            }
        }
    }
}

@Composable
private fun DownloadStat(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun DownloadDetail(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodySmall)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DownloadsOverview(state: DownloadsUiState) {
    Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.primary.copy(alpha = .08f),
        contentColor = MaterialTheme.colorScheme.onSurface) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(Res.string.downloads_overview), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(stringResource(Res.string.downloads_overview_counts,
                state.items.count { it.status == DownloadStatus.Downloading }, state.items.count { it.status == DownloadStatus.Paused },
                state.items.count { it.status == DownloadStatus.Failed }, state.items.count { it.status == DownloadStatus.Completed }),
                style = MaterialTheme.typography.bodySmall)
            state.items.count { it.status == DownloadStatus.Queued }.takeIf { it > 0 }?.let { queued ->
                Text(stringResource(Res.string.downloads_overview_queued, queued), style = MaterialTheme.typography.bodySmall)
            }
            Text(stringResource(Res.string.downloads_received_total, formatDownloadBytes(state.items.sumOf { it.downloadedBytes })),
                style = MaterialTheme.typography.labelLarge)
            val actions = downloadBulkActions(state.items, DownloadsPlatformOptions.limitsConcurrentDownloads)
            if (actions.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                actions.forEach { action ->
                    TextButton(onClick = action.perform, modifier = Modifier.testTag("download-bulk-${action.name}")) {
                        Text(stringResource(action.label))
                    }
                }
            }
        }
    }
}

/** One button for several downloads at once; a single one has its own button in its row. */
internal enum class DownloadBulkAction(val label: StringResource, val perform: () -> Unit) {
    PauseAll(Res.string.v151_dwn_pause_all, DownloadsRepository::pauseActiveDownloads),
    ResumeAll(Res.string.v151_dwn_resume_all, DownloadsRepository::resumePausedDownloads),
    RetryFailed(Res.string.v151_dwn_retry_failed, DownloadsRepository::retryFailedDownloads),
}

/** Without a queue ([limited] false) everything starts at the same time, each torrent with its own engine. */
private const val MaxBulkStartsWithoutQueue = 3

internal fun downloadBulkActions(items: List<DownloadItem>, limited: Boolean): List<DownloadBulkAction> {
    fun offersStart(status: DownloadStatus): Boolean =
        items.count { it.status == status }.let { it >= 2 && (limited || it <= MaxBulkStartsWithoutQueue) }
    return buildList {
        if (items.count { it.status == DownloadStatus.Downloading || it.status == DownloadStatus.Queued } >= 2) {
            add(DownloadBulkAction.PauseAll)
        }
        if (offersStart(DownloadStatus.Paused)) add(DownloadBulkAction.ResumeAll)
        if (offersStart(DownloadStatus.Failed)) add(DownloadBulkAction.RetryFailed)
    }
}
