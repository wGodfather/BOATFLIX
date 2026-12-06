package com.nuvio.app.features.player.desktop

import com.nuvio.app.features.player.PlayerControlsState
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NativeControlsSleepTimerStatsJsonTest {
    private fun jsonOf(state: PlayerControlsState): JsonObject =
        Json.parseToJsonElement(state.toControlsJson(isFullscreen = false)).jsonObject

    @Test fun `the controls page gets the sleep timer state`() {
        val json = jsonOf(PlayerControlsState(sleepTimerLabel = "Uyku zamanlayıcı", sleepTimerValueLabel = "25 dk"))
        assertEquals("Uyku zamanlayıcı", json["sleepTimerLabel"]!!.jsonPrimitive.content)
        assertEquals("25 dk", json["sleepTimerValueLabel"]!!.jsonPrimitive.content)
        assertEquals("", jsonOf(PlayerControlsState())["sleepTimerValueLabel"]!!.jsonPrimitive.content)
    }

    @Test fun `the stats overlay is off by default and carries its lines when shown`() {
        val off = jsonOf(PlayerControlsState())
        assertFalse(off["statsOverlayVisible"]!!.jsonPrimitive.boolean)
        assertTrue(off["statsOverlayLines"]!!.jsonArray.isEmpty())

        val shown = jsonOf(
            PlayerControlsState(
                statsOverlayVisible = true,
                statsOverlayLines = listOf("Buffer: 4.0 s", "Audio: \"English\" · 5.1"),
            ),
        )
        assertTrue(shown["statsOverlayVisible"]!!.jsonPrimitive.boolean)
        assertEquals(
            listOf("Buffer: 4.0 s", "Audio: \"English\" · 5.1"),
            shown["statsOverlayLines"]!!.jsonArray.map { it.jsonPrimitive.content },
        )
    }
}
