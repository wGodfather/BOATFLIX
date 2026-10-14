package com.nuvio.app.features.trakt

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assume.assumeTrue
import org.junit.Test
import kotlin.test.*

class TraktLiveDeviceQaTest {
    @Test fun productionDeviceFlowGeneratesPollsAndCancelsWithoutSigningIn() = runBlocking {
        assumeTrue(System.getenv("BOATFLIX_LIVE_TRAKT_QA") == "1")
        // The test process receives an isolated APPDATA directory, never user data.
        TraktAuthRepository.ensureLoaded(1)
        assertTrue(TraktAuthRepository.hasRequiredCredentials())
        assertFalse(TraktAuthRepository.uiState.value.mode == TraktConnectionMode.CONNECTED)
        try {
            TraktAuthRepository.onConnectRequested(1)
            val waiting = withTimeout(40_000) {
                TraktAuthRepository.uiState.first { it.pendingDeviceUserCode != null || it.errorMessage != null }
            }
            assertNull(waiting.errorMessage)
            assertEquals(TraktConnectionMode.AWAITING_APPROVAL, waiting.mode)
            assertTrue(waiting.usesDeviceCodeFlow)
            assertFalse(waiting.pendingDeviceUserCode.isNullOrBlank())
            assertEquals("https://auth.trakt.tv/activate", waiting.pendingDeviceVerificationUrl)
            delay(8_000) // Trakt currently returns a six-second polling interval.
            assertEquals(TraktConnectionMode.AWAITING_APPROVAL, TraktAuthRepository.uiState.value.mode)
            assertNull(TraktAuthRepository.uiState.value.errorMessage)
        } finally {
            TraktAuthRepository.onCancelAuthorization(1)
        }
        delay(1_000)
        val cancelled = TraktAuthRepository.uiState.value
        assertEquals(TraktConnectionMode.DISCONNECTED, cancelled.mode)
        assertNull(cancelled.pendingDeviceUserCode)
        assertNull(TraktAuthRepository.pendingAuthorizationUrl(1))
        assertFalse(TraktAuthRepository.isAuthenticated.value)
        assertFalse(TraktAuthRepository.handleAuthCallback("boatflix://auth/trakt?code=fixture"))
    }
}
