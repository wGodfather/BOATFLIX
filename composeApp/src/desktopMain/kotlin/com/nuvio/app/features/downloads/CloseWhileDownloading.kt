package com.nuvio.app.features.downloads

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberDialogState
import com.nuvio.app.core.ui.AppPresenceState
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.core.ui.PresenceSnapshot
import com.nuvio.app.features.settings.ThemeSettingsRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_cancel
import nuvio.composeapp.generated.resources.v151_dwn_close_message
import nuvio.composeapp.generated.resources.v151_dwn_close_now
import nuvio.composeapp.generated.resources.v151_dwn_close_title
import nuvio.composeapp.generated.resources.v151_dwn_close_when_done
import nuvio.composeapp.generated.resources.v151_dwn_close_when_done_set
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/** Time for the last download's subtitles, which are fetched after the film itself. */
private const val CloseWhenDoneDelayMs = 20_000L

/** The downloads that stop when the app closes: the running ones and the ones waiting for their turn. */
internal fun unfinishedDownloadIds(items: List<DownloadItem>): Set<String> =
    items.filter { it.status == DownloadStatus.Downloading || it.status == DownloadStatus.Queued }.map { it.id }.toSet()

internal enum class PendingClose { Wait, Close, Drop }

/**
 * Whether the app may close now that the viewer asked for it after the downloads [asked]. Downloads they
 * paused or removed since, or a switch to a profile with another list, are not "done": the wish is dropped.
 */
internal fun pendingCloseFor(asked: Set<String>, items: List<DownloadItem>): PendingClose {
    val own = items.filter { it.id in asked }
    return when {
        own.isEmpty() || own.any { it.status == DownloadStatus.Paused } -> PendingClose.Drop
        unfinishedDownloadIds(items).isNotEmpty() -> PendingClose.Wait
        else -> PendingClose.Close
    }
}

/** Asks before the window closes while downloads run. [request] closes at once when there is nothing to ask. */
internal class CloseWhileDownloading(private val close: () -> Unit) {
    /** The downloads the open question is about. */
    private var asking by mutableStateOf<Set<String>?>(null)

    /** The downloads after which the app closes by itself. */
    private var afterDownloads by mutableStateOf<Set<String>?>(null)

    fun request() {
        val unfinished = unfinishedDownloadIds(DownloadsRepository.uiState.value.items)
        if (unfinished.isEmpty()) close() else asking = unfinished
    }

    @Composable
    fun Content() {
        afterDownloads?.let { asked ->
            LaunchedEffect(asked) {
                NuvioToastController.show(getString(Res.string.v151_dwn_close_when_done_set), durationMillis = 5_000L)
                while (true) {
                    // Never in the middle of a film.
                    val decision = combine(DownloadsRepository.uiState, AppPresenceState.current) { downloads, presence ->
                        pendingCloseFor(asked, downloads.items)
                            .let { if (it == PendingClose.Close && presence is PresenceSnapshot.Player) PendingClose.Wait else it }
                    }.first { it != PendingClose.Wait }
                    if (decision == PendingClose.Drop) break
                    delay(CloseWhenDoneDelayMs)
                    val stillDone = pendingCloseFor(asked, DownloadsRepository.uiState.value.items) == PendingClose.Close
                    if (stillDone && AppPresenceState.current.value !is PresenceSnapshot.Player) {
                        close()
                        return@LaunchedEffect
                    }
                }
                afterDownloads = null
            }
        }
        asking?.let { unfinished ->
            CloseQuestion(
                count = unfinished.size,
                onCloseNow = {
                    asking = null
                    close()
                },
                onCloseWhenDone = {
                    asking = null
                    afterDownloads = unfinished
                },
                onCancel = {
                    asking = null
                    afterDownloads = null
                },
            )
        }
    }
}

/** A window of its own: the picture of an open player covers everything drawn in the main window. */
@Composable
private fun CloseQuestion(count: Int, onCloseNow: () -> Unit, onCloseWhenDone: () -> Unit, onCancel: () -> Unit) {
    val appTheme by ThemeSettingsRepository.selectedTheme.collectAsState()
    val amoled by ThemeSettingsRepository.amoledEnabled.collectAsState()
    val customThemeColors by ThemeSettingsRepository.customThemeColors.collectAsState()
    DialogWindow(
        onCloseRequest = onCancel,
        state = rememberDialogState(
            position = WindowPosition(Alignment.Center),
            size = DpSize(520.dp, 250.dp),
        ),
        title = stringResource(Res.string.v151_dwn_close_title),
        undecorated = true,
        resizable = false,
        onPreviewKeyEvent = { event ->
            (event.key == Key.Escape && event.type == KeyEventType.KeyDown).also { escape -> if (escape) onCancel() }
        },
    ) {
        NuvioTheme(appTheme = appTheme, amoled = amoled, customThemeColors = customThemeColors) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = stringResource(Res.string.v151_dwn_close_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = stringResource(Res.string.v151_dwn_close_message, count),
                        modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(onClick = onCancel) { Text(stringResource(Res.string.action_cancel)) }
                        TextButton(onClick = onCloseWhenDone) { Text(stringResource(Res.string.v151_dwn_close_when_done)) }
                        Button(onClick = onCloseNow) { Text(stringResource(Res.string.v151_dwn_close_now)) }
                    }
                }
            }
        }
    }
}
