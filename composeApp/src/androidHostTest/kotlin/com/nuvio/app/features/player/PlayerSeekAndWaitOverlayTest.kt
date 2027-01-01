package com.nuvio.app.features.player

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w640dp-h360dp-land")
class PlayerSeekAndWaitOverlayTest {
    @get:Rule
    val compose = createComposeRule()

    private val feedback = mutableStateOf<GestureFeedbackState?>(null)
    private val loading = mutableStateOf(false)
    private val controlsVisible = mutableStateOf(false)

    @Test
    fun theDefaultLayoutShowsWhereASeekLeads() {
        showOverlays()
        compose.runOnIdle {
            feedback.value = GestureFeedbackState(message = "12:34", icon = GestureFeedbackIcon.SeekForward)
        }
        compose.onNodeWithText("12:34").assertIsDisplayed()
    }

    @Test
    fun aLongWaitIsShownAndAShortOneIsNot() {
        compose.mainClock.autoAdvance = false
        showOverlays()
        setLoading(true)
        compose.mainClock.advanceTimeBy(PlayerWaitingIndicatorDelayMs - 200L)
        compose.onNodeWithContentDescription("Buffering…").assertDoesNotExist()
        compose.mainClock.advanceTimeBy(400L)
        compose.onNodeWithContentDescription("Buffering…").assertExists()

        setLoading(false)
        compose.mainClock.advanceTimeBy(100L)
        compose.onNodeWithContentDescription("Buffering…").assertDoesNotExist()
    }

    @Test
    fun withTheControlsOpenThePlayButtonShowsTheWait() {
        compose.mainClock.autoAdvance = false
        controlsVisible.value = true
        showOverlays()
        setLoading(true)
        compose.mainClock.advanceTimeBy(PlayerWaitingIndicatorDelayMs * 3)
        compose.onNodeWithContentDescription("Buffering…").assertDoesNotExist()
    }

    /** The clock stands still in these tests, so the change has to be announced before the next frame. */
    private fun setLoading(value: Boolean) = compose.runOnUiThread {
        loading.value = value
        Snapshot.sendApplyNotifications()
    }

    private fun showOverlays() {
        compose.setContent {
            NuvioTheme {
                Box(Modifier.size(640.dp, 360.dp)) {
                    PlayerPlaybackOverlays(
                        playerControlsLocked = false,
                        useLegacyLayout = false,
                        lockedOverlayVisible = false,
                        playbackSnapshot = PlayerPlaybackSnapshot(isLoading = loading.value, durationMs = 3_600_000L),
                        displayedPositionMs = 0L,
                        metrics = PlayerLayoutMetrics.fromWidth(640.dp),
                        horizontalSafePadding = 0.dp,
                        onUnlock = {},
                        showOpeningOverlay = false,
                        backdropArtwork = null,
                        logo = null,
                        title = "Film",
                        onBackWithProgress = {},
                        openingLoadingMessage = null,
                        p2pInitialLoadingProgress = null,
                        showP2pRebufferStats = false,
                        p2pRebufferMessage = null,
                        p2pRebufferProgress = null,
                        currentGestureFeedback = feedback.value,
                        renderedGestureFeedback = feedback.value,
                        initialLoadCompleted = true,
                        pausedOverlayVisible = false,
                        activeSkipInterval = null,
                        skipsToPostCredits = false,
                        skipIntervalDismissed = false,
                        controlsVisible = controlsVisible.value,
                        onSkipInterval = {},
                        onDismissSkipInterval = {},
                        sliderEdgePadding = 20.dp,
                        overlayBottomPadding = 84.dp,
                        isSeries = false,
                        nextEpisodeInfo = null,
                        showNextEpisodeCard = false,
                        nextEpisodeAutoPlaySearching = false,
                        nextEpisodeAutoPlaySourceName = null,
                        nextEpisodeAutoPlayCountdown = null,
                        blurUnwatchedEpisodes = false,
                        onPlayNextEpisode = {},
                        onDismissNextEpisode = {},
                        errorMessage = null,
                        onDismissError = {},
                    )
                }
            }
        }
    }
}
