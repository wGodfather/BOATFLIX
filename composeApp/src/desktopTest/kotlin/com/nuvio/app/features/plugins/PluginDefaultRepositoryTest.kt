package com.nuvio.app.features.plugins

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class PluginDefaultRepositoryTest {
    private val isDefault: (String) -> Boolean = PluginRepository::isDefaultPluginRepositoryUrl
    private val otherUrl = "https://plugins.example/manifest.json"

    @Test
    fun boatRepositoryIsSeededOnFirstLoad() {
        val seeded = PluginsUiState().withDefaultRepositorySeeded(isDefault)

        val repository = seeded.repositories.single()
        assertEquals(BOAT_PLUGIN_REPOSITORY_URL, repository.manifestUrl)
        assertEquals(0L, repository.lastUpdated)
        assertTrue(seeded.defaultRepositorySeeded)
        assertTrue(seeded.defaultRepositoryPendingSync)
    }

    @Test
    fun boatRepositoryIsAppendedForExistingInstallWithOtherRepositories() {
        val existing = PluginsUiState(repositories = listOf(repository(otherUrl)))

        val seeded = existing.withDefaultRepositorySeeded(isDefault)

        assertEquals(listOf(otherUrl, BOAT_PLUGIN_REPOSITORY_URL), seeded.repositories.map { it.manifestUrl })
        assertTrue(seeded.defaultRepositorySeeded)
    }

    @Test
    fun boatRepositoryIsNotDuplicatedWhenAlreadyPresent() {
        listOf(
            BOAT_PLUGIN_REPOSITORY_URL,
            "https://raw.githubusercontent.com/wGodfather/BOAT/main/",
            "https://raw.githubusercontent.com/wGodfather/BOAT/main",
            "$BOAT_PLUGIN_REPOSITORY_URL?v=2",
        ).forEach { manualUrl ->
            val existing = PluginsUiState(repositories = listOf(repository(otherUrl), repository(manualUrl)))

            val seeded = existing.withDefaultRepositorySeeded(isDefault)

            assertEquals(existing.repositories, seeded.repositories, manualUrl)
            assertTrue(seeded.defaultRepositorySeeded, manualUrl)
            assertFalse(seeded.defaultRepositoryPendingSync, manualUrl)
        }
    }

    @Test
    fun removedBoatRepositoryIsNotSeededAgain() {
        val removed = PluginsUiState(
            repositories = listOf(repository(otherUrl)),
            defaultRepositorySeeded = true,
        )

        assertSame(removed, removed.withDefaultRepositorySeeded(isDefault))
    }

    @Test
    fun pullKeepsSeededBoatRepositoryUntilServerHasIt() {
        val seeded = PluginsUiState(repositories = listOf(repository(otherUrl)))
            .withDefaultRepositorySeeded(isDefault)

        assertEquals(listOf(BOAT_PLUGIN_REPOSITORY_URL), seeded.pendingDefaultRepositoryUrls(emptyList(), isDefault))
        assertEquals(listOf(BOAT_PLUGIN_REPOSITORY_URL), seeded.pendingDefaultRepositoryUrls(listOf(otherUrl), isDefault))
        assertTrue(seeded.pendingDefaultRepositoryUrls(listOf(otherUrl, BOAT_PLUGIN_REPOSITORY_URL), isDefault).isEmpty())
    }

    @Test
    fun pullDoesNotKeepBoatRepositoryOnceSynced() {
        val synced = PluginsUiState(
            repositories = listOf(repository(BOAT_PLUGIN_REPOSITORY_URL)),
            defaultRepositorySeeded = true,
            defaultRepositoryPendingSync = false,
        )

        assertTrue(synced.pendingDefaultRepositoryUrls(emptyList(), isDefault).isEmpty())
    }

    @Test
    fun onlyTheBoatManifestIsTheDefaultRepository() {
        assertTrue(isDefault(BOAT_PLUGIN_REPOSITORY_URL))
        assertFalse(isDefault(otherUrl))
        assertFalse(isDefault("https://raw.githubusercontent.com/wGodfather/BOAT/dev/manifest.json"))
        assertFalse(isDefault(""))
    }

    private fun repository(url: String) = PluginRepositoryItem(manifestUrl = url, name = "Repo")
}
