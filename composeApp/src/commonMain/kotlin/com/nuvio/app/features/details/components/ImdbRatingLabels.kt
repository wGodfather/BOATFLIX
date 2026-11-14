package com.nuvio.app.features.details.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.nuvio.app.features.details.ImdbRatingRepository
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.TitleRating
import com.nuvio.app.features.details.resolveTitleRating
import com.nuvio.app.features.details.validRatingOrNull
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.rating_tmdb
import nuvio.composeapp.generated.resources.source_tmdb
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

/**
 * The title rating for the details screen. When the meta has no IMDb rating of its own (for
 * example a title from the built-in TMDB source), the real IMDb rating is looked up once for this
 * title; if none is found, the TMDB score is returned with its TMDB source.
 */
@Composable
internal fun rememberTitleRating(
    meta: MetaDetails,
    lookupEnabled: Boolean,
): TitleRating? {
    val needsLookup = lookupEnabled && validRatingOrNull(meta.imdbRating) == null
    var lookupPending by remember(meta.type, meta.id, meta.imdbId) { mutableStateOf(true) }
    var lookedUpImdbRating by remember(meta.type, meta.id, meta.imdbId) { mutableStateOf<String?>(null) }
    LaunchedEffect(meta.type, meta.id, meta.imdbId, needsLookup) {
        if (!needsLookup) {
            lookupPending = false
            return@LaunchedEffect
        }
        lookupPending = true
        lookedUpImdbRating = ImdbRatingRepository.getRating(
            type = meta.type,
            id = meta.id,
            imdbId = meta.imdbId,
        )
        lookupPending = false
    }
    return resolveTitleRating(
        imdbRating = meta.imdbRating,
        tmdbRating = meta.tmdbRating,
        lookupPending = needsLookup && lookupPending,
        lookedUpImdbRating = lookedUpImdbRating,
    )
}

/** TMDB logo, matching the TMDB entry of the external ratings row. */
@Composable
internal fun TmdbRatingSourceLabel() {
    Image(
        painter = painterResource(Res.drawable.rating_tmdb),
        contentDescription = stringResource(Res.string.source_tmdb),
        modifier = Modifier.size(16.dp),
    )
}

internal val TmdbRatingBlue = Color(0xFF01B4E4)
