package com.nuvio.app.features.library

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.nuvio.app.core.ui.LocalScreenActive
import com.nuvio.app.core.ui.NuvioTheme
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import org.junit.Rule
import org.junit.Test

class LibraryDefaultDownloadsTest {
    @get:Rule val compose = createComposeRule()
    @Test fun enteringLibrarySelectsDownloadsButSavedIsStillAccessible() {
        val active = mutableStateOf(true)
        var downloads = ""; var saved = ""
        compose.setContent { NuvioTheme {
            downloads = stringResource(Res.string.compose_settings_root_downloads_title)
            saved = stringResource(Res.string.library_source_saved)
            CompositionLocalProvider(LocalScreenActive provides active.value) { LibraryScreen() }
        } }
        compose.onNodeWithText(downloads).assertIsSelected()
        compose.onNodeWithText(saved).performClick()
        compose.onNodeWithText(saved).assertIsSelected()
        compose.runOnIdle { active.value = false }
        compose.runOnIdle { active.value = true }
        compose.onNodeWithText(downloads).assertIsSelected()
    }
}
