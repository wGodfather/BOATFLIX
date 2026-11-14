package com.nuvio.app.features.updater

import android.app.Application
import android.content.Context
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// The full Android build updates from BOATFLIX's own GitHub releases, which are all
// published as pre-releases with "1.43"-style versions, so it has one channel that
// follows every release (as the desktop build does) and hides the channel picker.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class UpdatePreferencesTest {
    @BeforeTest
    fun initialize() {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("nuvio_updater", Context.MODE_PRIVATE).edit().clear().commit()
        AndroidAppUpdaterPlatform.initialize(context)
    }

    @Test
    fun everyBuildVersionFollowsAllReleases() {
        assertTrue(AppUpdaterPlatform.hasSingleUpdateChannel)
        assertEquals(UpdateChannel.ALL_RELEASES, UpdatePreferences("1.1.0-beta.1").channel.value)
        assertEquals("all", AppUpdaterPlatform.getUpdateChannel())
        assertEquals(UpdateChannel.ALL_RELEASES, UpdatePreferences("1.1.0").channel.value)
    }

    @Test
    fun aStableOrBetaChoiceCannotNarrowTheSingleChannel() {
        val preferences = UpdatePreferences("1.1.0-beta.1")
        preferences.setChannel(UpdateChannel.STABLE)

        assertEquals(UpdateChannel.ALL_RELEASES, preferences.channel.value)
        assertEquals("all", AppUpdaterPlatform.getUpdateChannel())
        assertEquals(UpdateChannel.ALL_RELEASES, UpdatePreferences("1.1.0-beta.2").channel.value)
    }

    @Test
    fun selectingAChannelKeepsTheIgnoredRelease() {
        val preferences = UpdatePreferences("1.1.0")
        AppUpdaterPlatform.setIgnoredTag("1.2.0")
        preferences.setChannel(UpdateChannel.BETA)

        assertEquals("1.2.0", AppUpdaterPlatform.getIgnoredTag())
        assertEquals(UpdateChannel.ALL_RELEASES, preferences.channel.value)
        assertEquals(UpdateChannel.ALL_RELEASES, UpdatePreferences("1.1.0").channel.value)
    }

    @Test
    fun initializationAndReselectingChannelPreserveIgnoredRelease() {
        AppUpdaterPlatform.setIgnoredTag("1.2.0")
        val preferences = UpdatePreferences("1.1.0")
        preferences.setChannel(UpdateChannel.STABLE)

        assertEquals("1.2.0", AppUpdaterPlatform.getIgnoredTag())
    }

    @Test
    fun anInvalidOrNarrowerSavedChannelIsReplacedBySingleChannel() {
        listOf("unknown", "stable", "beta").forEach { saved ->
            AppUpdaterPlatform.setUpdateChannel(saved)

            assertEquals(UpdateChannel.ALL_RELEASES, UpdatePreferences("1.1.0-beta.1").channel.value)
            assertEquals("all", AppUpdaterPlatform.getUpdateChannel())
        }
    }
}
