package com.nuvio.app.features.player.desktop

import com.nuvio.app.features.player.PlayerControlsState
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NativeControlsBufferingHoldJsonTest {
    private fun bufferingHoldOf(json: String) =
        Json.parseToJsonElement(json).jsonObject["bufferingHold"]!!.jsonPrimitive.boolean

    @Test fun `the controls page is told when the buffering hold is active`() {
        assertTrue(bufferingHoldOf(PlayerControlsState().toControlsJson(isFullscreen = false, bufferingHold = true)))
    }

    @Test fun `the flag is false outside a hold`() {
        assertFalse(bufferingHoldOf(PlayerControlsState().toControlsJson(isFullscreen = false)))
    }
}
