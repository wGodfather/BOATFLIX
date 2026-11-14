package com.nuvio.app.features.trakt

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesktopTraktTokenCipherTest {

    private val isWindows = System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true)

    @Test
    fun `Windows desktop protects Trakt tokens with DPAPI`() {
        val cipher = desktopTraktTokenCipher()
        if (!isWindows) {
            assertNull(cipher)
            return
        }
        val payload = """{"accessToken":"access-secret","refreshToken":"refresh-secret"}"""

        val stored = TraktAuthPayloadCodec.encode(payload, cipher)

        assertTrue(stored.startsWith("enc:v1:dpapi:"))
        assertFalse(stored.contains("access-secret"))
        assertEquals(payload, TraktAuthPayloadCodec.decode(stored, cipher).payload)
    }

    @Test
    fun `tampered DPAPI value reads as signed out`() {
        val cipher = desktopTraktTokenCipher() ?: return
        val stored = TraktAuthPayloadCodec.encode("""{"accessToken":"access-secret"}""", cipher)
        val tampered = stored.dropLast(6) + if (stored.takeLast(6) == "AAAAAA") "BBBBBB" else "AAAAAA"

        assertEquals(TraktStoredPayload(payload = null), TraktAuthPayloadCodec.decode(tampered, cipher))
    }
}
