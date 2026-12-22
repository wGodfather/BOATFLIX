package com.nuvio.app.features.player.desktop

import com.nuvio.app.features.player.PlayerControlsState
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals

class NativeControlsOpeningStallJsonTest {
    private fun field(state: PlayerControlsState, name: String): String =
        Json.parseToJsonElement(state.toControlsJson(isFullscreen = false)).jsonObject[name]!!.jsonPrimitive.content

    @Test fun `the controls page gets the slow start offer only when there is one`() {
        assertEquals("", field(PlayerControlsState(), "openingStallMessage"))
        val stalled = PlayerControlsState(
            openingStallMessage = "Bu kaynak çok yavaş başlıyor.",
            openingKeepWaitingLabel = "Beklemeye devam et",
        )
        assertEquals("Bu kaynak çok yavaş başlıyor.", field(stalled, "openingStallMessage"))
        assertEquals("Beklemeye devam et", field(stalled, "openingKeepWaitingLabel"))
    }
}
