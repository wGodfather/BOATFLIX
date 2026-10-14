package com.nuvio.app.features.trakt

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals

class TraktDeviceProtocolTest {
    private val json = Json { encodeDefaults = true }

    @Test
    fun `device redemption contains only the documented public client and code`() {
        val body = json.parseToJsonElement(json.encodeToString(TraktDeviceTokenRequest("device-fixture", "client-fixture"))).jsonObject
        assertEquals(setOf("code", "client_id"), body.keys)
        assertEquals("device-fixture", body.getValue("code").jsonPrimitive.content)
    }

    @Test
    fun `refresh carries the current single use token and registered redirect without secret`() {
        val body = json.parseToJsonElement(json.encodeToString(TraktRefreshTokenRequest("rotated-fixture", "client-fixture", "https://example.org/auth/trakt/"))).jsonObject
        assertEquals(setOf("refresh_token", "client_id", "redirect_uri", "grant_type"), body.keys)
        assertEquals("refresh_token", body.getValue("grant_type").jsonPrimitive.content)
        assertEquals("rotated-fixture", body.getValue("refresh_token").jsonPrimitive.content)
    }

    @Test
    fun `revoke never includes a bundled client secret`() {
        val body = json.parseToJsonElement(json.encodeToString(TraktRevokeRequest("access-fixture", "client-fixture"))).jsonObject
        assertEquals(setOf("token", "client_id"), body.keys)
    }

    @Test
    fun `documented pending slowdown denial and expiry statuses are distinct`() {
        assertEquals(TraktDeviceResponseAction.PENDING, traktDeviceResponseAction(400, null))
        assertEquals(TraktDeviceResponseAction.SLOW_DOWN, traktDeviceResponseAction(429, null))
        assertEquals(TraktDeviceResponseAction.EXPIRED, traktDeviceResponseAction(410, null))
        assertEquals(TraktDeviceResponseAction.DENIED, traktDeviceResponseAction(418, null))
        listOf(404, 409, 401, 500).forEach { assertEquals(TraktDeviceResponseAction.FAILED, traktDeviceResponseAction(it, null)) }
    }

    @Test
    fun `named OAuth errors on HTTP 400 do not wait indefinitely`() {
        assertEquals(TraktDeviceResponseAction.PENDING, traktDeviceResponseAction(400, "authorization_pending"))
        assertEquals(TraktDeviceResponseAction.SLOW_DOWN, traktDeviceResponseAction(400, "slow_down"))
        assertEquals(TraktDeviceResponseAction.EXPIRED, traktDeviceResponseAction(400, "expired_token"))
        assertEquals(TraktDeviceResponseAction.DENIED, traktDeviceResponseAction(400, "access_denied"))
        assertEquals(TraktDeviceResponseAction.FAILED, traktDeviceResponseAction(400, "invalid_client"))
        assertEquals(TraktDeviceResponseAction.FAILED, traktDeviceResponseAction(400, "invalid_grant"))
    }
}
