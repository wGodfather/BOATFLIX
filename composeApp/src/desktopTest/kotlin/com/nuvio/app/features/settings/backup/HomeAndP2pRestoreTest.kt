package com.nuvio.app.features.settings.backup

import com.nuvio.app.core.storage.DesktopStorage
import com.nuvio.app.features.addons.AddonCatalog
import com.nuvio.app.features.addons.AddonManifest
import com.nuvio.app.features.addons.ManagedAddon
import com.nuvio.app.features.home.HomeCatalogSettingsRepository
import com.nuvio.app.features.home.HomeCatalogSettingsStorage
import com.nuvio.app.features.home.HomeRepository
import com.nuvio.app.features.p2p.P2pCacheSize
import com.nuvio.app.features.p2p.P2pSettingsRepository
import com.nuvio.app.features.p2p.P2pTorrentProfile
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HomeAndP2pRestoreTest {
    // Writes settings, so it only runs on the test data directory.
    private val usesTestData = System.getProperty(DesktopStorage.DATA_DIR_PROPERTY) != null

    @BeforeTest
    fun start() {
        assumeTrue(usesTestData)
        clear()
        HomeCatalogSettingsRepository.setHeroEnabled(false)
    }

    @AfterTest
    fun clear() {
        if (!usesTestData) return
        HomeCatalogSettingsRepository.clearLocalState()
        HomeCatalogSettingsStorage.savePayload("")
        HomeRepository.clear()
        P2pSettingsRepository.setEnableUpload(true)
        P2pSettingsRepository.setHideTorrentStats(false)
        P2pSettingsRepository.setTorrentProfile(P2pTorrentProfile.BALANCED)
        P2pSettingsRepository.setCacheSize(P2pCacheSize.GB_2)
        P2pSettingsRepository.setWarnOnMetered(true)
    }

    private fun addon(vararg catalogs: String) = ManagedAddon(
        manifestUrl = "https://example.com/manifest.json",
        manifest = AddonManifest(
            id = "test",
            name = "Catalogs",
            description = "",
            version = "1",
            resources = emptyList(),
            types = listOf("movie"),
            catalogs = catalogs.map { AddonCatalog(type = "movie", id = it, name = it) },
            transportUrl = "https://example.com",
        ),
    )

    private fun ownItems() = HomeCatalogSettingsRepository.uiState.value.items.filter { it.key.startsWith("test:") }

    @Test
    fun theHomeLayoutComesBackWhileTheCatalogsAreKnown() = runBlocking {
        HomeCatalogSettingsRepository.syncCatalogs(listOf(addon("first", "second")))
        HomeCatalogSettingsRepository.moveUp("test:movie:second")
        HomeCatalogSettingsRepository.setEnabled("test:movie:first", false)
        HomeCatalogSettingsRepository.setCustomTitle("test:movie:second", "Mine")
        HomeCatalogSettingsRepository.setHideUnreleasedContent(true)
        val wanted = ownItems()
        val backup = homeLayoutForBackup(HomeCatalogSettingsStorage.loadPayload().orEmpty())

        HomeCatalogSettingsRepository.resetToDefaults()
        assertTrue(ownItems() != wanted)
        HomeCatalogSettingsRepository.applyBackupPayload(backup)

        // Not empty until the add-ons change, which is what a plain reload of the stored settings would give.
        assertEquals(wanted, ownItems())
        assertEquals(listOf("Mine", false), listOf(ownItems().first().customTitle, ownItems().last().enabled))
        assertTrue(HomeCatalogSettingsRepository.uiState.value.hideUnreleasedContent)
        assertFalse(HomeCatalogSettingsRepository.uiState.value.heroEnabled)
    }

    @Test
    fun theLayoutOfAnAddonThatIsInstalledAfterTheRestoreWaitsForIt() = runBlocking {
        HomeCatalogSettingsRepository.syncCatalogs(listOf(addon("first")))
        HomeCatalogSettingsRepository.applyBackupPayload(
            """{"heroEnabled":false,"items":[{"key":"test:movie:late","customTitle":"Late","enabled":false,"order":0}]}""",
        )

        HomeCatalogSettingsRepository.syncCatalogs(listOf(addon("first", "late")))

        val late = ownItems().single { it.key == "test:movie:late" }
        assertEquals("Late", late.customTitle)
        assertFalse(late.enabled)
    }

    @Test
    fun p2pSettingsComeBackWithoutTurningP2pOn() {
        P2pSettingsRepository.setEnableUpload(false)
        P2pSettingsRepository.setTorrentProfile(P2pTorrentProfile.SOFT)
        P2pSettingsRepository.setCacheSize(P2pCacheSize.GB_10)
        P2pSettingsRepository.setWarnOnMetered(false)
        val enabledBefore = P2pSettingsRepository.uiState.value.p2pEnabled
        val wanted = P2pSettingsRepository.uiState.value
        val backup = wanted.copy(p2pEnabled = !enabledBefore).toBackupPayload()
        clear()

        applyP2pBackupPayload(backup)

        assertEquals(wanted, P2pSettingsRepository.uiState.value)
    }
}
