package com.nuvio.app.features.details

import com.nuvio.app.features.home.MetaPreview

/**
 * What the list already knew about the title that was clicked. It fills the details page in the first frame, until
 * the title itself has been loaded. In memory only; a title opened without a list (a link) simply has no preview.
 */
internal object DetailsPreviewStore {
    private val previews = MetaDetailsLruCache<String, MetaPreview>(maxSize = 24)

    fun put(preview: MetaPreview) {
        val key = "${preview.type}:${preview.id}"
        // A list that only knows the name (the calendar) must not take away a picture known from another one.
        if (preview.poster == null && preview.banner == null && previews[key] != null) return
        previews[key] = preview
    }

    fun find(type: String, id: String): MetaPreview? = previews["$type:$id"]
}

internal fun MetaPreview.toPreviewDetails(): MetaDetails =
    MetaDetails(
        id = id,
        type = type,
        name = name,
        poster = poster,
        background = banner,
        logo = logo,
        description = description,
        releaseInfo = releaseInfo,
        imdbRating = imdbRating,
        genres = genres,
        tmdbRating = tmdbRating,
    )

/**
 * Whether the details page has to ask for its title now. Every page asks once when it opens, also while another
 * title is still loading (the repository drops that one), and again if the loaded data was thrown away meanwhile.
 */
internal fun shouldRequestDetails(
    alreadyRequested: Boolean,
    hasDetails: Boolean,
    state: MetaDetailsUiState,
): Boolean = !alreadyRequested || (!hasDetails && state == MetaDetailsUiState())
