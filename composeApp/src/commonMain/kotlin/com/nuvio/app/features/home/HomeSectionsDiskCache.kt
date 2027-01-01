package com.nuvio.app.features.home

import com.nuvio.app.features.catalog.CatalogTarget
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Last successfully loaded home rows, kept on disk so a cold start can show them while the refresh
 * runs. The home models are not @Serializable, so these private DTOs mirror them.
 */
internal const val HOME_SECTIONS_DISK_CACHE_VERSION = 1
internal const val HOME_SECTIONS_DISK_CACHE_ITEM_LIMIT = 20
internal const val HOME_SECTIONS_DISK_CACHE_SECTION_LIMIT = 12

@Serializable
internal data class HomeSectionsDiskCache(
    val version: Int,
    val profileId: Int,
    val requestKey: String,
    val sections: List<HomeSectionDiskEntry>,
)

@Serializable
internal data class HomeSectionDiskEntry(
    val cacheKey: String,
    val key: String,
    val title: String,
    val subtitle: String,
    val addonName: String,
    val contentType: String,
    val manifestUrl: String? = null,
    val catalogId: String? = null,
    val genre: String? = null,
    val supportsPagination: Boolean = false,
    val tmdbGenreId: Int? = null,
    val items: List<MetaPreviewDiskEntry>,
    val availableItemCount: Int,
    val hasMore: Boolean,
)

@Serializable
internal data class MetaPreviewDiskEntry(
    val id: String,
    val type: String,
    val name: String,
    val poster: String? = null,
    val banner: String? = null,
    val logo: String? = null,
    val posterShape: String = PosterShape.Poster.name,
    val description: String? = null,
    val releaseInfo: String? = null,
    val rawReleaseDate: String? = null,
    val popularity: Double? = null,
    val voteCount: Int? = null,
    val imdbRating: String? = null,
    val genres: List<String> = emptyList(),
    val rawPosterUrl: String? = null,
    val landscapePoster: String? = null,
    val tmdbRating: String? = null,
)

private val homeSectionsDiskCacheJson = Json { ignoreUnknownKeys = true }

/** Returns null when there is nothing worth persisting. */
internal fun buildHomeSectionsDiskCache(
    profileId: Int,
    requestKey: String,
    sectionsByCacheKey: List<Pair<String, HomeCatalogSection>>,
    itemLimit: Int = HOME_SECTIONS_DISK_CACHE_ITEM_LIMIT,
): HomeSectionsDiskCache? {
    val entries = sectionsByCacheKey.mapNotNull { (cacheKey, section) ->
        section.toDiskEntry(cacheKey, itemLimit)
    }
    if (entries.isEmpty()) return null
    return HomeSectionsDiskCache(
        version = HOME_SECTIONS_DISK_CACHE_VERSION,
        profileId = profileId,
        requestKey = requestKey,
        sections = entries,
    )
}

internal fun encodeHomeSectionsDiskCache(cache: HomeSectionsDiskCache): String =
    homeSectionsDiskCacheJson.encodeToString(HomeSectionsDiskCache.serializer(), cache)

/** Corrupt or unreadable payloads are treated as "no cache". */
internal fun decodeHomeSectionsDiskCache(payload: String?): HomeSectionsDiskCache? {
    if (payload.isNullOrBlank()) return null
    return runCatching {
        homeSectionsDiskCacheJson.decodeFromString(HomeSectionsDiskCache.serializer(), payload)
    }.getOrNull()
}

internal fun HomeSectionsDiskCache.matches(requestKey: String, profileId: Int): Boolean =
    version == HOME_SECTIONS_DISK_CACHE_VERSION &&
        this.profileId == profileId &&
        this.requestKey == requestKey

/** Sections keyed by definition cache key, or null if this cache is not for [requestKey] / [profileId]. */
internal fun HomeSectionsDiskCache.restoreSectionsFor(
    requestKey: String,
    profileId: Int,
): Map<String, HomeCatalogSection>? {
    if (!matches(requestKey, profileId)) return null
    return sections
        .mapNotNull { entry -> entry.toSection()?.let { entry.cacheKey to it } }
        .toMap()
        .takeIf { it.isNotEmpty() }
}

private fun HomeCatalogSection.toDiskEntry(cacheKey: String, itemLimit: Int): HomeSectionDiskEntry? {
    if (items.isEmpty()) return null
    val base = HomeSectionDiskEntry(
        cacheKey = cacheKey,
        key = key,
        title = title,
        subtitle = subtitle,
        addonName = addonName,
        contentType = target.contentType,
        supportsPagination = target.supportsPagination,
        items = items.take(itemLimit).map { it.toDiskEntry() },
        availableItemCount = availableItemCount,
        hasMore = hasMore,
    )
    return when (val sectionTarget = target) {
        is CatalogTarget.Addon -> base.copy(
            manifestUrl = sectionTarget.manifestUrl,
            catalogId = sectionTarget.catalogId,
            genre = sectionTarget.genre,
        )
        is CatalogTarget.TmdbGenre -> base.copy(tmdbGenreId = sectionTarget.genreId)
        else -> null
    }
}

private fun HomeSectionDiskEntry.toSection(): HomeCatalogSection? {
    val target = when {
        tmdbGenreId != null -> CatalogTarget.TmdbGenre(genreId = tmdbGenreId, contentType = contentType)
        manifestUrl != null && catalogId != null -> CatalogTarget.Addon(
            manifestUrl = manifestUrl,
            contentType = contentType,
            catalogId = catalogId,
            genre = genre,
            supportsPagination = supportsPagination,
        )
        else -> return null
    }
    val restoredItems = items.map { it.toMetaPreview() }
    if (restoredItems.isEmpty()) return null
    return HomeCatalogSection(
        key = key,
        title = title,
        subtitle = subtitle,
        addonName = addonName,
        target = target,
        items = restoredItems,
        availableItemCount = availableItemCount,
        hasMore = hasMore,
    )
}

private fun MetaPreview.toDiskEntry(): MetaPreviewDiskEntry = MetaPreviewDiskEntry(
    id = id,
    type = type,
    name = name,
    poster = poster,
    banner = banner,
    logo = logo,
    posterShape = posterShape.name,
    description = description,
    releaseInfo = releaseInfo,
    rawReleaseDate = rawReleaseDate,
    popularity = popularity,
    voteCount = voteCount,
    imdbRating = imdbRating,
    genres = genres,
    rawPosterUrl = rawPosterUrl,
    landscapePoster = landscapePoster,
    tmdbRating = tmdbRating,
)

private fun MetaPreviewDiskEntry.toMetaPreview(): MetaPreview = MetaPreview(
    id = id,
    type = type,
    name = name,
    poster = poster,
    banner = banner,
    logo = logo,
    posterShape = PosterShape.entries.firstOrNull { it.name == posterShape } ?: PosterShape.Poster,
    description = description,
    releaseInfo = releaseInfo,
    rawReleaseDate = rawReleaseDate,
    popularity = popularity,
    voteCount = voteCount,
    imdbRating = imdbRating,
    genres = genres,
    rawPosterUrl = rawPosterUrl,
    landscapePoster = landscapePoster,
    tmdbRating = tmdbRating,
)
