package com.nuvio.app.core.diagnostics

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.features.settings.SettingsGroup
import com.nuvio.app.features.settings.SettingsGroupDivider
import com.nuvio.app.features.settings.SettingsNavigationRow
import com.nuvio.app.features.settings.SettingsSection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.diagnostics_export_share_description
import nuvio.composeapp.generated.resources.settings_advanced_export_diagnostics
import nuvio.composeapp.generated.resources.settings_advanced_export_diagnostics_description
import nuvio.composeapp.generated.resources.settings_advanced_export_diagnostics_failed
import nuvio.composeapp.generated.resources.settings_advanced_export_diagnostics_in_progress
import nuvio.composeapp.generated.resources.settings_advanced_export_diagnostics_saved
import nuvio.composeapp.generated.resources.settings_advanced_section_logs
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

private const val ResultToastMillis = 6000L

/** Settings section with the "export diagnostics" row; renders nothing where no exporter is installed. */
@Composable
internal fun DiagnosticsExportSettingsSection(isTablet: Boolean) {
    val exporter = DiagnosticsExport.exporter ?: return
    val scope = rememberCoroutineScope()
    var exporting by remember { mutableStateOf(false) }
    val title = stringResource(Res.string.settings_advanced_export_diagnostics)

    SettingsSection(
        title = stringResource(Res.string.settings_advanced_section_logs),
        isTablet = isTablet,
    ) {
        SettingsGroup(isTablet = isTablet) {
            PlaybackCheck.probe?.let { probe ->
                PlaybackCheckSettingsRow(probe = probe, isTablet = isTablet)
                SettingsGroupDivider(isTablet = isTablet)
            }
            SettingsNavigationRow(
                title = title,
                description = stringResource(
                    when {
                        exporting -> Res.string.settings_advanced_export_diagnostics_in_progress
                        exporter.opensShareSheet -> Res.string.diagnostics_export_share_description
                        else -> Res.string.settings_advanced_export_diagnostics_description
                    },
                ),
                enabled = !exporting,
                isTablet = isTablet,
                onClick = {
                    if (!exporting) {
                        // The save dialog blocks and must run on the UI thread, like the downloads folder picker.
                        val choice = runCatching { exporter.chooseTarget(title) }
                        if (choice.isFailure || choice.getOrNull() != null) {
                            exporting = true
                            scope.launch {
                                try {
                                    val message = try {
                                        val path = exporter.export(checkNotNull(choice.getOrThrow()))
                                        // The share sheet is its own feedback, and its cache path means nothing to the user.
                                        if (exporter.opensShareSheet) {
                                            null
                                        } else {
                                            getString(Res.string.settings_advanced_export_diagnostics_saved, path)
                                        }
                                    } catch (error: CancellationException) {
                                        throw error
                                    } catch (error: Throwable) {
                                        getString(
                                            Res.string.settings_advanced_export_diagnostics_failed,
                                            error.message ?: error::class.simpleName.orEmpty(),
                                        )
                                    }
                                    if (message != null) {
                                        NuvioToastController.show(message, durationMillis = ResultToastMillis)
                                    }
                                } finally {
                                    exporting = false
                                }
                            }
                        }
                    }
                },
            )
            SettingsGroupDivider(isTablet = isTablet)
            DiagnosticsClearLogsRow(exporter = exporter, isTablet = isTablet)
        }
    }
}
