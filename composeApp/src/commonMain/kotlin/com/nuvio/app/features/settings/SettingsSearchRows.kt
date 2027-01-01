package com.nuvio.app.features.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.core.build.TrailerPlaybackMode
import com.nuvio.app.features.p2p.P2pSettingsRepository
import com.nuvio.app.isDesktop
import com.nuvio.app.isIos
import com.nuvio.app.isWindows
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

internal class SettingsSearchRow(
    val page: SettingsPage,
    val key: String,
    val title: StringResource,
    val description: StringResource?,
    val section: StringResource?,
    val icon: ImageVector,
)

/**
 * Settings that have a row on their page but no entry of their own in [settingsSearchEntries]. Each row is listed
 * only on the platforms where its page shows it, so a result never leads to a setting that cannot exist there.
 */
internal fun additionalSettingsSearchRows(): List<SettingsSearchRow> = buildList {
    fun playback(key: String, title: StringResource, description: StringResource?, section: StringResource) {
        add(SettingsSearchRow(SettingsPage.Playback, "playback-$key", title, description, section, Icons.Rounded.PlayArrow))
    }

    if (P2pSettingsRepository.isVisible) {
        val p2p = Res.string.settings_playback_section_p2p
        playback("p2p", Res.string.settings_p2p_title, Res.string.settings_p2p_subtitle, p2p)
        playback("p2p-upload", Res.string.settings_p2p_upload_title, Res.string.settings_p2p_upload_subtitle, p2p)
        playback("p2p-stats", Res.string.settings_p2p_hide_stats_title, Res.string.settings_p2p_hide_stats_subtitle, p2p)
        if (!isDesktop) {
            playback("p2p-profile", Res.string.settings_p2p_profile_title, null, p2p)
            playback("p2p-cache-size", Res.string.settings_p2p_cache_size_title, null, p2p)
            playback("p2p-clear-cache", Res.string.settings_p2p_clear_cache_title, null, p2p)
        }
        if (!isDesktop && !isIos) {
            val metered = Res.string.settings_p2p_metered_section
            playback("p2p-metered-upload", Res.string.settings_p2p_metered_upload_title, Res.string.settings_p2p_metered_upload_subtitle, metered)
            playback("p2p-metered-warn", Res.string.settings_p2p_metered_warn_title, Res.string.settings_p2p_metered_warn_subtitle, metered)
        }
    }

    val player = Res.string.settings_playback_section_player
    playback("loading-status", Res.string.playback_show_loading_status, Res.string.playback_show_loading_status_sub, player)
    playback("content-warnings", Res.string.settings_playback_parental_guide, Res.string.settings_playback_parental_guide_description, player)
    if (AppFeaturePolicy.externalPlayerSupported) {
        if (!isIos) {
            playback("external-subtitles", Res.string.settings_playback_external_player_forward_subtitles, Res.string.settings_playback_external_player_forward_subtitles_description, player)
        }
        playback("external-skip-times", Res.string.settings_playback_external_player_send_skip_segments, Res.string.settings_playback_external_player_send_skip_segments_description, player)
    }

    val subtitleAudio = Res.string.settings_playback_section_subtitle_audio
    playback("subtitle-sdh", Res.string.settings_playback_subtitle_strip_sdh, Res.string.settings_playback_subtitle_strip_sdh_description, subtitleAudio)
    playback("subtitle-forced", Res.string.settings_playback_subtitle_use_forced, Res.string.settings_playback_subtitle_use_forced_description, subtitleAudio)
    playback("subtitle-preferred-only", Res.string.settings_playback_subtitle_show_preferred_only, Res.string.settings_playback_subtitle_show_preferred_only_description, subtitleAudio)

    val subtitleLook = Res.string.settings_playback_section_subtitle_rendering
    playback("subtitle-size", Res.string.settings_playback_subtitle_size, null, subtitleLook)
    playback("subtitle-offset", Res.string.settings_playback_subtitle_vertical_offset, null, subtitleLook)
    playback("subtitle-bold", Res.string.settings_playback_subtitle_bold, Res.string.settings_playback_subtitle_bold_description, subtitleLook)
    playback("subtitle-text-color", Res.string.settings_playback_subtitle_text_color, null, subtitleLook)
    playback("subtitle-background-color", Res.string.settings_playback_subtitle_background_color, null, subtitleLook)
    playback("subtitle-outline", Res.string.settings_playback_subtitle_outline, Res.string.settings_playback_subtitle_outline_description, subtitleLook)
    playback("subtitle-outline-color", Res.string.settings_playback_subtitle_outline_color, null, subtitleLook)

    if (!isDesktop && !isIos) {
        val decoder = Res.string.settings_playback_section_decoder
        playback("engine", Res.string.settings_playback_engine, null, decoder)
        playback("libmpv-output", Res.string.settings_playback_libmpv_video_output, null, decoder)
        playback("libmpv-hardware", Res.string.settings_playback_libmpv_hardware_decoding, Res.string.settings_playback_libmpv_hardware_decoding_description, decoder)
        playback("libmpv-yuv420p", Res.string.settings_playback_libmpv_yuv420p, Res.string.settings_playback_libmpv_yuv420p_description, decoder)
    }
    if (isWindows) {
        playback("rtx", Res.string.settings_playback_nvidia_rtx_super_resolution, Res.string.settings_playback_nvidia_rtx_super_resolution_desc, Res.string.settings_playback_nvidia_rtx_video_section)
    }
    playback("auto-skip", Res.string.settings_playback_auto_skip_segments, null, Res.string.settings_playback_section_skip_segments)
    val nextEpisode = Res.string.settings_playback_section_next_episode
    playback("next-fallback", Res.string.settings_playback_auto_play_next_episode_fallback, Res.string.settings_playback_auto_play_next_episode_fallback_description, nextEpisode)
    playback("reuse-binge", Res.string.settings_playback_reuse_binge_group, Res.string.settings_playback_reuse_binge_group_description, nextEpisode)

    val display = Res.string.settings_appearance_section_display
    if (isDesktop) {
        add(SettingsSearchRow(SettingsPage.Appearance, "interface-scale", Res.string.v151_set_scale_title, Res.string.v151_set_scale_description, display, Icons.Rounded.Palette))
        add(SettingsSearchRow(SettingsPage.Appearance, "desktop-navigation", Res.string.settings_appearance_desktop_navigation, null, display, Icons.Rounded.Palette))
        if (AppFeaturePolicy.trailerPlaybackMode == TrailerPlaybackMode.IN_APP) add(SettingsSearchRow(SettingsPage.HoverPreview, "hover-preview-trailer", Res.string.settings_hover_preview_trailer_enabled, Res.string.settings_hover_preview_trailer_enabled_description, Res.string.settings_hover_preview_section_trailer, Icons.Rounded.Tune))
    }
    if (AppIconPlatform.isSupported) {
        add(SettingsSearchRow(SettingsPage.Appearance, "app-icon", Res.string.settings_appearance_app_icon, null, display, Icons.Rounded.Palette))
    }
    add(SettingsSearchRow(SettingsPage.ContinueWatching, "continue-watching-sort", Res.string.settings_continue_watching_sort_mode_title, null, Res.string.settings_continue_watching_section_sort_order, Icons.Rounded.Style))
    add(SettingsSearchRow(SettingsPage.Debrid, "connected-services", Res.string.compose_settings_page_debrid, Res.string.settings_integrations_debrid_description, Res.string.settings_integrations_section_title, Icons.Rounded.Link))
    if (com.nuvio.app.core.diagnostics.DiagnosticsExport.isSupported) {
        add(SettingsSearchRow(SettingsPage.Advanced, "delete-logs", Res.string.v151_sec_logs_title, Res.string.v151_sec_logs_description, Res.string.settings_advanced_section_logs, Icons.Rounded.Tune))
    }
    if (DiscordRichPresenceRepository.isSupported) {
        add(SettingsSearchRow(SettingsPage.Advanced, "discord", Res.string.settings_advanced_discord_rich_presence, Res.string.settings_advanced_discord_rich_presence_description, Res.string.settings_advanced_section_discord, Icons.Rounded.Tune))
    }
}

@Composable
internal fun SettingsSearchRow.toEntry(): SettingsSearchEntry = SettingsSearchEntry(
    key = key,
    title = stringResource(title),
    description = description?.let { stringResource(it) }.orEmpty(),
    page = stringResource(page.titleRes),
    section = section?.let { stringResource(it) }.orEmpty(),
    category = stringResource(page.category.labelRes),
    icon = icon,
    target = SettingsSearchTarget.Page(page),
)
