package com.nuvio.app.features.settings

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import com.nuvio.app.core.ui.NuvioTheme
import com.nuvio.app.core.ui.NuvioToastController
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.compose_settings_page_privacy_policy
import org.jetbrains.compose.resources.stringResource
import org.junit.After
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertTrue

/** Many TVs have no browser; Compose then throws from the click, which closed the app. */
class LinkWithoutBrowserTest {
    @get:Rule
    val compose = createComposeRule()

    @After
    fun dismissToast() {
        NuvioToastController.dismiss()
    }

    @Test
    fun theAddressIsShownInsteadOfACrash() {
        var opened = ""
        var privacyPolicy = ""
        val noBrowser = object : UriHandler {
            override fun openUri(uri: String) {
                opened = uri
                throw IllegalArgumentException("Can't open $uri.")
            }
        }
        compose.setContent {
            privacyPolicy = stringResource(Res.string.compose_settings_page_privacy_policy)
            CompositionLocalProvider(LocalUriHandler provides noBrowser) {
                NuvioTheme {
                    LazyColumn {
                        settingsRootContent(
                            isTablet = false,
                            onPlaybackClick = {},
                            onAppearanceClick = {},
                            onAdvancedClick = {},
                            onNotificationsClick = {},
                            onContentDiscoveryClick = {},
                            onIntegrationsClick = {},
                            onTrackingClick = {},
                            onSupportersContributorsClick = {},
                            onLicensesAttributionsClick = {},
                            onDownloadsClick = {},
                            onAccountClick = {},
                            showAccountSection = false,
                            showGeneralSection = false,
                            showAdvancedSection = false,
                            showAttribution = false,
                        )
                    }
                }
            }
        }
        compose.waitForIdle()

        compose.onNode(hasText(privacyPolicy) and hasClickAction()).performClick()

        compose.waitUntil(5_000) { NuvioToastController.currentToast.value != null }
        assertTrue(opened.isNotEmpty())
        assertTrue(opened in NuvioToastController.currentToast.value!!.message)
    }
}
