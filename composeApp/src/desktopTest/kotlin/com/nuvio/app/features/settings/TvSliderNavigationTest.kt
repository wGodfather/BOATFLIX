package com.nuvio.app.features.settings

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.core.ui.TvMode
import org.junit.After
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/** A Material slider takes UP/DOWN as value changes, so a remote could never get past it. */
@OptIn(ExperimentalTestApi::class)
class TvSliderNavigationTest {
    @get:Rule
    val compose = createComposeRule()

    private val sliders = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)
    private var color = START_COLOR

    @After
    fun resetTvMode() {
        TvMode.isTv = false
    }

    private fun showPicker() {
        TvMode.isTv = true
        compose.setContent {
            NuvioTheme {
                Column {
                    ThemeColorPicker(color = START_COLOR, colorIndex = 0, onColorChanged = { color = it })
                    // Like the rows of the settings pages: full width, and with space above or the slider's touch area overlaps it.
                    Spacer(Modifier.height(24.dp))
                    Box(Modifier.fillMaxWidth().height(50.dp).testTag("below").focusable())
                }
            }
        }
        compose.onAllNodes(sliders).assertCountEquals(3)
        compose.onAllNodes(sliders)[0].requestFocus()
    }

    private fun press(key: Key) {
        compose.onRoot().performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    @Test
    fun downWalksThroughTheSlidersToTheControlBelowWithoutChangingThem() {
        showPicker()

        press(Key.DirectionDown)
        compose.onAllNodes(sliders)[1].assertIsFocused()
        press(Key.DirectionDown)
        compose.onAllNodes(sliders)[2].assertIsFocused()
        press(Key.DirectionUp)
        compose.onAllNodes(sliders)[1].assertIsFocused()
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        compose.onNodeWithTag("below").assertIsFocused()

        assertEquals(START_COLOR, color)
    }

    @Test
    fun leftAndRightStillChangeTheValue() {
        showPicker()

        press(Key.DirectionRight)

        compose.onAllNodes(sliders)[0].assertIsFocused()
        assertNotEquals(START_COLOR, color)
    }

    private companion object {
        const val START_COLOR = 0x3185F5
    }
}
