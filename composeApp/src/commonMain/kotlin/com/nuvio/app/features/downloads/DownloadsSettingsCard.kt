package com.nuvio.app.features.downloads

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.NuvioToastController
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** True where at least one download setting applies on this platform (see [DownloadsPlatformOptions]). */
internal val downloadsSettingsAvailable: Boolean
    get() = DownloadsPlatformOptions.limitsConcurrentDownloads || DownloadsPlatformOptions.supportsCustomFolder

/** The download settings, folded away under one row at the top of the downloads list. */
@Composable
internal fun DownloadsSettingsCard() {
    val settings by remember {
        DownloadsSettingsRepository.current()
        DownloadsSettingsRepository.uiState
    }.collectAsStateWithLifecycle()
    var expanded by rememberSaveable { mutableStateOf(false) }
    Surface(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).testTag("downloads-settings"),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(horizontal = 18.dp, vertical = 14.dp)
                    .testTag("downloads-settings-toggle"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(Res.string.downloads_settings_title), Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (expanded) {
                Column(
                    Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (DownloadsPlatformOptions.limitsConcurrentDownloads) ConcurrentDownloadsSetting(settings)
                    if (DownloadsPlatformOptions.supportsCustomFolder) DownloadFolderSetting(settings)
                }
            }
        }
    }
}

@Composable
private fun ConcurrentDownloadsSetting(settings: DownloadsSettings) {
    SettingHeading(
        stringResource(Res.string.downloads_settings_concurrent),
        stringResource(Res.string.downloads_settings_concurrent_description),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MaxConcurrentDownloadsRange.forEach { count ->
            FilterChip(
                selected = settings.maxConcurrentDownloads == count,
                onClick = { DownloadsSettingsRepository.setMaxConcurrentDownloads(count) },
                label = { Text(count.toString()) },
                modifier = Modifier.testTag("downloads-concurrent-$count"),
            )
        }
    }
}

@Composable
private fun DownloadFolderSetting(settings: DownloadsSettings) {
    val chooseLabel = stringResource(Res.string.downloads_settings_folder_choose)
    val unusableText = stringResource(Res.string.downloads_settings_folder_unusable)
    SettingHeading(
        stringResource(Res.string.downloads_settings_folder),
        stringResource(Res.string.downloads_settings_folder_description),
    )
    Text(
        settings.downloadFolder
            ?: stringResource(Res.string.downloads_settings_folder_default, DownloadsPlatformOptions.defaultFolderPath()),
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.testTag("downloads-folder-path"),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(
            onClick = {
                val picked = DownloadsPlatformOptions.pickFolder(chooseLabel, settings.downloadFolder)
                if (picked != null) {
                    if (DownloadsPlatformOptions.isUsableFolder(picked)) {
                        DownloadsSettingsRepository.setDownloadFolder(picked)
                    } else {
                        NuvioToastController.show(unusableText)
                    }
                }
            },
            modifier = Modifier.testTag("downloads-folder-choose"),
        ) { Text(chooseLabel) }
        TextButton(
            onClick = { DownloadsSettingsRepository.setDownloadFolder(null) },
            enabled = settings.downloadFolder != null,
            modifier = Modifier.testTag("downloads-folder-reset"),
        ) { Text(stringResource(Res.string.downloads_settings_folder_reset)) }
    }
}

@Composable
private fun SettingHeading(title: String, description: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
