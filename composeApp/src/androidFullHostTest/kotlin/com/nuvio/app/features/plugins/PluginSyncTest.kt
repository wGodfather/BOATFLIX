package com.nuvio.app.features.plugins

import com.nuvio.app.core.network.ServerCapabilities
import com.nuvio.app.core.network.ServerConfiguration
import com.nuvio.app.core.network.ServerConfigurationRepository
import com.nuvio.app.core.network.ServerConfigurationStorage
import com.nuvio.app.core.network.SupabaseProvider
import com.nuvio.app.features.addons.AddAddonResult
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.AddonStorage
import com.russhwolf.settings.SettingsInitializer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PluginSyncTest {
    private val server = MockWebServer()
    private val manifestUrl get() = server.url("/plugin/manifest.json").toString()

    @Before
    fun setUp(): Unit = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        SettingsInitializer().create(context)
        PluginStorage.initialize(context)
        AddonStorage.initialize(context)
        AddonStorage.markDefaultAddonSeeded(1)
        ServerConfigurationStorage.initialize(context)
        PluginRepository.clearLocalState()
        AddonRepository.clearLocalState()
        server.start()
        assertTrue(
            ServerConfigurationRepository.saveCustom(
                ServerConfiguration(
                    backendUrl = server.url("/").toString(),
                    publishableKey = "test-key",
                    capabilities = ServerCapabilities(emailPasswordAuth = true, tvLogin = false),
                    isCustom = true,
                ),
            ),
        )
        SupabaseProvider.reset()
    }

    @After
    fun tearDown(): Unit = runBlocking {
        PluginRepository.clearLocalState()
        AddonRepository.clearLocalState()
        SupabaseProvider.reset()
        ServerConfigurationRepository.useOfficial()
        server.shutdown()
    }

    @Test
    fun emptyRemoteRemovesCachedPluginsWithoutUploadingAndStaysEmptyAfterReload(): Unit = runBlocking {
        seedPlugins()
        PluginRepository.initialize()
        assertEquals(1, PluginRepository.uiState.value.repositories.size)
        respond("[]")

        PluginRepository.pullFromServer(1)

        assertTrue(PluginRepository.uiState.value.repositories.isEmpty())
        assertTrue(PluginRepository.uiState.value.scrapers.isEmpty())
        val stored = Json.decodeFromString<StoredPluginsState>(assertNotNull(PluginStorage.loadState(1)))
        assertTrue(stored.repositories.isEmpty())
        assertTrue(stored.scrapers.isEmpty())
        PluginRepository.clearLocalState()
        PluginRepository.initialize()
        respond("[]")
        PluginRepository.pullFromServer(1)

        assertTrue(PluginRepository.uiState.value.repositories.isEmpty())
        assertTrue(Json.decodeFromString<StoredPluginsState>(assertNotNull(PluginStorage.loadState(1))).defaultRepositorySeeded)
        assertPullsOnly("plugins", count = 2)
    }

    @Test
    fun legacyStateWithManualBoatRepositoryIsMarkedSeededWithoutDuplicate(): Unit = runBlocking {
        seedPlugins(listOf(manifestUrl, BOAT_PLUGIN_REPOSITORY_URL), defaultRepositorySeeded = false)
        assertTrue("defaultRepositorySeeded" !in assertNotNull(PluginStorage.loadState(1)))

        PluginRepository.initialize()

        val expectedUrls = listOf(manifestUrl, BOAT_PLUGIN_REPOSITORY_URL)
        assertEquals(expectedUrls, PluginRepository.uiState.value.repositories.map { it.manifestUrl })
        val stored = Json.decodeFromString<StoredPluginsState>(assertNotNull(PluginStorage.loadState(1)))
        assertEquals(expectedUrls, stored.repositories.map { it.manifestUrl })
        assertTrue(stored.defaultRepositorySeeded)
        assertFalse(stored.defaultRepositoryPendingSync)
        assertNull(server.takeRequest(750, TimeUnit.MILLISECONDS))
    }

    @Test
    fun emptyRemoteKeepsSeededBoatRepositoryUntilServerHasIt(): Unit = runBlocking {
        seedPlugins(listOf(BOAT_PLUGIN_REPOSITORY_URL), defaultRepositoryPendingSync = true)
        respond("[]")

        PluginRepository.pullFromServer(1)

        assertEquals(listOf(BOAT_PLUGIN_REPOSITORY_URL), PluginRepository.uiState.value.repositories.map { it.manifestUrl })
        var stored = Json.decodeFromString<StoredPluginsState>(assertNotNull(PluginStorage.loadState(1)))
        assertEquals(listOf(BOAT_PLUGIN_REPOSITORY_URL), stored.repositories.map { it.manifestUrl })
        assertTrue(stored.defaultRepositorySeeded)
        assertTrue(stored.defaultRepositoryPendingSync)
        assertPullsOnly("plugins")

        respond("""[{"url":"$BOAT_PLUGIN_REPOSITORY_URL"}]""")
        PluginRepository.pullFromServer(1)

        stored = Json.decodeFromString<StoredPluginsState>(assertNotNull(PluginStorage.loadState(1)))
        assertEquals(listOf(BOAT_PLUGIN_REPOSITORY_URL), stored.repositories.map { it.manifestUrl })
        assertTrue(stored.defaultRepositorySeeded)
        assertFalse(stored.defaultRepositoryPendingSync)
        assertPullsOnly("plugins")
    }

    @Test
    fun removedSeededBoatRepositoryIsNotRestoredByPullOrReload(): Unit = runBlocking {
        seedPlugins(listOf(BOAT_PLUGIN_REPOSITORY_URL), defaultRepositoryPendingSync = true)
        respond("{}")

        PluginRepository.removeRepository(BOAT_PLUGIN_REPOSITORY_URL)
        assertEquals("POST", assertNotNull(server.takeRequest(5, TimeUnit.SECONDS)).method)
        respond("[]")
        PluginRepository.pullFromServer(1)
        PluginRepository.clearLocalState()
        PluginRepository.initialize()

        assertTrue(PluginRepository.uiState.value.repositories.isEmpty())
        val stored = Json.decodeFromString<StoredPluginsState>(assertNotNull(PluginStorage.loadState(1)))
        assertTrue(stored.repositories.isEmpty())
        assertTrue(stored.defaultRepositorySeeded)
        assertFalse(stored.defaultRepositoryPendingSync)
        assertPullsOnly("plugins")
    }

    @Test
    fun nonemptyRemoteRemovesOnlyDeletedPluginsWithoutUploading(): Unit = runBlocking {
        val retainedUrl = server.url("/retained/manifest.json").toString()
        seedPlugins(listOf(manifestUrl, retainedUrl))
        respond("""[{"url":"$retainedUrl"}]""")

        PluginRepository.pullFromServer(1)

        assertEquals(listOf(retainedUrl), PluginRepository.uiState.value.repositories.map { it.manifestUrl })
        assertEquals(listOf(retainedUrl), PluginRepository.uiState.value.scrapers.map { it.repositoryUrl })
        assertPullsOnly("plugins")
    }

    @Test
    fun failedPullPreservesCachedPluginsWithoutUploading(): Unit = runBlocking {
        seedPlugins()
        server.enqueue(MockResponse().setResponseCode(403).setBody("""{"message":"Forbidden"}"""))

        PluginRepository.pullFromServer(1)

        assertEquals(listOf(manifestUrl), PluginRepository.uiState.value.repositories.map { it.manifestUrl })
        val stored = Json.decodeFromString<StoredPluginsState>(assertNotNull(PluginStorage.loadState(1)))
        assertEquals(listOf(manifestUrl), stored.repositories.map { it.manifestUrl })
        assertPullsOnly("plugins")
    }

    @Test
    fun automaticRefreshDoesNotUploadPlugins(): Unit = runBlocking {
        seedPlugins()
        respond(
            """{"name":"Refreshed plugin","version":"1","scrapers":[{"id":"scraper","name":"Scraper","version":"1","filename":"scraper.js"}]}""",
        )
        respond("module.exports = {}")

        PluginRepository.refreshAll()
        withTimeout(5_000) {
            PluginRepository.uiState.first { state -> state.repositories.none { it.isRefreshing } }
        }

        assertEquals("Refreshed plugin", PluginRepository.uiState.value.repositories.single().name)
        repeat(2) {
            assertEquals("GET", assertNotNull(server.takeRequest(5, TimeUnit.SECONDS)).method)
        }
        assertNull(server.takeRequest(750, TimeUnit.MILLISECONDS))
    }

    @Test
    fun refreshWithMismatchedCodeDigestKeepsInstalledCodeAndRetriesSooner(): Unit = runBlocking {
        seedPlugins()
        respond(manifestWithCodeDigest("0".repeat(64)))
        respond("module.exports = { tampered: true }")

        refreshAllAndWait()

        val scraper = PluginRepository.uiState.value.scrapers.single()
        assertEquals("module.exports = {}", scraper.code)
        assertEquals("1.0.0", scraper.version)
        assertEquals("module.exports = {}", PluginStorage.loadScraperCode(1, scraper.id))
        val lastUpdated = PluginRepository.uiState.value.repositories.single().lastUpdated
        assertTrue(isPluginRepositoryRefreshDue(lastUpdated, System.currentTimeMillis() + PLUGIN_REPOSITORY_RETRY_INTERVAL_MS))
    }

    @Test
    fun refreshWithMatchingCodeDigestInstallsTheNewCode(): Unit = runBlocking {
        seedPlugins()
        val code = "module.exports = { version: 2 }"
        respond(manifestWithCodeDigest(sha256Hex(code)))
        respond(code)

        refreshAllAndWait()

        val scraper = PluginRepository.uiState.value.scrapers.single()
        assertEquals(code, scraper.code)
        assertEquals("2", scraper.version)
        assertEquals(code, PluginStorage.loadScraperCode(1, scraper.id))
    }

    @Test
    fun explicitRemovalStillUploadsTheUpdatedPlugins(): Unit = runBlocking {
        seedPlugins()
        respond("{}")

        PluginRepository.removeRepository(manifestUrl)

        val request = assertNotNull(server.takeRequest(5, TimeUnit.SECONDS))
        assertEquals("POST", request.method)
        assertEquals("/rest/v1/rpc/sync_push_plugins", request.requestUrl?.encodedPath)
        assertTrue(request.body.readUtf8().contains("\"p_plugins\":[]"))
        assertTrue(PluginRepository.uiState.value.repositories.isEmpty())
    }

    @Test
    fun emptyRemoteRemovesCachedAddonsWithoutUploadingAndStaysEmptyAfterReload(): Unit = runBlocking {
        AddonStorage.saveInstalledAddonUrls(1, listOf(manifestUrl))
        AddonStorage.saveAddonEnabledStates(1, mapOf(manifestUrl to false))
        AddonRepository.initialize()
        assertEquals(1, AddonRepository.uiState.value.addons.size)
        respond("[]")

        AddonRepository.pullFromServer(1)

        assertTrue(AddonRepository.uiState.value.addons.isEmpty())
        assertTrue(AddonStorage.loadInstalledAddonUrls(1).isEmpty())
        assertTrue(AddonStorage.loadAddonEnabledStates(1).isEmpty())
        AddonRepository.clearLocalState()
        AddonRepository.initialize()
        respond("[]")
        AddonRepository.pullFromServer(1)

        assertTrue(AddonRepository.uiState.value.addons.isEmpty())
        assertPullsOnly("addons", count = 2)
    }

    @Test
    fun switchingProfileDuringAPluginRefreshKeepsTheOtherProfilesRepositories(): Unit = runBlocking {
        seedPlugins()
        val otherProfile = assertNotNull(PluginStorage.loadState(1)).replace(manifestUrl, "https://other.example/manifest.json")
        PluginStorage.saveState(2, otherProfile)
        PluginRepository.initialize()
        respondLate()
        PluginRepository.refreshRepository(manifestUrl, pushAfterRefresh = false)
        assertNotNull(server.takeRequest(5, TimeUnit.SECONDS))

        PluginRepository.onProfileChanged(2)
        delay(1_500)

        assertEquals(otherProfile, PluginStorage.loadState(2))
    }

    @Test
    fun switchingProfileWhileAnAddonOrPluginIsAddedKeepsTheOtherProfilesLists(): Unit = runBlocking {
        val otherAddon = "https://other.example/manifest.json"
        AddonStorage.saveInstalledAddonUrls(2, listOf(otherAddon))
        AddonRepository.initialize()
        respondLate("""{"id":"test","name":"Test","version":"1","resources":["catalog"],"types":["movie"]}""")
        val addon = async(Dispatchers.IO) { AddonRepository.addAddon(manifestUrl) }
        assertNotNull(server.takeRequest(5, TimeUnit.SECONDS))
        AddonRepository.onProfileChanged(2)

        assertTrue(addon.await() is AddAddonResult.Error)
        assertEquals(listOf(otherAddon), AddonStorage.loadInstalledAddonUrls(2))

        seedPlugins(listOf(BOAT_PLUGIN_REPOSITORY_URL))
        val otherProfile = assertNotNull(PluginStorage.loadState(1)).replace(BOAT_PLUGIN_REPOSITORY_URL, otherAddon)
        PluginStorage.saveState(2, otherProfile)
        PluginRepository.initialize()
        respondLate("""{"name":"Late plugin","version":"1","scrapers":[]}""")
        val plugin = async(Dispatchers.IO) { PluginRepository.addRepository(manifestUrl) }
        assertNotNull(server.takeRequest(5, TimeUnit.SECONDS))
        PluginRepository.onProfileChanged(2)

        assertTrue(plugin.await() is AddPluginRepositoryResult.Error)
        assertEquals(otherProfile, PluginStorage.loadState(2))
    }

    private fun respondLate(body: String = "{}") {
        server.enqueue(MockResponse().setBody(body).setHeadersDelay(1, TimeUnit.SECONDS))
    }

    private fun seedPlugins(
        urls: List<String> = listOf(manifestUrl),
        defaultRepositorySeeded: Boolean = true,
        defaultRepositoryPendingSync: Boolean = false,
    ) {
        val state = PluginsUiState(
            defaultRepositorySeeded = defaultRepositorySeeded,
            defaultRepositoryPendingSync = defaultRepositoryPendingSync,
            repositories = urls.map { url ->
                PluginRepositoryItem(
                    manifestUrl = url,
                    name = "Cached plugin",
                    scraperCount = 1,
                    lastUpdated = System.currentTimeMillis(),
                )
            },
            scrapers = urls.map { url ->
                PluginScraper(
                    id = "$url:scraper",
                    repositoryUrl = url,
                    name = "Cached scraper",
                    description = "",
                    version = "1.0.0",
                    filename = "scraper.js",
                    supportedTypes = listOf("movie"),
                    enabled = true,
                    manifestEnabled = true,
                    code = "module.exports = {}",
                )
            },
        )
        state.scrapers.forEach { scraper ->
            assertTrue(PluginStorage.saveScraperCode(1, scraper.id, scraper.code, overwrite = true))
        }
        PluginStorage.saveState(1, Json.encodeToString(state.toStoredPluginsState()))
    }

    private fun respond(body: String) {
        server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody(body))
    }

    private fun manifestWithCodeDigest(sha256: String): String =
        """{"name":"Refreshed plugin","version":"2","scrapers":[{"id":"scraper","name":"Scraper","version":"2","filename":"scraper.js","supportedTypes":["movie"],"sha256":"$sha256"}]}"""

    private fun sha256Hex(value: String): String =
        java.security.MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }

    private suspend fun refreshAllAndWait() {
        PluginRepository.refreshAll()
        withTimeout(5_000) {
            PluginRepository.uiState.first { state -> state.repositories.none { it.isRefreshing } }
        }
    }

    private fun assertPullsOnly(table: String, count: Int = 1) {
        repeat(count) {
            val request = assertNotNull(server.takeRequest(5, TimeUnit.SECONDS))
            assertEquals("GET", request.method)
            assertEquals("/rest/v1/$table", request.requestUrl?.encodedPath)
        }
        assertNull(server.takeRequest(750, TimeUnit.MILLISECONDS))
    }
}
