package com.nuvio.app.features.trakt

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TraktAuthPayloadCodecTest {

    private val payload = """{"accessToken":"access-secret","refreshToken":"refresh-secret","username":"tester"}"""

    @Test
    fun `encrypted payload round trips and hides the tokens`() {
        val cipher = FakeTraktTokenCipher(keyByte = 7)

        val stored = TraktAuthPayloadCodec.encode(payload, cipher)

        assertTrue(stored.startsWith("enc:v1:fake:"))
        assertFalse(stored.contains("access-secret"))
        assertFalse(stored.contains("refresh-secret"))
        assertEquals(TraktStoredPayload(payload = payload), TraktAuthPayloadCodec.decode(stored, cipher))
    }

    @Test
    fun `legacy plain payload stays signed in and is replaced by an encrypted copy`() {
        val cipher = FakeTraktTokenCipher(keyByte = 7)

        val result = TraktAuthPayloadCodec.decode(payload, cipher)

        assertEquals(payload, result.payload)
        val replacement = assertNotNull(result.replacement)
        assertTrue(replacement.startsWith("enc:v1:fake:"))
        assertFalse(replacement.contains("access-secret"))
        assertEquals(TraktStoredPayload(payload = payload), TraktAuthPayloadCodec.decode(replacement, cipher))
    }

    @Test
    fun `value encrypted with another key reads as signed out without rewriting`() {
        val stored = TraktAuthPayloadCodec.encode(payload, FakeTraktTokenCipher(keyByte = 7))

        val result = TraktAuthPayloadCodec.decode(stored, FakeTraktTokenCipher(keyByte = 9))

        assertEquals(TraktStoredPayload(payload = null, replacement = null), result)
    }

    @Test
    fun `corrupt encrypted values read as signed out without rewriting`() {
        val cipher = FakeTraktTokenCipher(keyByte = 7)
        listOf(
            "enc:v1:fake:%%%not-base64%%%",
            "enc:v1:fake:",
            "enc:v1:fake",
            "enc:v1:other:AAAA",
            "enc:v1:",
        ).forEach { stored ->
            assertEquals(TraktStoredPayload(payload = null, replacement = null), TraktAuthPayloadCodec.decode(stored, cipher))
        }
    }

    @Test
    fun `encrypted value without a platform cipher reads as signed out`() {
        val stored = TraktAuthPayloadCodec.encode(payload, FakeTraktTokenCipher(keyByte = 7))

        assertEquals(TraktStoredPayload(payload = null), TraktAuthPayloadCodec.decode(stored, cipher = null))
    }

    @Test
    fun `without a platform cipher plain storage keeps working`() {
        assertEquals(payload, TraktAuthPayloadCodec.encode(payload, cipher = null))
        assertEquals(TraktStoredPayload(payload = payload), TraktAuthPayloadCodec.decode(payload, cipher = null))
    }

    @Test
    fun `failing encryption keeps plain storage and never writes a broken value`() {
        val throwing = FakeTraktTokenCipher(keyByte = 7, failEncrypt = true)
        val unreadable = FakeTraktTokenCipher(keyByte = 7, failDecrypt = true)

        assertEquals(payload, TraktAuthPayloadCodec.encode(payload, throwing))
        assertEquals(payload, TraktAuthPayloadCodec.encode(payload, unreadable))
        assertEquals(TraktStoredPayload(payload = payload), TraktAuthPayloadCodec.decode(payload, throwing))
        assertEquals(TraktStoredPayload(payload = payload), TraktAuthPayloadCodec.decode(payload, unreadable))
    }

    @Test
    fun `blank stored value reads as signed out`() {
        val cipher = FakeTraktTokenCipher(keyByte = 7)

        assertNull(TraktAuthPayloadCodec.decode(null, cipher).payload)
        assertEquals(TraktStoredPayload(payload = null), TraktAuthPayloadCodec.decode("  ", cipher))
    }
}

/** XOR "cipher" with a key marker byte, so a wrong key or a corrupted blob fails like a real cipher. */
private class FakeTraktTokenCipher(
    private val keyByte: Byte,
    private val failEncrypt: Boolean = false,
    private val failDecrypt: Boolean = false,
) : TraktTokenCipher {
    override val scheme: String = "fake"

    override fun encrypt(plain: ByteArray): ByteArray {
        check(!failEncrypt) { "encrypt unavailable" }
        return byteArrayOf(keyByte) + plain.map { (it.toInt() xor keyByte.toInt()).toByte() }
    }

    override fun decrypt(encrypted: ByteArray): ByteArray {
        check(!failDecrypt) { "decrypt unavailable" }
        check(encrypted.isNotEmpty() && encrypted[0] == keyByte) { "wrong key" }
        return encrypted.copyOfRange(1, encrypted.size)
            .map { (it.toInt() xor keyByte.toInt()).toByte() }
            .toByteArray()
    }
}
