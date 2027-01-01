package com.nuvio.app.core.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import org.junit.After
import org.junit.Rule
import kotlin.test.Test

/** TV: where the remote lands when a page comes back after the player or a title opened from it. */
class TvFocusMemoryTest {
    @get:Rule
    val compose = createComposeRule()

    private var pageVisible by mutableStateOf(true)
    private var cardVisible by mutableStateOf(true)

    @After
    fun resetTvMode() {
        TvMode.isTv = false
    }

    @Composable
    private fun Page() {
        Column {
            Box(Modifier.size(40.dp).testTag("play").tvInitialFocus().clickable {})
            if (cardVisible) Box(Modifier.size(40.dp).testTag("card").tvFocusMemory().clickable {})
        }
    }

    private fun showPage() {
        TvMode.isTv = true
        compose.setContent {
            val holder = rememberSaveableStateHolder()
            if (pageVisible) holder.SaveableStateProvider("page") { TvFocusMemoryHost { Page() } }
        }
        compose.waitForIdle()
    }

    private fun leaveAndReturn(cardIsStillThere: Boolean = true) {
        compose.runOnIdle { pageVisible = false }
        compose.waitForIdle()
        compose.runOnIdle {
            cardVisible = cardIsStillThere
            pageVisible = true
        }
        // Past the time a page waits for its remembered card.
        compose.mainClock.advanceTimeBy(1_500)
        compose.waitForIdle()
    }

    @Test
    fun theOpenedCardHasTheFocusAgain() {
        showPage()
        compose.onNodeWithTag("card").requestFocus()

        leaveAndReturn()

        compose.onNodeWithTag("card").assertIsFocused()
    }

    @Test
    fun leavingWithPlayReturnsToPlayAndNotToACardVisitedBefore() {
        showPage()
        compose.onNodeWithTag("card").requestFocus()
        compose.onNodeWithTag("play").requestFocus()

        leaveAndReturn()

        compose.onNodeWithTag("play").assertIsFocused()
    }

    @Test
    fun theFocusIsNotLostWhenTheCardIsGone() {
        showPage()
        compose.onNodeWithTag("card").requestFocus()

        leaveAndReturn(cardIsStillThere = false)

        compose.onNodeWithTag("play").assertIsFocused()
    }
}
