package com.nuvio.app.core.auth

import com.nuvio.app.core.network.ServerCapabilities
import com.nuvio.app.core.network.ServerConfiguration
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AccountBackendAvailabilityTest {
    private fun configuration(url: String, key: String) = ServerConfiguration(
        backendUrl = url,
        publishableKey = key,
        capabilities = ServerCapabilities(emailPasswordAuth = true, tvLogin = true),
        isCustom = false,
    )

    @Test
    fun `build without account server has no account backend`() {
        assertFalse(configuration(url = "", key = "").hasAccountBackend())
        assertFalse(configuration(url = "  ", key = "fixture-key").hasAccountBackend())
        assertFalse(configuration(url = "https://accounts.example.test", key = "").hasAccountBackend())
    }

    @Test
    fun `configured account server is available`() {
        assertTrue(configuration(url = "https://accounts.example.test", key = "fixture-key").hasAccountBackend())
    }
}
