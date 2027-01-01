package com.nuvio.app.features.streams

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.nuvioDesktopDragScroll

/** Narrows the sources on the screen with one press. Nothing is saved and nothing is loaded again. */
internal enum class StreamQuickFilter { UltraHd, FullHd, Language }

/** [language]: the viewer's language as in [StreamRanking.preferredLanguage]; audio or subtitles in it both count. */
internal fun StreamItem.matches(filter: StreamQuickFilter, language: String?): Boolean = when (filter) {
    StreamQuickFilter.UltraHd -> resolutionTier(displayResolution()) >= resolutionTier(3840)
    StreamQuickFilter.FullHd -> resolutionTier(displayResolution()) == resolutionTier(1920)
    StreamQuickFilter.Language -> languageMatch(language) > 0
}

/** The filters that split [streams]; one that keeps everything or nothing would be a button without an effect. */
internal fun quickFiltersFor(streams: List<StreamItem>, language: String?): List<StreamQuickFilter> =
    StreamQuickFilter.entries.filter { filter -> streams.count { it.matches(filter, language) } in 1 until streams.size }

@Composable
internal fun StreamQuickFilterRow(
    filters: List<StreamQuickFilter>,
    selected: StreamQuickFilter?,
    language: String?,
    onSelected: (StreamQuickFilter?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scrollState = rememberScrollState()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .nuvioDesktopDragScroll(scrollState)
            .horizontalScroll(scrollState)
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        filters.forEach { filter ->
            FilterChip(
                label = when (filter) {
                    StreamQuickFilter.UltraHd -> "4K"
                    StreamQuickFilter.FullHd -> "1080p"
                    StreamQuickFilter.Language -> languageDisplayName(language.orEmpty())
                },
                isSelected = filter == selected,
                onClick = { onSelected(filter.takeIf { it != selected }) },
            )
        }
    }
}
