package com.nuvio.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WindowsTextScaleTest {

    @Test
    fun readsTheTextSizePercentageFromRegQueryOutput() {
        val output = """

            HKEY_CURRENT_USER\Software\Microsoft\Accessibility
                TextScaleFactor    REG_DWORD    0x7d

        """.trimIndent()
        assertEquals(1.25f, parseWindowsTextScaleFactor(output))
        assertEquals(1f, parseWindowsTextScaleFactor("    TextScaleFactor    REG_DWORD    0x64"))
        assertEquals(2.25f, parseWindowsTextScaleFactor("    TextScaleFactor    REG_DWORD    0xE1"))
    }

    @Test
    fun ignoresAMissingOrOutOfRangeSetting() {
        assertNull(parseWindowsTextScaleFactor("ERROR: The system was unable to find the specified registry key or value."))
        assertNull(parseWindowsTextScaleFactor(""))
        assertNull(parseWindowsTextScaleFactor("    TextScaleFactor    REG_DWORD    0x32"))
        assertNull(parseWindowsTextScaleFactor("    TextScaleFactor    REG_DWORD    0x12C"))
    }
}
