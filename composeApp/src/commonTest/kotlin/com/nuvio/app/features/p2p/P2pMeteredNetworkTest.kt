package com.nuvio.app.features.p2p

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class P2pMeteredNetworkTest {
    @Test
    fun meteredNetworkProtectionIsOnByDefault() {
        val settings = P2pSettingsUiState()
        assertTrue(settings.disableUploadOnMetered)
        assertTrue(settings.warnOnMetered)
    }

    @Test
    fun uploadIsOffOnMeteredNetworkWhateverTheUploadSwitchSays() {
        val settings = P2pSettingsUiState(enableUpload = true)
        assertTrue(settings.uploadAllowed(metered = false))
        assertFalse(settings.uploadAllowed(metered = true))
        assertTrue(settings.copy(disableUploadOnMetered = false).uploadAllowed(metered = true))
        assertFalse(settings.copy(enableUpload = false).uploadAllowed(metered = false))
    }

    @Test
    fun warningIsNeededOnlyOnMeteredNetworkWhileItIsEnabled() {
        val settings = P2pSettingsUiState()
        assertTrue(P2pMeteredWarning.isNeeded(settings, metered = true))
        assertFalse(P2pMeteredWarning.isNeeded(settings, metered = false))
        assertFalse(P2pMeteredWarning.isNeeded(settings.copy(warnOnMetered = false), metered = true))
    }
}
