package com.nuvio.app.features.details.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class HeroPictureTest {
    private val poster = HeroPicture(url = null, painter = ColorPainter(Color.Red))
    private val first = HeroPicture(url = "first", painter = ColorPainter(Color.Green))
    private val better = HeroPicture(url = "better", painter = ColorPainter(Color.Blue))

    @Test
    fun `the hero shows a picture in every step from the click to the final artwork`() {
        // The frame after the click: the poster of the list.
        assertEquals(poster, heroPictureUnderlay(url = "first", loaded = null, settled = poster))
        // The first backdrop fades in over it.
        assertEquals(poster, heroPictureUnderlay(url = "first", loaded = first, settled = poster))
        assertNull(heroPictureUnderlay(url = "first", loaded = first, settled = first))
        // Better artwork was found: the old one stays until the new one has loaded and faded in.
        assertEquals(first, heroPictureUnderlay(url = "better", loaded = first, settled = first))
        assertEquals(first, heroPictureUnderlay(url = "better", loaded = better, settled = first))
        assertNull(heroPictureUnderlay(url = "better", loaded = better, settled = better))
    }

    @Test
    fun `artwork replaced in the middle of a fade keeps the picture that is on screen`() {
        assertEquals(first, heroPictureUnderlay(url = "better", loaded = first, settled = poster))
    }
}
