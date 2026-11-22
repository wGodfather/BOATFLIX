package com.nuvio.app.features.player

import kotlin.test.Test
import kotlin.test.assertEquals

class PlayerResizeModeCycleTest {
    @Test
    fun `desktop and android cycle through all four modes`() {
        assertEquals(PlayerResizeMode.Fill, nextResizeMode(PlayerResizeMode.Fit, ios = false))
        assertEquals(PlayerResizeMode.Zoom, nextResizeMode(PlayerResizeMode.Fill, ios = false))
        assertEquals(PlayerResizeMode.Stretch, nextResizeMode(PlayerResizeMode.Zoom, ios = false))
        assertEquals(PlayerResizeMode.Fit, nextResizeMode(PlayerResizeMode.Stretch, ios = false))
        PlayerResizeMode.entries.forEach { mode ->
            assertEquals(mode, supportedResizeMode(mode, ios = false))
        }
    }

    @Test
    fun `ios keeps its three mode cycle without stretch`() {
        assertEquals(PlayerResizeMode.Fill, nextResizeMode(PlayerResizeMode.Fit, ios = true))
        assertEquals(PlayerResizeMode.Zoom, nextResizeMode(PlayerResizeMode.Fill, ios = true))
        assertEquals(PlayerResizeMode.Fit, nextResizeMode(PlayerResizeMode.Zoom, ios = true))
        assertEquals(PlayerResizeMode.Fit, supportedResizeMode(PlayerResizeMode.Stretch, ios = true))
        assertEquals(PlayerResizeMode.Fill, nextResizeMode(PlayerResizeMode.Stretch, ios = true))
    }
}
