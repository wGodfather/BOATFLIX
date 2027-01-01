package com.nuvio.app.features.streams

import com.nuvio.app.core.network.isRemoteMediaUrl
import com.nuvio.app.features.addons.AddonManifest
import com.nuvio.app.features.addons.ManagedAddon
import com.nuvio.app.features.addons.fetchAddonResponseText
import com.nuvio.app.features.plugins.PluginRepositoryItem
import com.nuvio.app.features.plugins.PluginRuntimeResult
import com.nuvio.app.features.plugins.PluginScraper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.streams_plugin_repository_fallback
import org.jetbrains.compose.resources.getString

internal data class InstalledStreamAddonTarget(
    val addonName: String,
    val addonId: String,
    val manifest: AddonManifest,
)

internal fun ManagedAddon.streamAddonInstanceId(manifestId: String): String =
    "addon:$manifestId:$manifestUrl"

internal data class PluginProviderGroup(
    val addonId: String,
    val addonName: String,
    val scrapers: List<PluginScraper>,
)

internal sealed interface StreamLoadCompletion {
    val addonId: String

    data class Addon(val group: AddonStreamGroup, val isFinal: Boolean = true) : StreamLoadCompletion {
        override val addonId: String get() = group.addonId
    }

    data class PluginScraper(
        override val addonId: String,
        val streams: List<StreamItem>,
        val error: String?,
        val isFinal: Boolean = true,
        /** How many scrapers of the provider this step ends; more than one after [joinedPerProvider]. */
        val finishedScrapers: Int = if (isFinal) 1 else 0,
    ) : StreamLoadCompletion
}

/**
 * Joins the steps that have arrived since the list was last updated into one per provider, so a burst of sources is
 * sorted and shown once instead of once per source. Nothing is lost: sources, errors and ends are all carried over.
 */
internal fun List<StreamLoadCompletion>.joinedPerProvider(): List<StreamLoadCompletion> {
    if (size <= 1) return this
    val joined = LinkedHashMap<String, StreamLoadCompletion>()
    for (step in this) {
        val earlier = joined[step.addonId]
        joined[step.addonId] = when {
            earlier is StreamLoadCompletion.Addon && step is StreamLoadCompletion.Addon -> StreamLoadCompletion.Addon(
                group = step.group.copy(
                    streams = earlier.group.streams + step.group.streams,
                    isLoading = earlier.group.isLoading && step.group.isLoading,
                    error = step.group.error ?: earlier.group.error,
                ),
                isFinal = earlier.isFinal || step.isFinal,
            )
            earlier is StreamLoadCompletion.PluginScraper && step is StreamLoadCompletion.PluginScraper -> StreamLoadCompletion.PluginScraper(
                addonId = step.addonId,
                streams = earlier.streams + step.streams,
                error = earlier.error ?: step.error,
                isFinal = earlier.isFinal || step.isFinal,
                finishedScrapers = earlier.finishedScrapers + step.finishedScrapers,
            )
            else -> step
        }
    }
    return joined.values.toList()
}

/** How long one addon may take to answer a request for sources before it counts as not answering. */
internal const val ADDON_STREAMS_TIMEOUT_MS = 30_000L

/**
 * The addon's answer to a request for sources. Not `withTimeout`: its exception is a cancellation, which
 * [runCatchingUnlessCancelled] passes on, and then the addon would load forever instead of being reported.
 */
internal suspend fun fetchAddonStreamsText(
    url: String,
    forceRefresh: Boolean,
    timeoutMs: Long = ADDON_STREAMS_TIMEOUT_MS,
    fetch: suspend (String, Boolean) -> String = { address, refresh -> fetchAddonResponseText(address, refresh) },
): String = withTimeoutOrNull(timeoutMs) { fetch(url, forceRefresh) }
    ?: throw IllegalStateException("Addon response timeout") // Shown as "did not answer in time", see UserFacingError.

internal fun List<PluginScraper>.toPluginProviderGroups(
    repositories: List<PluginRepositoryItem>,
    groupByRepository: Boolean,
): List<PluginProviderGroup> {
    if (!groupByRepository) {
        return map { scraper ->
            PluginProviderGroup(
                addonId = "plugin:${scraper.id}",
                addonName = scraper.name,
                scrapers = listOf(scraper),
            )
        }
    }

    val repoNameByUrl = repositories.associate { it.manifestUrl to it.name }
    return groupBy { it.repositoryUrl }
        .map { (repositoryUrl, scrapers) ->
            PluginProviderGroup(
                addonId = "plugin-repo:${repositoryUrl.lowercase()}",
                addonName = repoNameByUrl[repositoryUrl].orEmpty().ifBlank { repositoryUrl.fallbackRepositoryLabel() },
                scrapers = scrapers.sortedBy { it.name.lowercase() },
            )
        }
        .sortedBy { it.addonName.lowercase() }
}

internal fun List<AddonStreamGroup>.toEmptyStateReason(anyLoading: Boolean, filteredCount: Int = 0): StreamsEmptyStateReason? {
    if (anyLoading || any { it.streams.isNotEmpty() }) {
        return null
    }

    return if (filteredCount > 0) {
        StreamsEmptyStateReason.AllStreamsFiltered
    } else if (isNotEmpty() && all { !it.error.isNullOrBlank() }) {
        StreamsEmptyStateReason.StreamFetchFailed
    } else {
        StreamsEmptyStateReason.NoStreamsFound
    }
}

internal suspend fun <T> runCatchingUnlessCancelled(block: suspend () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (error: CancellationException) {
        throw error
    } catch (error: Throwable) {
        Result.failure(error)
    }

internal fun PluginRuntimeResult.toStreamItem(
    scraper: PluginScraper,
    addonName: String = scraper.name,
    addonId: String = "plugin:${scraper.id}",
    includeScraperNameInSubtitle: Boolean = false,
): StreamItem {
    val subtitleParts = listOfNotNull(
        scraper.name.takeIf { includeScraperNameInSubtitle && it.isNotBlank() },
        quality?.takeIf { it.isNotBlank() },
        size?.takeIf { it.isNotBlank() },
        language?.takeIf { it.isNotBlank() },
    )
    val requestHeaders = headers
        .orEmpty()
        .mapNotNull { (key, value) ->
            val headerName = key.trim()
            val headerValue = value.trim()
            if (headerName.isBlank() || headerValue.isBlank() || headerName.equals("Range", ignoreCase = true)) {
                null
            } else {
                headerName to headerValue
            }
        }
        .toMap()

    return StreamItem(
        name = name ?: title,
        description = subtitleParts.joinToString(" • ").ifBlank { null },
        url = url,
        title = title,
        infoHash = infoHash,
        fileIdx = fileIdx,
        sourceName = scraper.name,
        addonName = addonName,
        addonId = addonId,
        streamType = normalizeStreamType(type),
        seeders = seeders?.takeIf { it >= 0 },
        behaviorHints = StreamBehaviorHints(
            videoSize = videoSize ?: parseStreamSizeBytes(size),
            filename = filename,
            notWebReady = requestHeaders.isNotEmpty(),
            proxyHeaders = requestHeaders.takeIf { it.isNotEmpty() }?.let { StreamProxyHeaders(request = it) },
        ),
        externalSubtitles = subtitles?.filter { it.url.isRemoteMediaUrl() }?.map {
            StreamSubtitle(
                url = it.url,
                language = it.language,
                name = it.name,
                headers = it.headers
            )
        } ?: emptyList()
    )
}

internal fun List<StreamItem>.sortedForGroupedDisplay(): List<StreamItem> =
    sortedBySizeAndQuality()

private fun String.fallbackRepositoryLabel(): String {
    val withoutQuery = substringBefore("?")
    val withoutManifest = withoutQuery.removeSuffix("/manifest.json")
    val host = withoutManifest.substringAfter("://", withoutManifest).substringBefore('/')
    return host.ifBlank {
        withoutManifest.substringAfterLast('/').ifBlank {
            runBlocking { getString(Res.string.streams_plugin_repository_fallback) }
        }
    }
}
