package com.nuvio.app.features.settings

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.nuvio.app.core.ui.NuvioTheme
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals

class TraktIntegrationAccessTest {
    @get:Rule val compose = createComposeRule()
    @Test fun integrationsExposesTheExistingTraktConnectionScreen() {
        var opened = 0
        compose.setContent { NuvioTheme { LazyColumn {
            integrationsContent(false, {}, {}, {}, onTraktClick = { opened++ })
        } } }
        compose.onNodeWithText("Trakt").performClick()
        assertEquals(1, opened)
    }
}
