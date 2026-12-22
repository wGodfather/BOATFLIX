package com.nuvio.app.features.settings

import android.app.Application
import android.content.Context
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.auth.AuthStorage
import com.nuvio.app.core.ui.NuvioTheme
import kotlinx.coroutines.runBlocking
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.settings_account_guest_exit
import nuvio.composeapp.generated.resources.settings_account_guest_exit_confirm_message
import nuvio.composeapp.generated.resources.settings_account_sign_out
import org.jetbrains.compose.resources.stringResource
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w800dp-h1200dp-mdpi")
class GuestSignOutTest {
    @get:Rule
    val compose = createComposeRule()

    @BeforeTest
    fun startAsGuest() {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("nuvio_auth", Context.MODE_PRIVATE).edit().clear().commit()
        AuthStorage.initialize(context)
        AuthRepository.signInAnonymously()
    }

    @AfterTest
    fun signOut() {
        runBlocking { AuthRepository.signOut() }
    }

    @Test
    fun guestIsToldThatExitingDeletesTheLocalData() {
        var exit = ""
        var warning = ""
        var signOut = ""
        compose.setContent {
            exit = stringResource(Res.string.settings_account_guest_exit)
            warning = stringResource(Res.string.settings_account_guest_exit_confirm_message)
            signOut = stringResource(Res.string.settings_account_sign_out)
            NuvioTheme {
                LazyColumn { accountSettingsContent(isTablet = false) }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText(signOut).assertDoesNotExist()
        compose.onNodeWithText(warning).assertDoesNotExist()

        compose.onNode(hasText(exit) and hasClickAction()).performClick()

        compose.onNodeWithText(warning).assertIsDisplayed()
    }
}
