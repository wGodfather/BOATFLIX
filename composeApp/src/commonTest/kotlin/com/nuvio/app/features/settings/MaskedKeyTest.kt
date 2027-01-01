package com.nuvio.app.features.settings

import kotlin.test.Test
import kotlin.test.assertEquals

class MaskedKeyTest {
    @Test
    fun aStoredKeyIsNeverShownInFull() {
        assertEquals("", maskedKey(""))
        assertEquals("••••••••", maskedKey("12345678"))
        assertEquals("••••cdef", maskedKey("0123456789abcdef"))
    }
}
