package com.nuvio.app.features.details.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.nuvioDesktopDragScroll
import com.nuvio.app.core.ui.nuvioHorizontalScrollBleed
import kotlinx.coroutines.launch

private const val EPISODE_RANGE_SIZE = 50
private const val EPISODE_RANGES_FROM = 61

internal data class EpisodeRange(val startIndex: Int, val label: String)

/** Jump targets for a season too long to scroll through; empty for a season of ordinary length. */
internal fun episodeRanges(episodeNumbers: List<Int?>): List<EpisodeRange> {
    if (episodeNumbers.size < EPISODE_RANGES_FROM) return emptyList()
    return episodeNumbers.indices.step(EPISODE_RANGE_SIZE).map { startIndex ->
        val endIndex = minOf(startIndex + EPISODE_RANGE_SIZE, episodeNumbers.size) - 1
        val first = episodeNumbers[startIndex]
        val last = episodeNumbers[endIndex]
        val label = when {
            first == null || last == null -> "${startIndex + 1}–${endIndex + 1}"
            first == last -> "$first"
            else -> "$first–$last"
        }
        EpisodeRange(startIndex = startIndex, label = label)
    }
}

/** "1–50", "51–100", ... above the episode row of a very long season; a click brings the row there. */
@Composable
internal fun DetailEpisodeRangeChips(
    ranges: List<EpisodeRange>,
    episodeRowState: LazyListState,
    horizontalScrollPadding: Dp,
) {
    if (ranges.isEmpty()) return
    val scope = rememberCoroutineScope()
    val chipRowState = rememberLazyListState()
    val currentRange by remember(ranges, episodeRowState) {
        derivedStateOf {
            val visibleIndex = if (episodeRowState.canScrollForward) {
                episodeRowState.firstVisibleItemIndex
            } else {
                // At the very end the last range may be too short to reach the left edge.
                episodeRowState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            }
            ranges.indexOfLast { range -> range.startIndex <= visibleIndex }.coerceAtLeast(0)
        }
    }
    LaunchedEffect(currentRange) {
        chipRowState.animateScrollToItem((currentRange - 1).coerceAtLeast(0))
    }

    LazyRow(
        state = chipRowState,
        modifier = Modifier
            .nuvioHorizontalScrollBleed(horizontalScrollPadding)
            .fillMaxWidth()
            .nuvioDesktopDragScroll(chipRowState),
        contentPadding = PaddingValues(horizontal = horizontalScrollPadding),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        itemsIndexed(ranges, key = { _, range -> range.startIndex }) { index, range ->
            val isSelected = index == currentRange
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(18.dp))
                    .background(
                        if (isSelected) {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                        } else {
                            Color.Transparent
                        },
                    )
                    .selectable(
                        selected = isSelected,
                        role = Role.Tab,
                        onClick = { scope.launch { episodeRowState.scrollToItem(range.startIndex) } },
                    )
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = range.label,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                    ),
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.onBackground
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                )
            }
        }
    }
}
