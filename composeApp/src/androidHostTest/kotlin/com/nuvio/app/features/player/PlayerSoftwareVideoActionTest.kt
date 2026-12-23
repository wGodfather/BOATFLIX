package com.nuvio.app.features.player

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w640dp-h360dp-land")
class PlayerSoftwareVideoActionTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun aMissingPictureCanBeReportedFromTheControls() {
        var reports = 0
        showControls(SoftwareVideoAction(software = false) { reports += 1 })
        compose.onNodeWithText("No picture?").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, reports) }
        compose.onNodeWithText("Use device decoder").assertDoesNotExist()
    }

    @Test
    fun inTheSoftwarePlayerTheReportCanBeTakenBack() {
        var takenBack = 0
        showControls(SoftwareVideoAction(software = true) { takenBack += 1 }, useLegacyLayout = true)
        compose.onNodeWithText("Use device decoder").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, takenBack) }
    }

    @Test
    fun withoutAChoiceTheControlsOfferNeither() {
        showControls(null)
        compose.onNodeWithText("No picture?").assertDoesNotExist()
        compose.onNodeWithText("Use device decoder").assertDoesNotExist()
    }

    private fun showControls(action: SoftwareVideoAction?, useLegacyLayout: Boolean = false) {
        compose.setContent {
            NuvioTheme {
                PlayerControlsShell(
                    title = "Film",
                    streamTitle = "",
                    providerName = "",
                    seasonNumber = null,
                    episodeNumber = null,
                    episodeTitle = null,
                    playbackSnapshot = PlayerPlaybackSnapshot(isLoading = false, isPlaying = true, durationMs = 120_000L),
                    displayedPositionMs = 0L,
                    metrics = PlayerLayoutMetrics.fromWidth(640.dp),
                    resizeMode = PlayerResizeMode.Fit,
                    isLocked = false,
                    useLegacyLayout = useLegacyLayout,
                    onLockToggle = {},
                    onBack = {},
                    onTogglePlayback = {},
                    onSeekBack = {},
                    onSeekForward = {},
                    onResizeModeClick = {},
                    onSpeedClick = {},
                    onSubtitleClick = {},
                    onAudioClick = {},
                    softwareVideoAction = action,
                    onScrubChange = {},
                    onScrubFinished = {},
                    horizontalSafePadding = 0.dp,
                )
            }
        }
    }
}
