package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.Button
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.ui.NuvioTokens
import com.nuvio.app.core.ui.TvMode
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.tvInitialFocus
import com.nuvio.app.core.ui.tvTextField
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.player.STREAM_AUTO_PLAY_MAX_SIZE_GB_VALUES
import com.nuvio.app.features.player.STREAM_LISTING_MIN_SEEDERS_VALUES
import com.nuvio.app.features.player.STREAM_LISTING_MIN_SIZE_MB_VALUES
import com.nuvio.app.features.player.STREAM_LISTING_MIN_WIDTH_VALUES
import com.nuvio.app.features.streams.STREAM_BADGE_IMPORT_LIMIT
import com.nuvio.app.features.streams.StreamBadgeChip
import com.nuvio.app.features.streams.StreamBadgeChipSize
import com.nuvio.app.features.streams.StreamBadgeFilter
import com.nuvio.app.features.streams.StreamBadgeImport
import com.nuvio.app.features.streams.StreamBadgeImportResult
import com.nuvio.app.features.streams.StreamBadgePlacement
import com.nuvio.app.features.streams.StreamBadgeRules
import com.nuvio.app.features.streams.StreamBadgeSettingsRepository
import com.nuvio.app.features.streams.StreamBackgroundMode
import com.nuvio.app.features.streams.streamResolutionLabel
import com.nuvio.app.features.streams.streamSizeLabel
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_cancel
import nuvio.composeapp.generated.resources.action_close
import nuvio.composeapp.generated.resources.action_delete
import nuvio.composeapp.generated.resources.action_import
import nuvio.composeapp.generated.resources.settings_fusion_badge_group_title
import nuvio.composeapp.generated.resources.settings_fusion_badge_other_group_title
import nuvio.composeapp.generated.resources.settings_fusion_badge_preview_action
import nuvio.composeapp.generated.resources.settings_fusion_badge_preview_count
import nuvio.composeapp.generated.resources.settings_fusion_badge_preview_empty
import nuvio.composeapp.generated.resources.settings_fusion_badge_preview_title
import nuvio.composeapp.generated.resources.settings_fusion_badge_url_active
import nuvio.composeapp.generated.resources.settings_fusion_badge_url_inactive
import nuvio.composeapp.generated.resources.settings_fusion_badge_url_label
import nuvio.composeapp.generated.resources.settings_fusion_badge_url_status_summary
import nuvio.composeapp.generated.resources.settings_fusion_badge_urls_imported
import nuvio.composeapp.generated.resources.settings_fusion_badges_empty
import nuvio.composeapp.generated.resources.settings_fusion_badges_summary
import nuvio.composeapp.generated.resources.settings_stream_badge_position_bottom
import nuvio.composeapp.generated.resources.settings_stream_badge_position_description
import nuvio.composeapp.generated.resources.settings_stream_badge_position_dialog_description
import nuvio.composeapp.generated.resources.settings_stream_badge_position_dialog_title
import nuvio.composeapp.generated.resources.settings_stream_badge_position_title
import nuvio.composeapp.generated.resources.settings_stream_badge_position_top
import nuvio.composeapp.generated.resources.settings_stream_badge_urls_description
import nuvio.composeapp.generated.resources.settings_stream_badge_urls_title
import nuvio.composeapp.generated.resources.settings_stream_badges_section
import nuvio.composeapp.generated.resources.settings_stream_size_badges_description
import nuvio.composeapp.generated.resources.settings_stream_size_badges_title
import nuvio.composeapp.generated.resources.settings_stream_addon_logo_title
import nuvio.composeapp.generated.resources.settings_stream_addon_logo_description
import nuvio.composeapp.generated.resources.settings_stream_display_section
import nuvio.composeapp.generated.resources.settings_stream_background_title
import nuvio.composeapp.generated.resources.settings_stream_background_description
import nuvio.composeapp.generated.resources.settings_meta_background_mode_cinematic
import nuvio.composeapp.generated.resources.settings_meta_background_mode_normal
import nuvio.composeapp.generated.resources.settings_playback_timeout_unlimited
import nuvio.composeapp.generated.resources.settings_streams_autoplay_max_size_description
import nuvio.composeapp.generated.resources.settings_streams_autoplay_max_size_title
import nuvio.composeapp.generated.resources.settings_streams_min_resolution_title
import nuvio.composeapp.generated.resources.settings_streams_min_seeders_title
import nuvio.composeapp.generated.resources.settings_streams_min_size_episode_note
import nuvio.composeapp.generated.resources.settings_streams_min_size_title
import nuvio.composeapp.generated.resources.settings_streams_show_non_torrent_description
import nuvio.composeapp.generated.resources.settings_streams_show_non_torrent_title
import nuvio.composeapp.generated.resources.settings_streams_sources_section
import nuvio.composeapp.generated.resources.settings_streams_threshold_description
import nuvio.composeapp.generated.resources.settings_streams_threshold_off
import org.jetbrains.compose.resources.stringResource

internal fun LazyListScope.streamsSettingsContent(isTablet: Boolean) {
    item {
        val currentSettings by remember {
            StreamBadgeSettingsRepository.ensureLoaded()
            StreamBadgeSettingsRepository.uiState
        }.collectAsStateWithLifecycle()
        val currentRules = currentSettings.rules
        var showBadgeImportDialog by rememberSaveable { mutableStateOf(false) }
        var showBadgePositionDialog by rememberSaveable { mutableStateOf(false) }
        var showBackgroundDialog by rememberSaveable { mutableStateOf(false) }
        val badgePlacementLabel = streamBadgePlacementLabel(currentSettings.badgePlacement)
        val playerSettings by remember {
            PlayerSettingsRepository.ensureLoaded()
            PlayerSettingsRepository.uiState
        }.collectAsStateWithLifecycle()
        var sourceOptionDialog by rememberSaveable { mutableStateOf<StreamSourceOption?>(null) }
        val thresholdOffLabel = stringResource(Res.string.settings_streams_threshold_off)
        val unlimitedLabel = stringResource(Res.string.settings_playback_timeout_unlimited)
        fun resolutionLabel(width: Int) = if (width == 0) thresholdOffLabel else streamResolutionLabel(width)
        fun sizeLabel(megabytes: Int) = if (megabytes == 0) thresholdOffLabel else streamSizeLabel(megabytes)
        fun seedersLabel(seeders: Int) = if (seeders == 0) thresholdOffLabel else seeders.toString()
        fun maxSizeLabel(gigabytes: Int) = if (gigabytes == 0) unlimitedLabel else "$gigabytes GB"

        SettingsSection(
            title = stringResource(Res.string.settings_stream_badges_section),
            isTablet = isTablet,
        ) {
            SettingsGroup(isTablet = isTablet) {
                SettingsSwitchRow(
                    title = stringResource(Res.string.settings_stream_size_badges_title),
                    description = stringResource(Res.string.settings_stream_size_badges_description),
                    checked = currentSettings.showFileSizeBadges,
                    isTablet = isTablet,
                    onCheckedChange = StreamBadgeSettingsRepository::setShowFileSizeBadges,
                )
                SettingsNavigationRow(
                    title = stringResource(Res.string.settings_stream_badge_position_title),
                    description = badgePlacementLabel,
                    isTablet = isTablet,
                    onClick = { showBadgePositionDialog = true },
                )
                SettingsNavigationRow(
                    title = stringResource(Res.string.settings_stream_badge_urls_title),
                    description = badgeRulesPreview(currentRules),
                    isTablet = isTablet,
                    onClick = { showBadgeImportDialog = true },
                )
            }
        }

        Spacer(
            modifier = Modifier.height(
                if (isTablet) NuvioTokens.Space.s18 else MaterialTheme.nuvio.spacing.listGap,
            ),
        )

        SettingsSection(
            title = stringResource(Res.string.settings_stream_display_section),
            isTablet = isTablet,
        ) {
            SettingsGroup(isTablet = isTablet) {
                if (!isTablet) {
                    SettingsNavigationRow(
                        title = stringResource(Res.string.settings_stream_background_title),
                        description = streamBackgroundModeLabel(currentSettings.backgroundMode),
                        isTablet = false,
                        onClick = { showBackgroundDialog = true },
                    )
                }
                SettingsSwitchRow(
                    title = stringResource(Res.string.settings_stream_addon_logo_title),
                    description = stringResource(Res.string.settings_stream_addon_logo_description),
                    checked = currentSettings.showAddonLogo,
                    isTablet = isTablet,
                    onCheckedChange = StreamBadgeSettingsRepository::setShowAddonLogo,
                )
            }
        }

        Spacer(
            modifier = Modifier.height(
                if (isTablet) NuvioTokens.Space.s18 else MaterialTheme.nuvio.spacing.listGap,
            ),
        )

        SettingsSection(
            title = stringResource(Res.string.settings_streams_sources_section),
            isTablet = isTablet,
        ) {
            SettingsGroup(isTablet = isTablet) {
                SettingsNavigationRow(
                    title = stringResource(Res.string.settings_streams_min_resolution_title),
                    description = resolutionLabel(playerSettings.streamListingMinWidth),
                    isTablet = isTablet,
                    onClick = { sourceOptionDialog = StreamSourceOption.MinResolution },
                )
                SettingsNavigationRow(
                    title = stringResource(Res.string.settings_streams_min_size_title),
                    description = sizeLabel(playerSettings.streamListingMinSizeMb),
                    isTablet = isTablet,
                    onClick = { sourceOptionDialog = StreamSourceOption.MinSize },
                )
                SettingsNavigationRow(
                    title = stringResource(Res.string.settings_streams_min_seeders_title),
                    description = seedersLabel(playerSettings.streamListingMinSeeders),
                    isTablet = isTablet,
                    onClick = { sourceOptionDialog = StreamSourceOption.MinSeeders },
                )
                SettingsSwitchRow(
                    title = stringResource(Res.string.settings_streams_show_non_torrent_title),
                    description = stringResource(Res.string.settings_streams_show_non_torrent_description),
                    checked = playerSettings.streamShowNonTorrentSources,
                    isTablet = isTablet,
                    onCheckedChange = PlayerSettingsRepository::setStreamShowNonTorrentSources,
                )
                SettingsNavigationRow(
                    title = stringResource(Res.string.settings_streams_autoplay_max_size_title),
                    description = maxSizeLabel(playerSettings.streamAutoPlayMaxSizeGb),
                    isTablet = isTablet,
                    onClick = { sourceOptionDialog = StreamSourceOption.AutoPlayMaxSize },
                )
            }
        }

        when (sourceOptionDialog) {
            StreamSourceOption.MinResolution -> StreamSourceOptionDialog(
                title = stringResource(Res.string.settings_streams_min_resolution_title),
                description = stringResource(Res.string.settings_streams_threshold_description),
                options = STREAM_LISTING_MIN_WIDTH_VALUES.map { it to resolutionLabel(it) },
                selectedValue = playerSettings.streamListingMinWidth,
                onValueSelected = PlayerSettingsRepository::setStreamListingMinWidth,
                onDismiss = { sourceOptionDialog = null },
            )
            StreamSourceOption.MinSize -> StreamSourceOptionDialog(
                title = stringResource(Res.string.settings_streams_min_size_title),
                description = stringResource(Res.string.settings_streams_threshold_description) + " " +
                    stringResource(Res.string.settings_streams_min_size_episode_note),
                options = STREAM_LISTING_MIN_SIZE_MB_VALUES.map { it to sizeLabel(it) },
                selectedValue = playerSettings.streamListingMinSizeMb,
                onValueSelected = PlayerSettingsRepository::setStreamListingMinSizeMb,
                onDismiss = { sourceOptionDialog = null },
            )
            StreamSourceOption.MinSeeders -> StreamSourceOptionDialog(
                title = stringResource(Res.string.settings_streams_min_seeders_title),
                description = stringResource(Res.string.settings_streams_threshold_description),
                options = STREAM_LISTING_MIN_SEEDERS_VALUES.map { it to seedersLabel(it) },
                selectedValue = playerSettings.streamListingMinSeeders,
                onValueSelected = PlayerSettingsRepository::setStreamListingMinSeeders,
                onDismiss = { sourceOptionDialog = null },
            )
            StreamSourceOption.AutoPlayMaxSize -> StreamSourceOptionDialog(
                title = stringResource(Res.string.settings_streams_autoplay_max_size_title),
                description = stringResource(Res.string.settings_streams_autoplay_max_size_description),
                options = STREAM_AUTO_PLAY_MAX_SIZE_GB_VALUES.map { it to maxSizeLabel(it) },
                selectedValue = playerSettings.streamAutoPlayMaxSizeGb,
                onValueSelected = PlayerSettingsRepository::setStreamAutoPlayMaxSizeGb,
                onDismiss = { sourceOptionDialog = null },
            )
            null -> Unit
        }

        if (showBadgeImportDialog) {
            BadgeUrlManagerDialog(
                currentRules = currentRules,
                onDismiss = { showBadgeImportDialog = false },
            )
        }

        if (showBackgroundDialog && !isTablet) {
            StreamBackgroundModeDialog(
                selectedMode = currentSettings.backgroundMode,
                onModeSelected = { mode ->
                    StreamBadgeSettingsRepository.setBackgroundMode(mode)
                    showBackgroundDialog = false
                },
                onDismiss = { showBackgroundDialog = false },
            )
        }

        if (showBadgePositionDialog) {
            StreamBadgePositionDialog(
                selectedPlacement = currentSettings.badgePlacement,
                onPlacementSelected = { placement ->
                    StreamBadgeSettingsRepository.setBadgePlacement(placement)
                    showBadgePositionDialog = false
                },
                onDismiss = { showBadgePositionDialog = false },
            )
        }
    }
}

private enum class StreamSourceOption { MinResolution, MinSize, MinSeeders, AutoPlayMaxSize }

/** One choice out of a short list of values; picking one applies it and closes the dialog. */
@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun StreamSourceOptionDialog(
    title: String,
    description: String,
    options: List<Pair<Int, String>>,
    selectedValue: Int,
    onValueSelected: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    BasicAlertDialog(onDismissRequest = onDismiss) {
        SettingsDialogSurface(title = title) {
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.colors.textSecondary,
            )
            options.forEach { (value, label) ->
                Row(
                    modifier = Modifier.fillMaxWidth().selectable(
                        selected = value == selectedValue,
                        role = Role.RadioButton,
                        onClick = {
                            onValueSelected(value)
                            onDismiss()
                        },
                    ).padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(tokens.spacing.controlGap),
                ) {
                    RadioButton(selected = value == selectedValue, onClick = null)
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodyLarge,
                        color = tokens.colors.textPrimary,
                    )
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(Res.string.action_cancel), maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun streamBadgePlacementLabel(placement: StreamBadgePlacement): String =
    when (placement) {
        StreamBadgePlacement.TOP -> stringResource(Res.string.settings_stream_badge_position_top)
        StreamBadgePlacement.BOTTOM -> stringResource(Res.string.settings_stream_badge_position_bottom)
    }

@Composable
private fun streamBackgroundModeLabel(mode: StreamBackgroundMode): String = stringResource(
    when (mode) {
        StreamBackgroundMode.Cinematic -> Res.string.settings_meta_background_mode_cinematic
        StreamBackgroundMode.Normal -> Res.string.settings_meta_background_mode_normal
    },
)

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun StreamBackgroundModeDialog(
    selectedMode: StreamBackgroundMode,
    onModeSelected: (StreamBackgroundMode) -> Unit,
    onDismiss: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    BasicAlertDialog(onDismissRequest = onDismiss) {
        SettingsDialogSurface(title = stringResource(Res.string.settings_stream_background_title)) {
            Text(
                text = stringResource(Res.string.settings_stream_background_description),
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.colors.textSecondary,
            )
            StreamBackgroundMode.entries.forEach { mode ->
                Row(
                    modifier = Modifier.fillMaxWidth().selectable(
                        selected = mode == selectedMode,
                        role = Role.RadioButton,
                        onClick = { onModeSelected(mode) },
                    ).padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(tokens.spacing.controlGap),
                ) {
                    RadioButton(selected = mode == selectedMode, onClick = null)
                    Text(
                        text = streamBackgroundModeLabel(mode),
                        style = MaterialTheme.typography.bodyLarge,
                        color = tokens.colors.textPrimary,
                    )
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) {
                    Text(stringResource(Res.string.action_cancel), maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun badgeRulesPreview(rules: StreamBadgeRules): String {
    val normalizedRules = rules.normalized()
    return if (normalizedRules.hasImport) {
        stringResource(
            Res.string.settings_fusion_badges_summary,
            normalizedRules.imports.size,
            STREAM_BADGE_IMPORT_LIMIT,
            normalizedRules.enabledFilterCount,
        )
    } else {
        stringResource(Res.string.settings_fusion_badges_empty)
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun StreamBadgePositionDialog(
    selectedPlacement: StreamBadgePlacement,
    onPlacementSelected: (StreamBadgePlacement) -> Unit,
    onDismiss: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    BasicAlertDialog(onDismissRequest = onDismiss) {
        SettingsDialogSurface(title = stringResource(Res.string.settings_stream_badge_position_dialog_title)) {
            Text(
                text = stringResource(Res.string.settings_stream_badge_position_dialog_description),
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.colors.textSecondary,
            )
            StreamBadgePlacement.entries.forEach { placement ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(tokens.spacing.controlGap),
                ) {
                    RadioButton(
                        selected = placement == selectedPlacement,
                        onClick = { onPlacementSelected(placement) },
                    )
                    Text(
                        text = streamBadgePlacementLabel(placement),
                        style = MaterialTheme.typography.bodyLarge,
                        color = tokens.colors.textPrimary,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onDismiss) {
                    Text(text = stringResource(Res.string.action_cancel), maxLines = 1)
                }
            }
        }
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun BadgeUrlManagerDialog(
    currentRules: StreamBadgeRules,
    onDismiss: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val scope = rememberCoroutineScope()
    val imports = currentRules.normalized().imports
    var draftUrl by rememberSaveable { mutableStateOf("") }
    var errorMessage by rememberSaveable { mutableStateOf<String?>(null) }
    var isImporting by rememberSaveable { mutableStateOf(false) }
    var previewImport by remember { mutableStateOf<StreamBadgeImport?>(null) }

    BasicAlertDialog(onDismissRequest = onDismiss) {
        SettingsDialogSurface(title = stringResource(Res.string.settings_stream_badge_urls_title)) {
            Text(
                text = stringResource(Res.string.settings_stream_badge_urls_description, STREAM_BADGE_IMPORT_LIMIT),
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.colors.textSecondary,
            )
            OutlinedTextField(
                value = draftUrl,
                onValueChange = {
                    draftUrl = it
                    errorMessage = null
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .tvInitialFocus()
                    // TV: a disabled field (while importing) must not be a gate stop, or OK leaves the gate stuck in editing.
                    .then(if (TvMode.isTv) Modifier.focusProperties { canFocus = !isImporting } else Modifier)
                    .tvTextField(),
                label = { Text(stringResource(Res.string.settings_fusion_badge_url_label)) },
                singleLine = false,
                minLines = 2,
                maxLines = 4,
                enabled = !isImporting,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = tokens.colors.borderFocus.copy(alpha = tokens.opacity.strong),
                    unfocusedBorderColor = tokens.colors.borderDefault.copy(alpha = tokens.opacity.medium),
                    focusedContainerColor = tokens.colors.surface,
                    unfocusedContainerColor = tokens.colors.surface,
                    disabledContainerColor = tokens.colors.surface,
                ),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(tokens.spacing.controlGap, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(
                        Res.string.settings_fusion_badge_urls_imported,
                        imports.size,
                        STREAM_BADGE_IMPORT_LIMIT,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.colors.textMuted,
                    modifier = Modifier.weight(1f),
                )
                Button(
                    enabled = !isImporting && draftUrl.isNotBlank(),
                    onClick = {
                        scope.launch {
                            isImporting = true
                            errorMessage = null
                            when (val result = StreamBadgeSettingsRepository.importStreamBadgeRulesFromUrl(draftUrl)) {
                                is StreamBadgeImportResult.Success -> {
                                    draftUrl = ""
                                    isImporting = false
                                }
                                is StreamBadgeImportResult.Error -> {
                                    errorMessage = result.message
                                    isImporting = false
                                }
                            }
                        }
                    },
                ) {
                    if (isImporting) {
                        NuvioLoadingIndicator(
                            modifier = Modifier.size(tokens.icons.sm),
                            color = tokens.colors.onAccent,
                        )
                    } else {
                        Text(text = stringResource(Res.string.action_import), maxLines = 1)
                    }
                }
            }
            errorMessage?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.colors.danger,
                )
            }

            if (imports.isEmpty()) {
                Text(
                    text = stringResource(Res.string.settings_fusion_badges_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.colors.textMuted,
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 300.dp),
                    verticalArrangement = Arrangement.spacedBy(tokens.spacing.controlGap),
                ) {
                    items(
                        items = imports,
                        key = { import -> import.sourceUrl },
                    ) { import ->
                        BadgeUrlRow(
                            import = import,
                            showActiveChoice = imports.size > 1,
                            enabled = !isImporting,
                            onActivate = {
                                StreamBadgeSettingsRepository.setActiveStreamBadgeRulesSource(import.sourceUrl)
                            },
                            onPreview = { previewImport = import },
                            onDelete = {
                                StreamBadgeSettingsRepository.deleteStreamBadgeRulesSource(import.sourceUrl)
                                if (previewImport?.sourceUrl.equals(import.sourceUrl, ignoreCase = true)) {
                                    previewImport = null
                                }
                            },
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(tokens.spacing.controlGap, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    enabled = !isImporting,
                    onClick = onDismiss,
                ) {
                    Text(text = stringResource(Res.string.action_cancel), maxLines = 1)
                }
            }
        }
    }

    previewImport?.let { import ->
        BadgePreviewDialog(
            import = import,
            onDismiss = { previewImport = null },
        )
    }
}

@Composable
private fun BadgeUrlRow(
    import: StreamBadgeImport,
    showActiveChoice: Boolean,
    enabled: Boolean,
    onActivate: () -> Unit,
    onPreview: () -> Unit,
    onDelete: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val containerColor = if (import.isActive) {
        tokens.colors.overlaySelected
    } else {
        tokens.colors.surfaceCard
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = tokens.shapes.compactCard,
        color = containerColor,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = NuvioTokens.Space.s12, vertical = NuvioTokens.Space.s10),
            verticalArrangement = Arrangement.spacedBy(tokens.spacing.controlGap),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(tokens.spacing.controlGap),
            ) {
                if (showActiveChoice) {
                    RadioButton(
                        selected = import.isActive,
                        onClick = onActivate,
                        enabled = enabled,
                    )
                }
                Text(
                    text = import.sourceUrl,
                    style = MaterialTheme.typography.bodyMedium,
                    color = tokens.colors.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(tokens.spacing.controlGap, Alignment.End),
            ) {
                val status = if (import.isActive) {
                    stringResource(Res.string.settings_fusion_badge_url_active)
                } else {
                    stringResource(Res.string.settings_fusion_badge_url_inactive)
                }
                Text(
                    text = stringResource(
                        Res.string.settings_fusion_badge_url_status_summary,
                        status,
                        import.enabledFilterCount,
                        import.groups.size,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.colors.textMuted,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    enabled = enabled,
                    onClick = onPreview,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Visibility,
                        contentDescription = null,
                        modifier = Modifier.size(tokens.icons.sm),
                    )
                    Spacer(modifier = Modifier.width(NuvioTokens.Space.s4))
                    Text(text = stringResource(Res.string.settings_fusion_badge_preview_action), maxLines = 1)
                }
                IconButton(
                    enabled = enabled,
                    onClick = onDelete,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Delete,
                        contentDescription = stringResource(Res.string.action_delete),
                    )
                }
            }
        }
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
private fun BadgePreviewDialog(
    import: StreamBadgeImport,
    onDismiss: () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    val sections = badgePreviewSections(import)
    val badgeCount = sections.sumOf { it.filters.size }

    BasicAlertDialog(onDismissRequest = onDismiss) {
        SettingsDialogSurface(title = stringResource(Res.string.settings_fusion_badge_preview_title)) {
            Text(
                text = import.sourceUrl,
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.colors.textSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringResource(Res.string.settings_fusion_badge_preview_count, badgeCount),
                style = MaterialTheme.typography.bodySmall,
                color = tokens.colors.textMuted,
            )
            if (sections.isEmpty()) {
                Text(
                    text = stringResource(Res.string.settings_fusion_badge_preview_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.colors.textMuted,
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp),
                    verticalArrangement = Arrangement.spacedBy(tokens.spacing.railGap),
                ) {
                    items(
                        items = sections,
                        key = { section -> section.id },
                    ) { section ->
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(tokens.spacing.controlGap),
                        ) {
                            Text(
                                text = section.title,
                                style = MaterialTheme.typography.labelLarge,
                                color = tokens.colors.textPrimary,
                                fontWeight = FontWeight.SemiBold,
                            )
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s5),
                                verticalArrangement = Arrangement.spacedBy(NuvioTokens.Space.s5),
                            ) {
                                section.filters.forEach { filter ->
                                    StreamBadgeChip(
                                        imageURL = filter.imageURL,
                                        name = filter.name,
                                        tagColor = filter.tagColor,
                                        tagStyle = filter.tagStyle,
                                        borderColor = filter.borderColor,
                                        size = StreamBadgeChipSize.PREVIEW,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onDismiss) {
                    Text(text = stringResource(Res.string.action_close), maxLines = 1)
                }
            }
        }
    }
}

private data class BadgePreviewSection(
    val id: String,
    val title: String,
    val filters: List<StreamBadgeFilter>,
)

@Composable
private fun badgePreviewSections(import: StreamBadgeImport): List<BadgePreviewSection> {
    val filters = import.filters.filter { it.imageURL.isNotBlank() }
    if (filters.isEmpty()) return emptyList()

    val filtersByGroupId = filters.groupBy { it.groupId }
    val usedGroupIds = mutableSetOf<String>()
    val sections = mutableListOf<BadgePreviewSection>()
    import.groups.forEachIndexed { index, group ->
        val groupFilters = filtersByGroupId[group.id].orEmpty()
        if (groupFilters.isNotEmpty()) {
            usedGroupIds += group.id
            val fallbackTitle = stringResource(Res.string.settings_fusion_badge_group_title, index + 1)
            sections += BadgePreviewSection(
                id = group.id.ifBlank { "group-$index" },
                title = group.name.ifBlank { fallbackTitle },
                filters = groupFilters,
            )
        }
    }

    val ungroupedFilters = filters.filter { it.groupId !in usedGroupIds }
    if (ungroupedFilters.isNotEmpty()) {
        sections += BadgePreviewSection(
            id = "other",
            title = stringResource(Res.string.settings_fusion_badge_other_group_title),
            filters = ungroupedFilters,
        )
    }
    return sections
}
