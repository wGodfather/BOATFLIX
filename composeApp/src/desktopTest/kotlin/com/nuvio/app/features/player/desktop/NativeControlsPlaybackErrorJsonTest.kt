package com.nuvio.app.features.player.desktop

import com.nuvio.app.features.player.PlayerControlsState
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NativeControlsPlaybackErrorJsonTest {
    private fun jsonOf(state: PlayerControlsState): JsonObject =
        Json.parseToJsonElement(state.toControlsJson(isFullscreen = false)).jsonObject

    @Test fun `the controls page gets the error action labels`() {
        val json = jsonOf(
            PlayerControlsState(
                playbackErrorRetryLabel = "Tekrar dene",
                playbackErrorTryAnotherSourceLabel = "Başka kaynak dene",
            ),
        )
        assertEquals("Tekrar dene", json["playbackErrorRetryLabel"]!!.jsonPrimitive.content)
        assertEquals("Başka kaynak dene", json["playbackErrorTryAnotherSourceLabel"]!!.jsonPrimitive.content)
    }

    @Test fun `retry is offered only when the runtime says it can retry`() {
        assertTrue(jsonOf(PlayerControlsState(playbackErrorRetryAvailable = true))["playbackErrorRetryAvailable"]!!.jsonPrimitive.boolean)
        assertFalse(jsonOf(PlayerControlsState())["playbackErrorRetryAvailable"]!!.jsonPrimitive.boolean)
    }
}
