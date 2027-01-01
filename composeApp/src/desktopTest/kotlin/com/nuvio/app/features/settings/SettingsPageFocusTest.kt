package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.requestFocus
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.core.ui.TvMode
import org.junit.After
import org.junit.Rule
import kotlin.test.Test

/** TV: going back from a settings page must leave the remote on the row that opened it. */
class SettingsPageFocusTest {
    @get:Rule
    val compose = createComposeRule()

    private var page by mutableStateOf(SettingsPage.Root)

    @After
    fun resetTvMode() {
        TvMode.isTv = false
    }

    private fun row(title: String) = compose.onNode(hasText(title) and hasClickAction())

    private fun open(target: SettingsPage) {
        compose.runOnIdle { page = target }
        compose.waitForIdle()
    }

    private fun showPages() {
        TvMode.isTv = true
        compose.setContent {
            val holder = rememberSaveableStateHolder()
            NuvioTheme {
                holder.SettingsPageState(page) {
                    Column {
                        SettingsNavigationRow("${page.name} first", null, isTablet = true, onClick = {})
                        SettingsNavigationRow("${page.name} second", null, isTablet = true, onClick = {})
                        SettingsNavigationRow("${page.name} third", null, isTablet = true, onClick = {})
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun theRowThatWasLeftHasTheFocusAgain() {
        showPages()
        row("Root second").requestFocus()

        open(SettingsPage.Appearance)
        row("Appearance third").requestFocus()
        open(SettingsPage.Streams)
        open(SettingsPage.Appearance)
        row("Appearance third").assertIsFocused()

        open(SettingsPage.Root)
        row("Root second").assertIsFocused()
    }
}
