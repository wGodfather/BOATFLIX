package com.nuvio.app.features.details

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.features.details.components.DesktopDetailBackdrop
import com.nuvio.app.features.details.components.DesktopDetailHero
import com.nuvio.app.features.details.components.HeroTitle
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.tmdb.TmdbEntityKind
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_retry
import org.jetbrains.compose.resources.stringResource
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalSharedTransitionApi::class)
class DetailPageOpeningTest {
    @get:Rule val compose = createComposeRule()

    private val preview = MetaPreview(
        id = "tt1",
        type = "movie",
        name = "Kış Uykusu",
        description = "Bir otelde geçen kış.",
        genres = listOf("Dram"),
    )

    @Test fun theClickedTitleIsReadableBeforeAnythingIsLoadedAndCannotBePlayedYet() {
        var isPreview by mutableStateOf(true)
        compose.setContent { NuvioTheme {
            DesktopDetailHero(
                meta = preview.toPreviewDetails(),
                // Off: looking up a rating would need the network.
                showOverallRatings = false,
                isMdbListActive = false,
                playButtonLabel = "Oynat",
                isSaved = false,
                isWatched = false,
                onHeightChanged = {},
                heroTrailerSourceUrl = null,
                heroTrailerReady = false,
                heroTrailerMuted = true,
                onHeroTrailerMuteToggle = {},
                onPlayClick = {},
                onPlayLongClick = null,
                onWatchedClick = {},
                onSaveClick = {},
                onSaveLongClick = null,
                isPreview = isPreview,
            )
        } }
        compose.onNodeWithText("Kış Uykusu").assertExists()
        compose.onNodeWithText("Bir otelde geçen kış.").assertExists()
        compose.onNodeWithText("Oynat").assertDoesNotExist()
        val titleBefore = compose.onNodeWithText("Kış Uykusu").fetchSemanticsNode().positionInRoot

        compose.runOnIdle { isPreview = false }
        compose.onNodeWithText("Oynat").assertExists()
        // The loaded page must not push the title somewhere else.
        assertEquals(titleBefore, compose.onNodeWithText("Kış Uykusu").fetchSemanticsNode().positionInRoot)
    }

    @Test fun theTitleStaysAsTextWhileItsLogoIsNotThere() {
        compose.setContent { NuvioTheme {
            HeroTitle(
                // A file that does not exist: it fails without a connection.
                logoUrl = "file://nowhere/logo.png",
                logoContentDescription = "logo",
                logoModifier = Modifier,
                logoAlignment = Alignment.Center,
                alignment = Alignment.BottomStart,
            ) { Text("Kış Uykusu") }
        } }
        compose.onNodeWithText("Kış Uykusu").assertExists()
        compose.waitForIdle()
        compose.onNodeWithText("Kış Uykusu").assertExists()
    }

    @Test fun theBackdropColourFadesWithoutComposingThePageAgain() {
        var colour by mutableStateOf(Color.Black)
        var compositions = 0
        val backgroundColor = { colour }
        compose.setContent { NuvioTheme { Box(Modifier.fillMaxSize()) {
            compositions++
            DesktopDetailBackdrop(
                meta = preview.toPreviewDetails(),
                viewportHeight = 600.dp,
                heroTrailerSourceUrl = null,
                heroTrailerSourceAudioUrl = null,
                heroTrailerReady = false,
                heroTrailerPlayWhenReady = false,
                heroTrailerMuted = true,
                backgroundColor = backgroundColor,
                onHeroTrailerReady = {},
                onHeroTrailerEnded = {},
                onHeroTrailerError = {},
            )
        } } }
        compose.waitForIdle()
        val before = compositions

        compose.runOnIdle { colour = Color.Red }
        compose.waitForIdle()

        assertEquals(before, compositions)
    }

    @Test fun retryOnThePersonPageLoadsAgain() {
        var loads = 0
        var retry = ""
        compose.setContent { NuvioTheme {
            retry = stringResource(Res.string.action_retry)
            PersonDetailScreen(
                personId = 1,
                personName = "Nuri Bilge Ceylan",
                onBack = {},
                onOpenMeta = {},
                loadPerson = {
                    loads++
                    null
                },
            )
        } }
        compose.waitUntil(5_000) { loads == 1 }
        compose.onNodeWithText(retry).performClick()
        compose.waitUntil(5_000) { loads == 2 }
        compose.onNodeWithText(retry).assertExists()
    }

    @Test fun retryOnTheStudioPageLoadsAgain() {
        var loads = 0
        var retry = ""
        compose.setContent { NuvioTheme {
            retry = stringResource(Res.string.action_retry)
            TmdbEntityBrowseScreen(
                entityKind = TmdbEntityKind.COMPANY,
                entityId = 1,
                entityName = "Zeyno Film",
                sourceType = "movie",
                onBack = {},
                onOpenMeta = {},
                loadEntity = {
                    loads++
                    null
                },
            )
        } }
        compose.waitUntil(5_000) { loads == 1 }
        compose.waitForIdle()
        compose.onNodeWithText(retry).performClick()
        compose.waitUntil(5_000) { loads == 2 }
    }
}
