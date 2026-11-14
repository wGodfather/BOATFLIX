package com.nuvio.app.core.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class NuvioFontScaleTest {

    @Test
    fun mobileFollowsTheSystemTextSizeWithinTheLayoutRange() {
        assertEquals(1f, nuvioFontScale(1f, isDesktop = false, isTv = false), 0.0001f)
        assertEquals(1.15f, nuvioFontScale(1.15f, isDesktop = false, isTv = false), 0.0001f)
        assertEquals(0.9f, nuvioFontScale(0.9f, isDesktop = false, isTv = false), 0.0001f)
        assertEquals(1.3f, nuvioFontScale(2f, isDesktop = false, isTv = false), 0.0001f)
        assertEquals(0.85f, nuvioFontScale(0.5f, isDesktop = false, isTv = false), 0.0001f)
    }

    @Test
    fun desktopKeepsItsBaseScaleAndAddsTheSystemTextSizeUpToTheCap() {
        assertEquals(1.08f, nuvioFontScale(1f, isDesktop = true, isTv = false), 0.0001f)
        assertEquals(1.188f, nuvioFontScale(1.1f, isDesktop = true, isTv = false), 0.0001f)
        assertEquals(1.3f, nuvioFontScale(1.25f, isDesktop = true, isTv = false), 0.0001f)
        assertEquals(1.3f, nuvioFontScale(2.25f, isDesktop = true, isTv = false), 0.0001f)
    }

    @Test
    fun tvStaysAtTheFixedScaleItsFocusLayoutsWereBuiltFor() {
        assertEquals(1f, nuvioFontScale(1.3f, isDesktop = false, isTv = true), 0.0001f)
        assertEquals(1f, nuvioFontScale(0.85f, isDesktop = false, isTv = true), 0.0001f)
    }
}
