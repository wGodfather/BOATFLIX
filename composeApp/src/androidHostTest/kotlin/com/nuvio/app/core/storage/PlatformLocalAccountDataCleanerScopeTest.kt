package com.nuvio.app.core.storage

import android.app.Application
import android.content.Context
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PlatformLocalAccountDataCleanerScopeTest {
    private lateinit var context: Context
    private val touchedPreferences = listOf(
        "nuvio_library",
        "nuvio_downloads",
        "nuvio_theme_settings",
        "nuvio_player_settings",
        "nuvio_addons",
        "nuvio_mdblist_auth",
        "nuvio_plugins",
        "nuvio_search_history",
        "nuvio_tmdb_settings",
        "torrent_settings",
    )

    @BeforeTest
    fun initialize() {
        context = RuntimeEnvironment.getApplication()
        clearTouchedPreferences()
        PlatformLocalAccountDataCleaner.initialize(context)
    }

    @AfterTest
    fun cleanUp() {
        clearTouchedPreferences()
    }

    @Test
    fun wipeKeepsDownloadsAndDeviceSettingsButClearsAccountData() {
        prefs("nuvio_library").edit().putString("library_payload_1", "[movie]").commit()
        prefs("nuvio_downloads").edit().putString("downloads_payload_1", "[download]").commit()
        prefs("nuvio_theme_settings").edit()
            .putString("selected_app_language", "tr")
            .putString("selected_theme_1", "DARK")
            .commit()
        prefs("nuvio_player_settings").edit()
            .putString("pending_external_playback", "pending")
            .putBoolean("subtitle_bold_2", true)
            .commit()
        prefs("nuvio_search_history").edit().putString("search_history_payload_1", "[search]").commit()
        prefs("nuvio_tmdb_settings").edit().putString("tmdb_api_key_1", "key").commit()

        PlatformLocalAccountDataCleaner.wipe()

        assertEquals(false, prefs("nuvio_search_history").contains("search_history_payload_1"))
        assertEquals(false, prefs("nuvio_tmdb_settings").contains("tmdb_api_key_1"))

        assertNull(prefs("nuvio_library").getString("library_payload_1", null))
        assertEquals("[download]", prefs("nuvio_downloads").getString("downloads_payload_1", null))
        assertEquals("tr", prefs("nuvio_theme_settings").getString("selected_app_language", null))
        assertNull(prefs("nuvio_theme_settings").getString("selected_theme_1", null))
        assertEquals("pending", prefs("nuvio_player_settings").getString("pending_external_playback", null))
        assertEquals(false, prefs("nuvio_player_settings").contains("subtitle_bold_2"))
    }

    @Test
    fun removingAProfileKeepsOtherProfilesDownloadsAndSharedKeys() {
        val perProfile = listOf(
            "nuvio_library" to "library_payload_",
            "nuvio_addons" to "installed_manifest_urls_",
            "nuvio_addons" to "default_addon_seeded_",
            "nuvio_mdblist_auth" to "profile.",
            "nuvio_plugins" to "plugins_state_",
            "nuvio_search_history" to "search_history_payload_",
            "nuvio_tmdb_settings" to "tmdb_enabled_",
            "nuvio_theme_settings" to "selected_theme_",
            "nuvio_player_settings" to "subtitle_bold_",
            "torrent_settings" to "p2p_enabled_",
        )
        perProfile.forEach { (name, key) ->
            listOf(1, 2, 12).forEach { id -> prefs(name).edit().putString("$key$id", "of $id").commit() }
        }
        prefs("nuvio_downloads").edit().putString("downloads_payload_2", "[download]").commit()
        prefs("nuvio_plugins").edit().putString("settings_scraper_2", "shared").commit()
        prefs("nuvio_theme_settings").edit().putString("selected_app_language", "tr").commit()
        val scraperCode = context.filesDir.resolve("nuvio_plugin_scrapers")
        listOf(1, 2).forEach { id ->
            scraperCode.resolve("$id").mkdirs()
            scraperCode.resolve("$id/scraper.js").writeText("code")
        }

        PlatformLocalAccountDataCleaner.removeProfile(2)

        perProfile.forEach { (name, key) ->
            assertNull(prefs(name).getString("${key}2", null), "$name/$key")
            listOf(1, 12).forEach { id -> assertEquals("of $id", prefs(name).getString("$key$id", null)) }
        }
        assertEquals("[download]", prefs("nuvio_downloads").getString("downloads_payload_2", null))
        assertEquals("shared", prefs("nuvio_plugins").getString("settings_scraper_2", null))
        assertEquals("tr", prefs("nuvio_theme_settings").getString("selected_app_language", null))
        assertEquals(false, scraperCode.resolve("2").exists())
        assertEquals(true, scraperCode.resolve("1/scraper.js").exists())
        scraperCode.deleteRecursively()
    }

    private fun prefs(name: String) = context.getSharedPreferences(name, Context.MODE_PRIVATE)

    private fun clearTouchedPreferences() {
        touchedPreferences.forEach { prefs(it).edit().clear().commit() }
    }
}
