package com.nuvio.app.features.player.desktop

import kotlin.test.Test
import kotlin.test.assertEquals

class DesktopWindowPlacementSaverTest {
    private val maximizedWrites = mutableListOf<Boolean>()
    private val geometryWrites = mutableListOf<DesktopWindowGeometry>()
    private val saver = DesktopWindowPlacementSaver(maximizedWrites::add, geometryWrites::add)

    @Test
    fun `only the last of many changes is written, and only once`() {
        repeat(50) { step -> saver.update(maximized = false, geometry = geometry(step.toFloat())) }
        assertEquals(emptyList(), geometryWrites)

        saver.flush()
        saver.flush()

        assertEquals(listOf(false), maximizedWrites)
        assertEquals(listOf(geometry(49f)), geometryWrites)
    }

    @Test
    fun `maximizing right after a move keeps the windowed position`() {
        saver.update(maximized = false, geometry = geometry(10f))
        saver.update(maximized = true, geometry = null)
        saver.flush()

        assertEquals(listOf(true), maximizedWrites)
        assertEquals(listOf(geometry(10f)), geometryWrites)
    }

    private fun geometry(x: Float) = DesktopWindowGeometry(x = x, y = 0f, width = 1280f, height = 820f)
}
