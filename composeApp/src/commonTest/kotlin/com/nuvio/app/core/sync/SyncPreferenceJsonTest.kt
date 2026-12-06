package com.nuvio.app.core.sync

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

class SyncPreferenceJsonTest {

    private fun payload(json: String): JsonObject = Json.parseToJsonElement(json).jsonObject

    @Test
    fun wellFormedEntriesDecodeAsBefore() {
        val payload = buildJsonObject {
            put("s", encodeSyncString("text"))
            put("b", encodeSyncBoolean(true))
            put("i", encodeSyncInt(42))
            put("f", encodeSyncFloat(1.5f))
            put("set", encodeSyncStringSet(setOf("b", " a ", "")))
        }

        assertEquals("text", payload.decodeSyncString("s"))
        assertEquals(true, payload.decodeSyncBoolean("b"))
        assertEquals(42, payload.decodeSyncInt("i"))
        assertEquals(1.5f, payload.decodeSyncFloat("f"))
        assertEquals(setOf("a", "b"), payload.decodeSyncStringSet("set"))
        assertNull(payload.decodeSyncString("missing"))
        assertNull(payload.decodeSyncString("b"), "type mismatch still yields null")
        assertNull(payload.decodeSyncInt("s"))
    }

    @Test
    fun wronglyShapedEntriesYieldNullInsteadOfThrowing() {
        val payload = payload(
            """{
                "plain": true,
                "plain_string": "x",
                "array": [1, 2],
                "type_object": {"type": {"x": 1}, "value": true},
                "value_object": {"type": "boolean", "value": {"x": 1}},
                "string_value_object": {"type": "string", "value": [1]},
                "set_not_array": {"type": "string_set", "value": "a"},
                "set_with_objects": {"type": "string_set", "value": ["a", {"x": 1}, ["b"]]},
                "null_entry": null
            }""",
        )

        listOf("plain", "plain_string", "array", "type_object", "null_entry").forEach { key ->
            assertNull(payload.decodeSyncBoolean(key), key)
            assertNull(payload.decodeSyncString(key), key)
            assertNull(payload.decodeSyncInt(key), key)
            assertNull(payload.decodeSyncFloat(key), key)
            assertNull(payload.decodeSyncStringSet(key), key)
        }
        assertNull(payload.decodeSyncBoolean("value_object"))
        assertNull(payload.decodeSyncString("string_value_object"))
        assertNull(payload.decodeSyncStringSet("set_not_array"))
        assertEquals(setOf("a"), payload.decodeSyncStringSet("set_with_objects"))
    }

    @Test
    fun wellFormedEntryCheck() {
        val payload = payload(
            """{
                "ok_string": {"type": "string", "value": "x"},
                "ok_set": {"type": "string_set", "value": ["a"]},
                "plain": true,
                "no_value": {"type": "int"},
                "unknown_type": {"type": "color", "value": "x"},
                "set_not_array": {"type": "string_set", "value": "a"},
                "int_as_object": {"type": "int", "value": {"x": 1}}
            }""",
        )

        assertTrue(payload.isWellFormedSyncEntry("ok_string"))
        assertTrue(payload.isWellFormedSyncEntry("ok_set"))
        assertTrue(payload.isWellFormedSyncEntry("missing"))
        listOf("plain", "no_value", "unknown_type", "set_not_array", "int_as_object").forEach { key ->
            assertFalse(payload.isWellFormedSyncEntry(key), key)
        }
    }
}
