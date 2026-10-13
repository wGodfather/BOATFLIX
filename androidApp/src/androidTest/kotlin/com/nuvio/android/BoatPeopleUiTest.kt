package com.nuvio.android

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nuvio.app.MainActivity
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.details.MetaPerson
import com.nuvio.app.features.details.components.DetailCastSection
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Tests click identity for cast and crew separately, including a person in both roles. */
@OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)
@RunWith(AndroidJUnit4::class)
class BoatPeopleUiTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun actorAndDirectorCardsRemainIndependentlyInteractive() {
        var selected: MetaPerson? = null
        val actor = MetaPerson("Fixture Actor", "Harvey", tmdbId = 42)
        val director = MetaPerson("Fixture Director", "Director", tmdbId = 55)
        compose.activityRule.scenario.onActivity { activity -> activity.setContent {
            NuvioTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    DetailCastSection(listOf(actor), listOf(director), onCastClick = { person, _ -> selected = person })
                }
            }
        } }
        compose.onNodeWithText(actor.name).assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(42, selected?.tmdbId) }
        compose.onNodeWithText(director.name).performScrollTo().assertIsDisplayed().performClick()
        compose.runOnIdle {
            assertEquals(55, selected?.tmdbId)
            assertEquals("Director", selected?.role)
        }
    }
}
