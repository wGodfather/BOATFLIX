package com.nuvio.app.features.player.desktop

import java.text.NumberFormat
import java.util.Locale
import kotlinx.coroutines.runBlocking
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.player_torrent_peer_info
import nuvio.composeapp.generated.resources.v151_dsk_audio_track
import nuvio.composeapp.generated.resources.v151_dsk_buffering
import nuvio.composeapp.generated.resources.v151_dsk_check_times
import nuvio.composeapp.generated.resources.v151_dsk_episode
import nuvio.composeapp.generated.resources.v151_dsk_fullscreen_enter
import nuvio.composeapp.generated.resources.v151_dsk_fullscreen_exit
import nuvio.composeapp.generated.resources.v151_dsk_loading_streams
import nuvio.composeapp.generated.resources.v151_dsk_loading_subtitles
import nuvio.composeapp.generated.resources.v151_dsk_mute
import nuvio.composeapp.generated.resources.v151_dsk_normal_speed
import nuvio.composeapp.generated.resources.v151_dsk_stream
import nuvio.composeapp.generated.resources.v151_dsk_unknown_language
import nuvio.composeapp.generated.resources.v151_dsk_unmute
import nuvio.composeapp.generated.resources.v151_dsk_volume_boosted
import nuvio.composeapp.generated.resources.v151_dsk_window_busy
import nuvio.composeapp.generated.resources.v151_dsk_window_failed
import nuvio.composeapp.generated.resources.v151_dsk_window_failed_linux
import nuvio.composeapp.generated.resources.v151_dsk_window_stuck
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString

/**
 * Texts only the HTML panel shows. [labels] goes to controls.js under its state names; [buffering] and [peers] are
 * filled in here (`%s`, `{seeds}`, `{peers}`).
 */
internal data class DesktopPanelTexts(
    val labels: Map<String, String> = emptyMap(),
    val buffering: String = "%s",
    val peers: String = "",
)

/** Without the resources the page keeps its built-in English texts. */
internal fun loadDesktopPanelTexts(): DesktopPanelTexts = runCatching {
    runBlocking {
        DesktopPanelTexts(
            labels = mapOf(
                "uiLanguage" to Locale.getDefault().toLanguageTag(),
                "loadingSubtitlesLabel" to getString(Res.string.v151_dsk_loading_subtitles),
                "loadingStreamsLabel" to getString(Res.string.v151_dsk_loading_streams),
                "enterFullscreenLabel" to getString(Res.string.v151_dsk_fullscreen_enter),
                "exitFullscreenLabel" to getString(Res.string.v151_dsk_fullscreen_exit),
                "muteLabel" to getString(Res.string.v151_dsk_mute),
                "unmuteLabel" to getString(Res.string.v151_dsk_unmute),
                "boostedLabel" to getString(Res.string.v151_dsk_volume_boosted),
                "normalSpeedLabel" to getString(Res.string.v151_dsk_normal_speed),
                "audioTrackLabelFormat" to getString(Res.string.v151_dsk_audio_track, "%s"),
                "unknownLanguageLabel" to getString(Res.string.v151_dsk_unknown_language),
                "streamLabel" to getString(Res.string.v151_dsk_stream),
                "episodeLabel" to getString(Res.string.v151_dsk_episode),
                "checkTimesLabel" to getString(Res.string.v151_dsk_check_times),
            ),
            buffering = getString(Res.string.v151_dsk_buffering, "%s"),
            peers = getString(Res.string.player_torrent_peer_info, "{seeds}", "{peers}"),
        )
    }
}.getOrDefault(DesktopPanelTexts())

/** "Arabelleğe alınıyor… %45 · 2.3 MB/s · 9 seed · 48 eş"; [speed] and the swarm are left out when null. */
internal fun DesktopPanelTexts.bufferingText(
    fraction: Float,
    speed: String?,
    seeds: Int?,
    peerCount: Int?,
    locale: Locale = Locale.getDefault(),
): String {
    val percent = NumberFormat.getPercentInstance(locale).format(fraction.coerceIn(0f, 1f).toDouble())
    val swarm = if (seeds != null && peerCount != null) {
        peers.replace("{seeds}", seeds.toString()).replace("{peers}", peerCount.toString())
    } else {
        null
    }
    return buffering.replace("%s", listOfNotNull(percent, speed, swarm?.takeIf(String::isNotBlank)).joinToString(" · "))
}

/** What the viewer reads when there is no player window; the technical reason goes to the log. */
internal enum class PlayerWindowProblem(private val resource: StringResource, private val fallback: String) {
    NotCreated(
        if (DesktopHostOs.current == DesktopHostOs.WINDOWS) Res.string.v151_dsk_window_failed else Res.string.v151_dsk_window_failed_linux,
        "The player window could not open.",
    ),
    Busy(Res.string.v151_dsk_window_busy, "The previous player is still closing. Try again in a few seconds."),
    Stuck(Res.string.v151_dsk_window_stuck, "The player could not close. Close BOATFLIX and open it again.");

    fun text(): String = runCatching { runBlocking { getString(resource) } }.getOrDefault(fallback)
}
