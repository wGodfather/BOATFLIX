package com.nuvio.app.features.player.desktop

import java.awt.Rectangle
import kotlin.test.Test
import kotlin.test.assertEquals

class DesktopWindowGeometryTest {
    private val primary = Rectangle(0, 0, 1920, 1040)
    private val left = Rectangle(-2560, 0, 2560, 1400)
    private val onTheLeft = DesktopWindowGeometry(x = -2000f, y = 100f, width = 1280f, height = 820f)

    @Test fun aWindowOnAScreenThatIsStillThereStaysWhereItWas() {
        assertEquals(onTheLeft, visibleWindowGeometry(onTheLeft, listOf(primary, left)))
        val snapped = DesktopWindowGeometry(x = -8f, y = -8f, width = 960f, height = 1040f)
        assertEquals(snapped, visibleWindowGeometry(snapped, listOf(primary)))
    }

    @Test fun aWindowOfAnUnpluggedScreenOpensInTheMiddleOfThePrimaryOne() {
        assertEquals(
            DesktopWindowGeometry(x = 320f, y = 110f, width = 1280f, height = 820f),
            visibleWindowGeometry(onTheLeft, listOf(primary)),
        )
    }

    @Test fun aWindowLargerThanTheRemainingScreenIsMadeToFit() {
        val large = DesktopWindowGeometry(x = 2000f, y = 0f, width = 3000f, height = 1600f)
        assertEquals(
            DesktopWindowGeometry(x = 0f, y = 0f, width = 1920f, height = 1040f),
            visibleWindowGeometry(large, listOf(primary)),
        )
    }

    @Test fun aTitleBarAboveTheScreenIsBroughtBackOnTheSameScreen() {
        val above = DesktopWindowGeometry(x = -2300f, y = -300f, width = 1280f, height = 820f)
        assertEquals(
            DesktopWindowGeometry(x = -1920f, y = 290f, width = 1280f, height = 820f),
            visibleWindowGeometry(above, listOf(primary, left)),
        )
    }

    @Test fun withoutScreenInformationNothingChanges() {
        assertEquals(onTheLeft, visibleWindowGeometry(onTheLeft, emptyList()))
    }
}
