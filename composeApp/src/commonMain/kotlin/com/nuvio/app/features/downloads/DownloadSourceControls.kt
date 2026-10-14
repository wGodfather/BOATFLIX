package com.nuvio.app.features.downloads

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun DownloadSourceControls(
    item: DownloadItem?, preparing: Boolean,
    onPause: (String) -> Unit, onResume: (String) -> Unit,
    onRemove: (String) -> Unit, onCancelPreparation: () -> Unit,
) {
    var confirmRemoval by remember(item?.id) { mutableStateOf(false) }
    val removeLabel = stringResource(if (item?.status == DownloadStatus.Completed)
        Res.string.boat_download_delete else Res.string.boat_download_cancel)
    Row {
        if (preparing) {
            IconButton(onClick = onCancelPreparation, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Rounded.Close, stringResource(Res.string.boat_download_cancel),
                    tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(19.dp))
            }
        } else if (item != null) {
            when (item.status) {
                DownloadStatus.Downloading -> IconButton(onClick = { onPause(item.id) }, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Rounded.Pause, stringResource(Res.string.compose_action_pause),
                        tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(19.dp))
                }
                DownloadStatus.Paused, DownloadStatus.Failed -> IconButton(onClick = { onResume(item.id) }, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Rounded.PlayArrow, stringResource(Res.string.action_resume),
                        tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(19.dp))
                }
                DownloadStatus.Completed -> Unit
            }
            IconButton(onClick = { confirmRemoval = true }, modifier = Modifier.size(40.dp)) {
                Icon(if (item.status == DownloadStatus.Completed) Icons.Rounded.Delete else Icons.Rounded.Close,
                    removeLabel, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(19.dp))
            }
        }
    }
    if (confirmRemoval && item != null) AlertDialog(
        onDismissRequest = { confirmRemoval = false },
        title = { Text(removeLabel) },
        text = { Text(stringResource(Res.string.boat_download_remove_description)) },
        confirmButton = { TextButton(onClick = { confirmRemoval = false; onRemove(item.id) }) { Text(removeLabel) } },
        dismissButton = { TextButton(onClick = { confirmRemoval = false }) { Text(stringResource(Res.string.boat_download_keep)) } },
    )
}
