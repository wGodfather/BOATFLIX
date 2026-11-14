package com.nuvio.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RootBackHandlerTest {

    @Test
    fun desktopEscOnHomeNeverReachesTheExitConfirmation() {
        assertFalse(rootBackHandlerEnabled(rootRouteActive = true, selectedTab = AppScreenTab.Home, isDesktop = true))
        assertTrue(rootBackHandlerEnabled(rootRouteActive = true, selectedTab = AppScreenTab.Search, isDesktop = true))
        assertFalse(rootBackHandlerEnabled(rootRouteActive = false, selectedTab = AppScreenTab.Search, isDesktop = true))
    }

    @Test
    fun otherPlatformsKeepTheRootRouteRule() {
        for (tab in AppScreenTab.entries) {
            assertEquals(true, rootBackHandlerEnabled(rootRouteActive = true, selectedTab = tab, isDesktop = false))
            assertEquals(false, rootBackHandlerEnabled(rootRouteActive = false, selectedTab = tab, isDesktop = false))
        }
    }
}
