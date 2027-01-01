package com.nuvio.app.features.settings

import androidx.compose.ui.test.junit4.createComposeRule
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.settings_advanced_clear_cw_cache
import nuvio.composeapp.generated.resources.settings_p2p_profile_title
import nuvio.composeapp.generated.resources.settings_p2p_title
import nuvio.composeapp.generated.resources.settings_p2p_upload_title
import nuvio.composeapp.generated.resources.settings_playback_engine
import nuvio.composeapp.generated.resources.settings_playback_subtitle_outline
import nuvio.composeapp.generated.resources.settings_playback_subtitle_size
import nuvio.composeapp.generated.resources.settings_playback_subtitle_text_color
import org.jetbrains.compose.resources.stringResource
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SettingsSearchCoverageTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun theSearchFieldIsVisibleWhereItCannotBePulledDown() {
        assertTrue(showsSettingsSearchAtOnce)
    }

    @Test
    fun p2pAndSubtitleSettingsAreFound() {
        var entries = emptyList<SettingsSearchEntry>()
        var expected = emptyList<String>()
        var androidOnly = emptyList<String>()
        compose.setContent {
            entries = settingsSearchEntries(
                isTablet = true,
                pluginsEnabled = true,
                downloadsEnabled = true,
                notificationsEnabled = true,
                externalPlayerSupported = true,
                supportersContributorsPageEnabled = true,
                accountDeletionEnabled = true,
                personalMediaAddonCopyEnabled = false,
                liquidGlassNativeTabBarSupported = false,
                switchProfileAvailable = true,
                checkForUpdatesAvailable = true,
            )
            expected = listOf(
                stringResource(Res.string.settings_p2p_title),
                stringResource(Res.string.settings_p2p_upload_title),
                stringResource(Res.string.settings_playback_subtitle_size),
                stringResource(Res.string.settings_playback_subtitle_text_color),
                stringResource(Res.string.settings_playback_subtitle_outline),
                stringResource(Res.string.settings_advanced_clear_cw_cache),
            )
            androidOnly = listOf(
                stringResource(Res.string.settings_p2p_profile_title),
                stringResource(Res.string.settings_playback_engine),
            )
        }
        compose.waitForIdle()

        compose.runOnIdle {
            val titles = entries.map { it.title }
            expected.forEach { assertTrue(it in titles, it) }
            // Their rows do not exist on the desktop, so a result would lead nowhere.
            androidOnly.forEach { assertFalse(it in titles, it) }
            assertEquals(emptyList(), entries.groupBy { it.key }.filterValues { it.size > 1 }.keys.toList())
        }
    }
}
