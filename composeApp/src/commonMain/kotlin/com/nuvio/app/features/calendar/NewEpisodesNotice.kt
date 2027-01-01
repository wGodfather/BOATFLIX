package com.nuvio.app.features.calendar

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.features.library.LibraryRepository
import com.nuvio.app.features.notifications.EpisodeReleaseNotificationsRepository
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import com.nuvio.app.isDesktop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.compose_player_episode_code_episode_only
import nuvio.composeapp.generated.resources.compose_player_episode_code_full
import nuvio.composeapp.generated.resources.v151_dat_new_episode
import nuvio.composeapp.generated.resources.v151_dat_new_episodes
import nuvio.composeapp.generated.resources.v151_dat_open_calendar
import org.jetbrains.compose.resources.getString

// Home and its rows load first; the notice can wait.
private const val START_DELAY_MS = 8_000L
private const val LIBRARY_TIMEOUT_MS = 15_000L
private const val CALENDAR_TIMEOUT_MS = 90_000L
private const val NOTICE_DURATION_MS = 9_000L
private const val DAY_MS = 24L * 60L * 60L * 1_000L

/**
 * Windows and Linux have no episode notifications, so the app says once a day after the start whether
 * shows the viewer follows have new episodes. Nothing new, nothing shown. Pass [enabled] false while a
 * video plays: the check then waits for the next time Home is free.
 */
@Composable
internal fun NewEpisodesNoticeEffect(enabled: Boolean, onOpenCalendar: () -> Unit) {
    if (!isDesktop) return
    val openCalendar by rememberUpdatedState(onOpenCalendar)
    val profileState by ProfileRepository.state.collectAsStateWithLifecycle()
    val profileId = profileState.activeProfile?.profileIndex
    LaunchedEffect(enabled, profileId) {
        if (!enabled || profileId == null) return@LaunchedEffect
        delay(START_DELAY_MS)
        val episodes = findNewEpisodes(profileId)
        if (episodes.isEmpty()) return@LaunchedEffect
        NuvioToastController.show(
            message = newEpisodesMessage(episodes),
            durationMillis = NOTICE_DURATION_MS,
            actionLabel = getString(Res.string.v151_dat_open_calendar),
            onAction = { openCalendar() },
        )
    }
}

/** Call from the main thread ([CalendarRepository.load]). */
private suspend fun findNewEpisodes(profileId: Int): List<CalendarEpisode> {
    val nowEpochMs = EpisodeReleaseDatePlatform.nowEpochMs()
    val lastCheckEpochMs = EpisodeReleaseNotificationsRepository.lastNewEpisodesCheckEpochMs()
    if (!isNewEpisodesCheckDue(lastCheckEpochMs, nowEpochMs)) return emptyList()

    withContext(Dispatchers.Default) {
        LibraryRepository.ensureLoaded()
        WatchProgressRepository.ensureLoaded()
        WatchedRepository.ensureLoaded()
    }
    val library = withTimeoutOrNull(LIBRARY_TIMEOUT_MS) {
        LibraryRepository.uiState.first { state -> state.isLoaded }
    } ?: return emptyList()
    val progress = WatchProgressRepository.uiState.value
    val series = withContext(Dispatchers.Default) {
        selectCalendarSeries(
            libraryItems = library.items,
            progressEntries = progress.entries,
            hiddenProgressContentIds = progress.hiddenContentIds,
        )
    }
    if (series.isEmpty()) return emptyList()

    CalendarRepository.load(series)
    val calendar = withTimeoutOrNull(CALENDAR_TIMEOUT_MS) {
        CalendarRepository.uiState.first { state -> state.hasLoaded && !state.isLoading }
    } ?: return emptyList()
    // Offline: look again at the next start instead of skipping a day.
    if (calendar.allSeriesFailed || ProfileRepository.activeProfileId != profileId) return emptyList()

    EpisodeReleaseNotificationsRepository.recordNewEpisodesCheck(profileId, nowEpochMs)
    return newEpisodesSince(
        episodes = calendar.episodes,
        lastCheckEpochMs = lastCheckEpochMs,
        nowEpochMs = nowEpochMs,
        isWatched = { episode ->
            WatchedRepository.isWatched(
                id = episode.seriesId,
                type = episode.seriesType,
                season = episode.season,
                episode = episode.episode,
            )
        },
    )
}

private suspend fun newEpisodesMessage(episodes: List<CalendarEpisode>): String {
    val single = episodes.singleOrNull()
        ?: return getString(Res.string.v151_dat_new_episodes, episodes.size)
    val season = single.season
    val episode = single.episode
    val code = when {
        season != null && episode != null -> getString(Res.string.compose_player_episode_code_full, season, episode)
        episode != null -> getString(Res.string.compose_player_episode_code_episode_only, episode)
        else -> ""
    }
    return getString(Res.string.v151_dat_new_episode, single.seriesName, code).trim()
}

/** At most one check per calendar day of the viewer. */
internal fun isNewEpisodesCheckDue(
    lastCheckEpochMs: Long,
    nowEpochMs: Long,
    localDateOf: (Long) -> String? = EpisodeReleaseDatePlatform::localIsoDateAtEpochMs,
): Boolean = lastCheckEpochMs <= 0L || localDateOf(lastCheckEpochMs) != localDateOf(nowEpochMs)

/**
 * Unwatched episodes released after the last check: a day back on the first one, and never more than
 * [CalendarPastDays], so that a long break does not end in a long list.
 */
internal fun newEpisodesSince(
    episodes: List<CalendarEpisode>,
    lastCheckEpochMs: Long,
    nowEpochMs: Long,
    isWatched: (CalendarEpisode) -> Boolean,
): List<CalendarEpisode> {
    val sinceEpochMs = if (lastCheckEpochMs <= 0L) {
        nowEpochMs - DAY_MS
    } else {
        maxOf(lastCheckEpochMs, nowEpochMs - CalendarPastDays * DAY_MS)
    }
    return episodes
        .filter { episode ->
            val releaseEpochMs = episode.releaseEpochMs ?: return@filter false
            releaseEpochMs > sinceEpochMs && releaseEpochMs <= nowEpochMs && !isWatched(episode)
        }
        .distinctBy { episode -> Triple(episode.contentKey, episode.season, episode.episode) }
}
