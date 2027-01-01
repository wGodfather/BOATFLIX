package com.nuvio.app.core.i18n

import androidx.compose.runtime.Composable
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/** What one title is ("Film"); [localizedMediaTypeLabel] names a whole list ("Filmler"). */
@Composable
internal fun titleTypeLabel(type: String): String = when (type.trim().lowercase()) {
    "movie" -> stringResource(Res.string.media_movie)
    "series" -> stringResource(Res.string.v151_label_series)
    else -> type.replaceFirstChar(Char::uppercase)
}

/** TMDB and the addons give the status in English whatever the language; an unknown one is shown as it came. */
@Composable
internal fun titleStatusLabel(status: String): String =
    titleStatusResource(status)?.let { stringResource(it) } ?: status

internal fun titleStatusResource(status: String): StringResource? = when (status.trim().lowercase()) {
    "released" -> Res.string.v151_status_released
    "returning series", "continuing" -> Res.string.v151_status_returning
    "ended" -> Res.string.v151_status_ended
    "canceled", "cancelled" -> Res.string.v151_status_canceled
    "in production" -> Res.string.v151_status_in_production
    "post production" -> Res.string.v151_status_post_production
    "planned" -> Res.string.v151_status_planned
    "rumored" -> Res.string.v151_status_rumored
    "upcoming" -> Res.string.v151_status_upcoming
    "not yet aired" -> Res.string.v151_status_not_yet_aired
    else -> null
}
