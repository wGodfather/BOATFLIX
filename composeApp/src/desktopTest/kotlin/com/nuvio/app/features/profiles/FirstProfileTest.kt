package com.nuvio.app.features.profiles

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.storage.DesktopStorage
import com.nuvio.app.core.ui.NuvioTheme
import kotlinx.coroutines.runBlocking
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.compose_profile_add_profile
import nuvio.composeapp.generated.resources.profile_manage_profiles
import org.jetbrains.compose.resources.stringResource
import org.junit.Assume.assumeTrue
import org.junit.Rule
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A new guest has no profile: the page has to offer the only thing that can be done there. */
class FirstProfileTest {
    @get:Rule
    val compose = createComposeRule()

    // The screen reads and writes profile data, so it only runs on the test data directory.
    private val usesTestData = System.getProperty(DesktopStorage.DATA_DIR_PROPERTY) != null

    @BeforeTest
    fun startAsGuest() {
        assumeTrue(usesTestData)
        ProfileRepository.clearInMemory()
        AuthRepository.signInAnonymously()
        runBlocking { ProfileRepository.pullProfiles() }
    }

    @AfterTest
    fun clearGuestData() {
        if (usesTestData) runBlocking { AuthRepository.signOut() }
    }

    @Test
    fun aGuestWithoutProfilesIsOfferedToAddOne() {
        var added = 0
        var addProfile = ""
        var manageProfiles = ""
        compose.setContent {
            addProfile = stringResource(Res.string.compose_profile_add_profile)
            manageProfiles = stringResource(Res.string.profile_manage_profiles)
            NuvioTheme {
                ProfileSelectionScreen(
                    onProfileSelected = {},
                    onEditProfile = {},
                    onAddProfile = { added += 1 },
                )
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText(manageProfiles).assertDoesNotExist()
        compose.onNodeWithText(addProfile).assertIsDisplayed().performClick()

        compose.runOnIdle { assertEquals(1, added) }
    }

    @Test
    fun theAddCardOtherwiseBelongsToManageProfiles() {
        assertTrue(showsAddProfileCard(profileCount = 0, isEditMode = false, isLoaded = true))
        assertFalse(showsAddProfileCard(profileCount = 0, isEditMode = false, isLoaded = false))
        assertFalse(showsAddProfileCard(profileCount = 1, isEditMode = false, isLoaded = true))
        assertTrue(showsAddProfileCard(profileCount = 1, isEditMode = true, isLoaded = true))
        assertFalse(showsAddProfileCard(profileCount = MAX_PROFILES, isEditMode = true, isLoaded = true))
    }
}
