package com.nuvio.app.features.details

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.player.skip.AutoSkipSegmentType
import com.nuvio.app.features.settings.AutoSkipSegmentSelectionDialog
import com.nuvio.app.features.details.components.DetailTrailersSection
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals

class DetailPackageRegressionTest {
    @get:Rule val compose = createComposeRule()

    @Test fun trailersBecomeVisibleAndTheirCardCanBeSelected() {
        var selected: String? = null
        compose.setContent { NuvioTheme { Column {
            DetailTrailersSection(
                trailers = listOf(MetaTrailer("fixture-trailer", "fixture", "Trailer fixture", "YouTube")),
                onTrailerClick = { selected = it.id },
                modifier = Modifier.fillMaxWidth().testTag("trailers"),
            )
        } } }
        compose.onNodeWithText("Trailer fixture").assertExists()
        compose.onNodeWithContentDescription("Trailer fixture").performClick()
        assertEquals("fixture-trailer", selected)
    }

    @Test fun autoSkipSelectionDialogCanRenderItsLazyItems() {
        var selected: AutoSkipSegmentType? = null
        compose.setContent { NuvioTheme {
            AutoSkipSegmentSelectionDialog(emptySet(), { type, _ -> selected = type }, {})
        } }
        compose.onAllNodes(isToggleable()).onFirst().assertExists().performClick()
        assertEquals(AutoSkipSegmentType.INTRO, selected)
    }
}
