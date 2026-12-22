package com.nuvio.app.features.settings.backup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.settings.SettingsGroup
import com.nuvio.app.features.settings.SettingsGroupDivider
import com.nuvio.app.features.settings.SettingsNavigationRow
import com.nuvio.app.features.settings.SettingsSection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_cancel
import nuvio.composeapp.generated.resources.action_ok
import nuvio.composeapp.generated.resources.settings_backup_confirm_action
import nuvio.composeapp.generated.resources.settings_backup_confirm_body
import nuvio.composeapp.generated.resources.settings_backup_confirm_title
import nuvio.composeapp.generated.resources.settings_backup_data_confirm_body
import nuvio.composeapp.generated.resources.settings_backup_data_counts
import nuvio.composeapp.generated.resources.settings_backup_data_export_description
import nuvio.composeapp.generated.resources.settings_backup_data_export_done
import nuvio.composeapp.generated.resources.settings_backup_data_failed_addresses
import nuvio.composeapp.generated.resources.settings_backup_data_import_description
import nuvio.composeapp.generated.resources.settings_backup_data_import_done
import nuvio.composeapp.generated.resources.settings_backup_data_left_out_addresses
import nuvio.composeapp.generated.resources.settings_backup_data_restoring
import nuvio.composeapp.generated.resources.settings_backup_error_newer_version
import nuvio.composeapp.generated.resources.settings_backup_error_unreadable
import nuvio.composeapp.generated.resources.settings_backup_error_wrong_file
import nuvio.composeapp.generated.resources.settings_backup_export
import nuvio.composeapp.generated.resources.settings_backup_export_failed
import nuvio.composeapp.generated.resources.settings_backup_import
import nuvio.composeapp.generated.resources.settings_backup_import_done
import nuvio.composeapp.generated.resources.settings_backup_import_failed
import nuvio.composeapp.generated.resources.settings_backup_section
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private data class SettingsBackupMessage(
    val title: StringResource,
    val body: StringResource,
    val summary: SettingsBackupSummary? = null,
)

/** "Back up settings" and "Restore settings" rows; nothing is shown where file dialogs are not supported. */
internal fun LazyListScope.settingsBackupContent(isTablet: Boolean) {
    if (!isSettingsBackupSupported) return
    item {
        val fileAccess = rememberSettingsBackupFileAccess()
        val scope = rememberCoroutineScope()
        var busy by remember { mutableStateOf(false) }
        var pendingRestore by remember { mutableStateOf<SettingsBackupEnvelope?>(null) }
        var restoring by remember { mutableStateOf(false) }
        var message by remember { mutableStateOf<SettingsBackupMessage?>(null) }

        fun show(title: StringResource, body: StringResource, summary: SettingsBackupSummary? = null) {
            message = SettingsBackupMessage(title, body, summary)
        }

        SettingsSection(
            title = stringResource(Res.string.settings_backup_section),
            isTablet = isTablet,
        ) {
            SettingsGroup(isTablet = isTablet) {
                SettingsNavigationRow(
                    title = stringResource(Res.string.settings_backup_export),
                    description = stringResource(Res.string.settings_backup_data_export_description),
                    enabled = !busy,
                    isTablet = isTablet,
                    onClick = {
                        busy = true
                        scope.launch {
                            val backup = runCatching {
                                withContext(Dispatchers.Default) { SettingsBackupManager.createBackup() }
                            }.getOrNull()
                            if (backup == null) {
                                busy = false
                                show(Res.string.settings_backup_export, Res.string.settings_backup_export_failed)
                                return@launch
                            }
                            fileAccess.save(backup.name, backup.content) { result ->
                                busy = false
                                when (result) {
                                    is SettingsBackupFileResult.Done -> show(
                                        Res.string.settings_backup_export,
                                        Res.string.settings_backup_data_export_done,
                                        backup.summary,
                                    )
                                    SettingsBackupFileResult.Failed -> show(
                                        Res.string.settings_backup_export,
                                        Res.string.settings_backup_export_failed,
                                    )
                                    SettingsBackupFileResult.Cancelled -> Unit
                                }
                            }
                        }
                    },
                )
                SettingsGroupDivider(isTablet = isTablet)
                SettingsNavigationRow(
                    title = stringResource(Res.string.settings_backup_import),
                    description = stringResource(
                        if (restoring) {
                            Res.string.settings_backup_data_restoring
                        } else {
                            Res.string.settings_backup_data_import_description
                        },
                    ),
                    enabled = !busy,
                    isTablet = isTablet,
                    onClick = {
                        busy = true
                        fileAccess.open { result ->
                            when (result) {
                                is SettingsBackupFileResult.Done -> scope.launch {
                                    // Off the UI thread: parsing and checking a hostile file can be slow.
                                    val decoded = runCatching {
                                        withContext(Dispatchers.Default) {
                                            decodeSettingsBackup(result.text.orEmpty())
                                        }
                                    }.getOrDefault(SettingsBackupDecodeResult.Unreadable)
                                    busy = false
                                    when (decoded) {
                                        is SettingsBackupDecodeResult.Success -> pendingRestore = decoded.envelope
                                        SettingsBackupDecodeResult.WrongFile -> show(
                                            Res.string.settings_backup_import,
                                            Res.string.settings_backup_error_wrong_file,
                                        )
                                        is SettingsBackupDecodeResult.NewerVersion -> show(
                                            Res.string.settings_backup_import,
                                            Res.string.settings_backup_error_newer_version,
                                        )
                                        SettingsBackupDecodeResult.Unreadable -> show(
                                            Res.string.settings_backup_import,
                                            Res.string.settings_backup_error_unreadable,
                                        )
                                    }
                                }
                                SettingsBackupFileResult.Failed -> {
                                    busy = false
                                    show(
                                        Res.string.settings_backup_import,
                                        Res.string.settings_backup_error_unreadable,
                                    )
                                }
                                SettingsBackupFileResult.Cancelled -> {
                                    busy = false
                                }
                            }
                        }
                    },
                )
            }
        }

        pendingRestore?.let { envelope ->
            SettingsBackupDialog(
                title = stringResource(Res.string.settings_backup_confirm_title),
                body = settingsBackupText(
                    text = stringResource(
                        if (envelope.data == null) {
                            Res.string.settings_backup_confirm_body
                        } else {
                            Res.string.settings_backup_data_confirm_body
                        },
                        envelope.createdAt.take(16).replace('T', ' ').ifBlank { "?" },
                    ),
                    summary = envelope.data?.summary(),
                ),
                confirmLabel = stringResource(Res.string.settings_backup_confirm_action),
                dismissLabel = stringResource(Res.string.action_cancel),
                onConfirm = {
                    pendingRestore = null
                    busy = true
                    restoring = true
                    scope.launch {
                        val restored = runCatching {
                            withContext(Dispatchers.Default) { SettingsBackupManager.restore(envelope) }
                        }.getOrNull()
                        busy = false
                        restoring = false
                        when {
                            restored == null -> show(
                                Res.string.settings_backup_import,
                                Res.string.settings_backup_import_failed,
                            )
                            envelope.data == null -> show(
                                Res.string.settings_backup_import,
                                Res.string.settings_backup_import_done,
                            )
                            else -> show(
                                Res.string.settings_backup_import,
                                Res.string.settings_backup_data_import_done,
                                restored,
                            )
                        }
                    }
                },
                onDismiss = { pendingRestore = null },
            )
        }

        message?.let { current ->
            SettingsBackupDialog(
                title = stringResource(current.title),
                body = settingsBackupText(stringResource(current.body), current.summary),
                confirmLabel = stringResource(Res.string.action_ok),
                dismissLabel = null,
                onConfirm = { message = null },
                onDismiss = { message = null },
            )
        }
    }
}

/** [text] followed by the counts of [summary] and, when there are any, the addresses that are missing. */
@Composable
private fun settingsBackupText(text: String, summary: SettingsBackupSummary?): String {
    if (summary == null) return text
    val parts = mutableListOf(
        text,
        stringResource(
            Res.string.settings_backup_data_counts,
            summary.library,
            summary.watched,
            summary.watchProgress,
            summary.collections,
            summary.addons,
            summary.pluginRepositories,
        ),
    )
    if (summary.leftOutAddresses > 0) {
        parts += stringResource(Res.string.settings_backup_data_left_out_addresses, summary.leftOutAddresses)
    }
    if (summary.failedAddresses > 0) {
        parts += stringResource(Res.string.settings_backup_data_failed_addresses, summary.failedAddresses)
    }
    return parts.joinToString("\n\n")
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun SettingsBackupDialog(
    title: String,
    body: String,
    confirmLabel: String,
    dismissLabel: String?,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    BasicAlertDialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = tokens.colors.surfaceDialog,
            shape = tokens.shapes.dialog,
        ) {
            Column(modifier = Modifier.padding(tokens.spacing.dialogPadding)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = tokens.colors.textPrimary,
                )
                Spacer(modifier = Modifier.height(tokens.spacing.controlGap))
                Text(
                    text = body,
                    // Counts and notes can be longer than a phone in landscape; the buttons must stay visible.
                    modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    style = MaterialTheme.typography.bodyLarge,
                    color = tokens.colors.textMuted,
                )
                Spacer(modifier = Modifier.height(NuvioTokens.Space.s18))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    if (dismissLabel != null) {
                        Button(
                            onClick = onDismiss,
                            shape = tokens.shapes.button,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = tokens.colors.surfaceCard,
                                contentColor = tokens.colors.textPrimary,
                            ),
                        ) {
                            Text(text = dismissLabel)
                        }
                        Spacer(modifier = Modifier.width(NuvioTokens.Space.s10))
                    }
                    Button(
                        onClick = onConfirm,
                        shape = tokens.shapes.button,
                    ) {
                        Text(text = confirmLabel)
                    }
                }
            }
        }
    }
}
