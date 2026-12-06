package com.nuvio.app.features.calendar

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.i18n.localizedMonthName
import com.nuvio.app.core.time.EpisodeReleaseDatePlatform
import com.nuvio.app.core.ui.NuvioAsyncImage
import com.nuvio.app.core.ui.NuvioLoadingIndicator
import com.nuvio.app.core.ui.NuvioPrimaryButton
import com.nuvio.app.core.ui.NuvioScreen
import com.nuvio.app.core.ui.NuvioScreenHeader
import com.nuvio.app.core.ui.NuvioSectionLabel
import com.nuvio.app.core.ui.NuvioSurfaceCard
import com.nuvio.app.core.ui.TvMode
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.tvInitialFocus
import com.nuvio.app.features.home.components.HomeEmptyStateCard
import com.nuvio.app.features.library.LibraryRepository
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

private val CalendarRowMaxWidth = 840.dp

@Composable
fun CalendarScreen(
    onBack: () -> Unit,
    onSeriesClick: (type: String, id: String, title: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val libraryUiState by remember {
        LibraryRepository.ensureLoaded()
        LibraryRepository.uiState
    }.collectAsStateWithLifecycle()
    val progressUiState by remember {
        WatchProgressRepository.ensureLoaded()
        WatchProgressRepository.uiState
    }.collectAsStateWithLifecycle()
    val calendarUiState by CalendarRepository.uiState.collectAsStateWithLifecycle()

    val series = remember(libraryUiState.items, progressUiState.entries, progressUiState.hiddenContentIds) {
        selectCalendarSeries(
            libraryItems = libraryUiState.items,
            progressEntries = progressUiState.entries,
            hiddenProgressContentIds = progressUiState.hiddenContentIds,
        )
    }
    // Reload when the set of followed series changes, not when only their order does.
    val seriesSetKey = remember(series) { series.map { it.key }.sorted().joinToString("|") }
    val libraryReady = libraryUiState.isLoaded || !libraryUiState.isLoading
    LaunchedEffect(libraryReady, seriesSetKey) {
        if (libraryReady) CalendarRepository.load(series)
    }

    val days = remember(calendarUiState.episodes) {
        buildCalendarDays(
            episodes = calendarUiState.episodes,
            todayIsoDate = CurrentDateProvider.todayIsoDate(),
            nowEpochMs = EpisodeReleaseDatePlatform.nowEpochMs(),
        )
    }
    val showLoading = !libraryReady || (!calendarUiState.hasLoaded && days.isEmpty())
    val showError = !showLoading && calendarUiState.allSeriesFailed

    // TV: put the remote on the first row once. Modifier.tvInitialFocus is not used on the row
    // because a lazy row re-requests focus each time it scrolls back into composition.
    val firstEntryKey = days.firstOrNull()?.entries?.firstOrNull()?.key
    val firstRowFocus = remember { FocusRequester() }
    var initialFocusPlaced by remember { mutableStateOf(false) }
    if (TvMode.isTv) {
        LaunchedEffect(firstEntryKey != null) {
            if (firstEntryKey != null && !initialFocusPlaced) {
                withFrameNanos { }
                initialFocusPlaced = runCatching { firstRowFocus.requestFocus() }.isSuccess
            }
        }
    }

    NuvioScreen(modifier = modifier) {
        stickyHeader {
            NuvioScreenHeader(
                title = stringResource(Res.string.calendar_title),
                onBack = onBack,
            ) {
                IconButton(
                    onClick = { CalendarRepository.load(series, forceRefresh = true) },
                    enabled = !calendarUiState.isLoading,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = stringResource(Res.string.calendar_refresh),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        when {
            showLoading -> item(key = "calendar-loading") {
                CalendarLoadingRow()
            }

            showError -> item(key = "calendar-error") {
                NuvioSurfaceCard {
                    Text(
                        text = stringResource(Res.string.calendar_load_failed_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(Res.string.calendar_load_failed_message),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    NuvioPrimaryButton(
                        text = stringResource(Res.string.action_retry),
                        modifier = Modifier.tvInitialFocus(),
                        onClick = { CalendarRepository.load(series, forceRefresh = true) },
                    )
                }
            }

            days.isEmpty() -> item(key = "calendar-empty") {
                HomeEmptyStateCard(
                    title = stringResource(Res.string.calendar_empty_title),
                    message = stringResource(Res.string.calendar_empty_message),
                )
            }

            else -> days.forEach { day ->
                item(key = "calendar-day:${day.dateIso}") {
                    NuvioSectionLabel(text = calendarDayLabel(day))
                }
                items(
                    items = day.entries,
                    key = { entry -> "calendar-entry:${entry.key}" },
                ) { entry ->
                    CalendarEpisodeRow(
                        entry = entry,
                        onClick = {
                            onSeriesClick(
                                entry.episode.seriesType,
                                entry.episode.seriesId,
                                entry.episode.seriesName,
                            )
                        },
                        modifier = if (entry.key == firstEntryKey) {
                            Modifier.focusRequester(firstRowFocus)
                        } else {
                            Modifier
                        },
                    )
                }
            }
        }

        if (!showLoading && !showError) {
            if (calendarUiState.isLoading) {
                item(key = "calendar-loading-more") {
                    CalendarLoadingRow(compact = true)
                }
            }
            if (calendarUiState.failedSeriesCount > 0) {
                item(key = "calendar-partial-failure") {
                    Text(
                        text = stringResource(
                            Res.string.calendar_partial_failure,
                            calendarUiState.failedSeriesCount,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.nuvio.colors.textMuted,
                    )
                }
            }
        }
    }
}

@Composable
private fun CalendarLoadingRow(compact: Boolean = false) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = if (compact) 8.dp else 48.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (compact) {
            NuvioLoadingIndicator(size = 24.dp)
        } else {
            NuvioLoadingIndicator()
        }
    }
}

@Composable
private fun calendarDayLabel(day: CalendarDay): String =
    when (day.kind) {
        CalendarDayKind.TODAY -> stringResource(Res.string.cw_airs_today_short)
        CalendarDayKind.TOMORROW -> stringResource(Res.string.cw_airs_tomorrow_short)
        CalendarDayKind.OTHER -> {
            val month = day.dateIso.substring(5, 7).toIntOrNull()
            val dayOfMonth = day.dateIso.substring(8, 10).toIntOrNull()
            if (month == null || dayOfMonth == null) {
                day.dateIso
            } else {
                stringResource(Res.string.calendar_day_date, localizedMonthName(month), dayOfMonth)
            }
        }
    }

@Composable
private fun CalendarEpisodeRow(
    entry: CalendarEntry,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = MaterialTheme.nuvio
    val episode = entry.episode
    val seasonNumber = episode.season
    val episodeNumber = episode.episode
    val episodeCode = when {
        seasonNumber != null && episodeNumber != null ->
            stringResource(Res.string.compose_player_episode_code_full, seasonNumber, episodeNumber)
        episodeNumber != null ->
            stringResource(Res.string.compose_player_episode_code_episode_only, episodeNumber)
        else -> null
    }
    val episodeLine = listOfNotNull(episodeCode, episode.episodeTitle).joinToString(" • ")

    Surface(
        modifier = modifier
            .widthIn(max = CalendarRowMaxWidth)
            .fillMaxWidth()
            .clip(tokens.shapes.compactCard)
            .clickable(onClick = onClick),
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
                if (!episode.poster.isNullOrBlank()) {
                    NuvioAsyncImage(
                        model = episode.poster,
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
                    text = episode.seriesName,
                    style = MaterialTheme.typography.titleSmall,
                    color = tokens.colors.textPrimary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (episodeLine.isNotEmpty()) {
                    Text(
                        text = episodeLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = stringResource(
                        if (entry.isReleased) {
                            Res.string.calendar_status_released
                        } else {
                            Res.string.calendar_status_upcoming
                        },
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (entry.isReleased) tokens.colors.textMuted else tokens.colors.accent,
                    maxLines = 1,
                )
            }
        }
    }
}
