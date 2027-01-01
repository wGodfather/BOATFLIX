package com.nuvio.app.core.diagnostics

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.nuvio.app.core.ui.NuvioStatusModal
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.features.settings.SettingsNavigationRow
import com.nuvio.app.features.updater.formatFileSize
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_cancel
import nuvio.composeapp.generated.resources.action_delete
import nuvio.composeapp.generated.resources.v151_sec_logs_confirm_message
import nuvio.composeapp.generated.resources.v151_sec_logs_confirm_title
import nuvio.composeapp.generated.resources.v151_sec_logs_delete_failed
import nuvio.composeapp.generated.resources.v151_sec_logs_deleted
import nuvio.composeapp.generated.resources.v151_sec_logs_description
import nuvio.composeapp.generated.resources.v151_sec_logs_description_size
import nuvio.composeapp.generated.resources.v151_sec_logs_title
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/** The "Delete logs" row: shows how large the logs are and asks before deleting them. */
@Composable
internal fun DiagnosticsClearLogsRow(exporter: DiagnosticsExporter, isTablet: Boolean) {
    val scope = rememberCoroutineScope()
    var confirming by remember { mutableStateOf(false) }
    var sizeText by remember { mutableStateOf<String?>(null) }
    var clearCount by remember { mutableIntStateOf(0) }
    LaunchedEffect(exporter, clearCount) { sizeText = formatFileSize(exporter.logSizeBytes()) }

    SettingsNavigationRow(
        title = stringResource(Res.string.v151_sec_logs_title),
        description = sizeText?.let { stringResource(Res.string.v151_sec_logs_description_size, it) }
            ?: stringResource(Res.string.v151_sec_logs_description),
        isTablet = isTablet,
        onClick = { confirming = true },
    )
    NuvioStatusModal(
        title = stringResource(Res.string.v151_sec_logs_confirm_title),
        message = stringResource(Res.string.v151_sec_logs_confirm_message),
        isVisible = confirming,
        confirmText = stringResource(Res.string.action_delete),
        dismissText = stringResource(Res.string.action_cancel),
        isDestructive = true,
        onConfirm = {
            confirming = false
            scope.launch {
                val cleared = exporter.clearLogs()
                clearCount++
                NuvioToastController.show(
                    getString(if (cleared) Res.string.v151_sec_logs_deleted else Res.string.v151_sec_logs_delete_failed),
                    durationMillis = if (cleared) 2500L else 6000L,
                )
            }
        },
        onDismiss = { confirming = false },
    )
}
