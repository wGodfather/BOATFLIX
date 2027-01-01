package com.nuvio.app.features.watched

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.i18n.localizedMonthName
import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import com.nuvio.app.core.time.isoEpochDay
import com.nuvio.app.core.ui.NuvioAsyncImage
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.ui.NuvioSectionLabel
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.tvFocusMemory
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.home.components.HomeEmptyStateCard
import com.nuvio.app.features.library.LibraryItem
import com.nuvio.app.features.library.LibraryRepository
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.calendar_day_date
import nuvio.composeapp.generated.resources.compose_player_episode_code_episode_only
import nuvio.composeapp.generated.resources.compose_player_episode_code_full
import nuvio.composeapp.generated.resources.cw_airs_today_short
import nuvio.composeapp.generated.resources.v151_dat_day_with_year
import nuvio.composeapp.generated.resources.v151_dat_episode_count
import nuvio.composeapp.generated.resources.v151_dat_episode_range
import nuvio.composeapp.generated.resources.v151_dat_history_empty_message
import nuvio.composeapp.generated.resources.v151_dat_history_empty_title
import nuvio.composeapp.generated.resources.v151_dat_percent_watched
import nuvio.composeapp.generated.resources.v151_dat_yesterday
import org.jetbrains.compose.resources.stringResource

private val HistoryRowMaxWidth = 840.dp

/** The rows shown last, per profile: a screen that comes back needs them in its first frame to find its place again. */
private var lastHistory: Pair<Int, List<WatchHistoryDay>>? = null

/** The "recently watched" list for the library's lazy column; [onOpen] gets the title of the clicked row. */
@Composable
internal fun rememberWatchHistoryContent(onOpen: (LibraryItem) -> Unit): LazyListScope.() -> Unit {
    val progressUiState by remember {
        WatchProgressRepository.ensureLoaded()
        WatchProgressRepository.uiState
    }.collectAsStateWithLifecycle()
    val watchedUiState by remember {
        WatchedRepository.ensureLoaded()
        WatchedRepository.uiState
    }.collectAsStateWithLifecycle()
    val libraryUiState by LibraryRepository.uiState.collectAsStateWithLifecycle()
    val profileId = ProfileRepository.activeProfileId
    val days by produceState(
        lastHistory?.takeIf { it.first == profileId }?.second,
        profileId,
        progressUiState.entries,
        watchedUiState.items,
        libraryUiState.items,
    ) {
        value = withContext(Dispatchers.Default) {
            buildWatchHistory(
                progressEntries = progressUiState.entries,
                watchedItems = watchedUiState.items,
                libraryItems = libraryUiState.items,
                localDateOf = EpisodeReleaseDatePlatform::localIsoDateAtEpochMs,
            )
        }.also { lastHistory = profileId to it }
    }
    return { watchHistoryItems(days, onOpen) }
}

internal fun LazyListScope.watchHistoryItems(
    days: List<WatchHistoryDay>?,
    onOpen: (LibraryItem) -> Unit,
) {
    if (days == null) {
        item(key = "history-loading") {
            Box(Modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) {
                NuvioLoadingIndicator()
            }
        }
        return
    }
    if (days.isEmpty()) {
        item(key = "history-empty") {
            HomeEmptyStateCard(
                modifier = Modifier.padding(horizontal = 16.dp),
                title = stringResource(Res.string.v151_dat_history_empty_title),
                message = stringResource(Res.string.v151_dat_history_empty_message),
            )
        }
        return
    }
    days.forEach { day ->
        item(key = "history-day:${day.dateIso}") {
            NuvioSectionLabel(
                text = historyDayLabel(day.dateIso),
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
        items(
            items = day.entries,
            key = { entry -> "history-entry:${day.dateIso}:${entry.contentId}" },
        ) { entry ->
            WatchHistoryRow(
                entry = entry,
                onOpen = onOpen,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
    }
}

@Composable
private fun historyDayLabel(dateIso: String): String {
    val todayIso = CurrentDateProvider.todayIsoDate()
    return when (isoEpochDay(todayIso) - isoEpochDay(dateIso)) {
        0L -> stringResource(Res.string.cw_airs_today_short)
        1L -> stringResource(Res.string.v151_dat_yesterday)
        else -> {
            val day = stringResource(
                Res.string.calendar_day_date,
                localizedMonthName(dateIso.substring(5, 7).toInt()),
                dateIso.substring(8, 10).toInt(),
            )
            val year = dateIso.substring(0, 4)
            if (todayIso.startsWith(year)) {
                day
            } else {
                stringResource(Res.string.v151_dat_day_with_year, day, year.toInt())
            }
        }
    }
}

@Composable
private fun WatchHistoryRow(
    entry: WatchHistoryEntry,
    onOpen: (LibraryItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = MaterialTheme.nuvio
    val loaded by produceState<WatchHistoryTitles.Title?>(null, entry.contentType, entry.contentId) {
        value = if (entry.title == null || entry.poster == null) {
            WatchHistoryTitles.load(entry.contentType, entry.contentId)
        } else {
            null
        }
    }
    val title = entry.title ?: loaded?.name ?: entry.contentId
    val poster = entry.poster ?: loaded?.poster
    val details = listOfNotNull(
        historyEpisodesLabel(entry.episodes),
        entry.percentWatched?.let { percent -> stringResource(Res.string.v151_dat_percent_watched, percent) },
    ).joinToString(" • ")

    Surface(
        modifier = modifier
            .widthIn(max = HistoryRowMaxWidth)
            .fillMaxWidth()
            .clip(tokens.shapes.compactCard)
            .tvFocusMemory()
            .clickable {
                onOpen(
                    LibraryItem(
                        id = entry.contentId,
                        type = entry.contentType,
                        name = title,
                        poster = poster,
                        savedAtEpochMs = entry.watchedAtEpochMs,
                    ),
                )
            },
        color = tokens.colors.surface,
        shape = tokens.shapes.compactCard,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(tokens.spacing.cardPaddingCompact),
            horizontalArrangement = Arrangement.spacedBy(tokens.spacing.cardPaddingCompact),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(width = 48.dp, height = 72.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(tokens.colors.surfaceElevated),
            ) {
                if (!poster.isNullOrBlank()) {
                    NuvioAsyncImage(
                        model = poster,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = tokens.colors.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (details.isNotEmpty()) {
                    Text(
                        text = details,
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun historyEpisodesLabel(episodes: List<WatchHistoryEpisode>): String? = when {
    episodes.isEmpty() -> null
    episodes.size == 1 -> historyEpisodeCode(episodes.first())
    isEpisodeRun(episodes) -> stringResource(
        Res.string.v151_dat_episode_range,
        historyEpisodeCode(episodes.first()),
        historyEpisodeCode(episodes.last()),
    )
    else -> stringResource(Res.string.v151_dat_episode_count, episodes.size)
}

@Composable
private fun historyEpisodeCode(episode: WatchHistoryEpisode): String =
    if (episode.season != null) {
        stringResource(Res.string.compose_player_episode_code_full, episode.season, episode.episode)
    } else {
        stringResource(Res.string.compose_player_episode_code_episode_only, episode.episode)
    }

/** Names and posters of titles this device knows only by id, loaded for the rows on screen and kept for this run. */
private object WatchHistoryTitles {
    data class Title(val name: String?, val poster: String?)

    private const val MAX_ENTRIES = 400
    private val lock = SynchronizedObject()
    private val titles = LinkedHashMap<String, Title>()
    private val requests = Semaphore(2)

    suspend fun load(type: String, id: String): Title? {
        val key = "$type:$id"
        synchronized(lock) { titles[key] }?.let { return it }
        val meta = try {
            MetaDetailsRepository.peek(type, id)
                ?: requests.withPermit { MetaDetailsRepository.fetch(type = type, id = id, cacheResult = false) }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Throwable) {
            null
        } ?: return null
        val title = Title(
            name = meta.name.takeIf(String::isNotBlank),
            poster = meta.poster?.takeIf(String::isNotBlank),
        )
        synchronized(lock) {
            if (titles.size >= MAX_ENTRIES) titles.remove(titles.keys.first())
            titles[key] = title
        }
        return title
    }
}
