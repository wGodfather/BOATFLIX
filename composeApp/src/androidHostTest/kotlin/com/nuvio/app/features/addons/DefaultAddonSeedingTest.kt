package com.nuvio.app.features.addons

import android.content.Context
import org.junit.After
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DefaultAddonSeedingTest {
    private val otherAddon = "https://other.example/manifest.json"

    @Before
    fun setUp() {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("nuvio_addons", Context.MODE_PRIVATE).edit().clear().commit()
        AddonStorage.initialize(context)
        AddonRepository.clearLocalState()
        // Disabled addons are listed without loading their manifest, which keeps the test off the network.
        AddonStorage.saveAddonEnabledStates(1, mapOf(BOAT_ADDON_MANIFEST_URL to false, otherAddon to false))
    }

    @After
    fun tearDown() = AddonRepository.clearLocalState()

    private fun loadedUrls(): List<String> {
        AddonRepository.clearLocalState()
        AddonRepository.initialize()
        return AddonRepository.uiState.value.addons.map { it.manifestUrl }
    }

    @Test
    fun aFirstStartListsTheBoatAddon() {
        assertEquals(listOf(BOAT_ADDON_MANIFEST_URL), loadedUrls())
        assertEquals(listOf(BOAT_ADDON_MANIFEST_URL), AddonStorage.loadInstalledAddonUrls(1))
    }

    @Test
    fun anExistingInstallKeepsItsAddonsAndOrder() {
        AddonStorage.saveInstalledAddonUrls(1, listOf(otherAddon))
        assertEquals(listOf(otherAddon, BOAT_ADDON_MANIFEST_URL), loadedUrls())
    }

    @Test
    fun anAlreadyInstalledBoatAddonIsNotDoubled() {
        AddonStorage.saveInstalledAddonUrls(1, listOf(BOAT_ADDON_MANIFEST_URL, otherAddon))
        assertEquals(listOf(BOAT_ADDON_MANIFEST_URL, otherAddon), loadedUrls())
    }

    @Test
    fun aRemovedBoatAddonStaysRemoved() {
        loadedUrls()
        AddonRepository.removeAddon(BOAT_ADDON_MANIFEST_URL)
        assertTrue(loadedUrls().isEmpty())
    }
}
