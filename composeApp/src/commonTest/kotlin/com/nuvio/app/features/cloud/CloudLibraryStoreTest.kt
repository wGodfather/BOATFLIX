package com.nuvio.app.features.cloud

import com.nuvio.app.features.debrid.DebridProvider
import com.nuvio.app.features.debrid.DebridProviderCapability
import com.nuvio.app.features.debrid.DebridServiceCredential
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class CloudLibraryStoreTest {
    @Test
    fun `refresh aggregates multiple providers without provider-specific assumptions`() = runBlocking {
        val firstProvider = cloudProvider(id = "alpha", name = "Alpha")
        val secondProvider = cloudProvider(id = "beta", name = "Beta")
        val store = CloudLibraryStore(
            credentialsProvider = {
                listOf(
                    DebridServiceCredential(firstProvider, "alpha-token"),
                    DebridServiceCredential(secondProvider, "beta-token"),
                )
            },
            providerApis = listOf(
                FakeCloudProviderApi(
                    provider = firstProvider,
                    items = listOf(cloudItem(firstProvider, "one")),
                ),
                FakeCloudProviderApi(
                    provider = secondProvider,
                    items = listOf(cloudItem(secondProvider, "two")),
                ),
            ),
        )

        val state = store.refresh()

        assertTrue(state.isLoaded)
        assertEquals(listOf("alpha", "beta"), state.providers.map { it.providerId })
        assertEquals(listOf("one", "two"), state.items.map { it.id })
    }

    @Test
    fun `refresh ignores connected providers without cloud library capability`() = runBlocking {
        val cloudProvider = cloudProvider(id = "cloud", name = "Cloud")
        val unsupportedProvider = DebridProvider(
            id = "plain",
            displayName = "Plain",
            shortName = "P",
            capabilities = setOf(DebridProviderCapability.ClientResolve),
        )
        val store = CloudLibraryStore(
            credentialsProvider = {
                listOf(
                    DebridServiceCredential(cloudProvider, "cloud-token"),
                    DebridServiceCredential(unsupportedProvider, "plain-token"),
                )
            },
            providerApis = listOf(
                FakeCloudProviderApi(
                    provider = cloudProvider,
                    items = listOf(cloudItem(cloudProvider, "cloud-item")),
                ),
            ),
        )

        val state = store.refresh()

        assertEquals(listOf("cloud"), state.providers.map { it.providerId })
        assertEquals(listOf("cloud-item"), state.items.map { it.id })
    }

    @Test
    fun `playback target lookup matches cloud watch progress video id`() {
        val provider = cloudProvider(id = "torbox", name = "TorBox")
        val item = CloudLibraryItem(
            providerId = provider.id,
            providerName = provider.displayName,
            id = "29773238",
            type = CloudLibraryItemType.Torrent,
            name = "Torrent",
            files = listOf(
                CloudLibraryFile(id = "7", name = "sample.mkv", playable = true),
                CloudLibraryFile(id = "8", name = "movie.mkv", playable = true),
            ),
        )
        val state = CloudLibraryUiState(
            isLoaded = true,
            providers = listOf(
                CloudLibraryProviderState(
                    provider = provider,
                    items = listOf(item),
                ),
            ),
        )

        val target = assertNotNull(
            state.findPlaybackTargetForProgress(
                contentId = "torbox:Torrent:29773238",
                videoId = "torbox:Torrent:29773238:8",
            ),
        )

        assertEquals(item, target.item)
        assertEquals("8", target.file.id)
    }

    @Test
    fun `playback target lookup falls back to single playable file`() {
        val provider = cloudProvider(id = "torbox", name = "TorBox")
        val item = cloudItem(provider, "29773238")
        val state = CloudLibraryUiState(
            isLoaded = true,
            providers = listOf(
                CloudLibraryProviderState(
                    provider = provider,
                    items = listOf(item),
                ),
            ),
        )

        val target = assertNotNull(
            state.findPlaybackTargetForProgress(
                contentId = item.stableKey,
                videoId = item.stableKey,
            ),
        )

        assertEquals(item, target.item)
        assertEquals(item.playableFiles.single(), target.file)
    }

    @Test
    fun `resolve playback reuses already resolved file url`() = runBlocking {
        val provider = cloudProvider(id = "premiumize", name = "Premiumize")
        val api = FakeCloudProviderApi(
            provider = provider,
            items = emptyList(),
        )
        val store = CloudLibraryStore(
            credentialsProvider = {
                listOf(DebridServiceCredential(provider, "token"))
            },
            providerApis = listOf(api),
        )
        val item = cloudItem(provider, "ready")
        val file = item.playableFiles.single().copy(playbackUrl = "https://cached.example/video.mkv")

        val result = store.resolvePlayback(item = item, file = file)

        assertTrue(result is CloudLibraryPlaybackResult.Success)
        assertEquals("https://cached.example/video.mkv", result.url)
        assertEquals(0, api.resolvePlaybackCalls)
    }

    @Test
    fun `resolved playback url is remembered in cloud library state`() {
        val provider = cloudProvider(id = "torbox", name = "TorBox")
        val item = cloudItem(provider, "29773238")
        val file = item.playableFiles.single()
        val state = CloudLibraryUiState(
            isLoaded = true,
            providers = listOf(
                CloudLibraryProviderState(
                    provider = provider,
                    items = listOf(item),
                ),
            ),
        )

        val updated = state.withResolvedPlaybackUrl(
            item = item,
            file = file,
            url = "https://resolved.example/movie.mkv",
        )

        val target = assertNotNull(
            updated.findPlaybackTargetForProgress(
                contentId = item.stableKey,
                videoId = item.playbackVideoId(file),
            ),
        )
        assertEquals("https://resolved.example/movie.mkv", target.file.playbackUrl)
    }

    @Test
    fun `an old playback url is asked for again`() {
        val provider = cloudProvider(id = "torbox", name = "TorBox")
        val item = cloudItem(provider, "29773238")
        val file = item.playableFiles.single()
        val state = CloudLibraryUiState(
            isLoaded = true,
            providers = listOf(CloudLibraryProviderState(provider = provider, items = listOf(item))),
        )
        val url = "https://resolved.example/movie.mkv"
        fun CloudLibraryUiState.file() = items.single().playableFiles.single()

        val resolved = state.withResolvedPlaybackUrl(item, file, url, nowMs = 1_000L)
        val limit = 1_000L + CLOUD_PLAYBACK_URL_MAX_AGE_MS
        assertEquals(url, resolved.file().withoutOldPlaybackUrl(listedAtMs = 0L, nowMs = limit).playbackUrl)
        assertEquals(null, resolved.file().withoutOldPlaybackUrl(listedAtMs = 0L, nowMs = limit + 1).playbackUrl)
        // Playing it again does not make the link younger.
        val playedAgain = resolved.withResolvedPlaybackUrl(item, resolved.file(), url, nowMs = limit)
        assertEquals(null, playedAgain.file().withoutOldPlaybackUrl(listedAtMs = 0L, nowMs = limit + 1).playbackUrl)
        // A link that came with the listing is as old as the listing; without a file id it is all there is.
        val listed = file.copy(id = "7", playbackUrl = url)
        assertEquals(url, listed.withoutOldPlaybackUrl(listedAtMs = 1_000L, nowMs = limit).playbackUrl)
        assertEquals(null, listed.withoutOldPlaybackUrl(listedAtMs = 1_000L, nowMs = limit + 1).playbackUrl)
        assertEquals(url, listed.copy(id = null).withoutOldPlaybackUrl(listedAtMs = 1_000L, nowMs = limit + 1).playbackUrl)
    }

    @Test
    fun `provider poster urls are mapped for cloud services`() {
        assertEquals(
            TorboxCloudLibraryPosterUrl,
            cloudLibraryProviderPosterUrl("torbox:Torrent:29773238"),
        )
        assertEquals(
            PremiumizeCloudLibraryPosterUrl,
            cloudLibraryProviderPosterUrl("cloud:premiumize"),
        )
        assertTrue(
            cloudLibraryDisplayArtworkUrl(TorboxCloudLibraryPosterUrl)
                ?.startsWith("data:image/svg+xml;base64,") == true,
        )
        assertEquals(
            PremiumizeCloudLibraryPosterUrl,
            cloudLibraryDisplayArtworkUrl(PremiumizeCloudLibraryPosterUrl),
        )
    }
}

private class FakeCloudProviderApi(
    override val provider: DebridProvider,
    private val items: List<CloudLibraryItem>,
) : CloudLibraryProviderApi {
    var resolvePlaybackCalls: Int = 0
        private set

    override suspend fun listItems(apiKey: String): Result<List<CloudLibraryItem>> =
        Result.success(items)

    override suspend fun resolvePlayback(
        apiKey: String,
        item: CloudLibraryItem,
        file: CloudLibraryFile,
    ): CloudLibraryPlaybackResult {
        resolvePlaybackCalls += 1
        return CloudLibraryPlaybackResult.Success(url = "https://example.test/${item.id}/${file.id}")
    }
}

private fun cloudProvider(id: String, name: String): DebridProvider =
    DebridProvider(
        id = id,
        displayName = name,
        shortName = name.take(1),
        capabilities = setOf(DebridProviderCapability.CloudLibrary),
    )

private fun cloudItem(provider: DebridProvider, id: String): CloudLibraryItem =
    CloudLibraryItem(
        providerId = provider.id,
        providerName = provider.displayName,
        id = id,
        type = CloudLibraryItemType.Torrent,
        name = id,
        files = listOf(
            CloudLibraryFile(
                id = "file-$id",
                name = "$id.mkv",
                playable = true,
            ),
        ),
    )
