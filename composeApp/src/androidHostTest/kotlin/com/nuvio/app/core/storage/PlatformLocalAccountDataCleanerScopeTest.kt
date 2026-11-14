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

        PlatformLocalAccountDataCleaner.wipe()

        assertNull(prefs("nuvio_library").getString("library_payload_1", null))
        assertEquals("[download]", prefs("nuvio_downloads").getString("downloads_payload_1", null))
        assertEquals("tr", prefs("nuvio_theme_settings").getString("selected_app_language", null))
        assertNull(prefs("nuvio_theme_settings").getString("selected_theme_1", null))
        assertEquals("pending", prefs("nuvio_player_settings").getString("pending_external_playback", null))
        assertEquals(false, prefs("nuvio_player_settings").contains("subtitle_bold_2"))
    }

    private fun prefs(name: String) = context.getSharedPreferences(name, Context.MODE_PRIVATE)

    private fun clearTouchedPreferences() {
        touchedPreferences.forEach { prefs(it).edit().clear().commit() }
    }
}
