package com.nuvio.app.core.storage

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProtectedSecretStoreTest {

    private val key = "tmdb_api_key_1"
    private val secret = "legacy-api-key-value"

    private fun store(slots: RecordingSecretSlots, cipher: SecretCipher? = FakeSecretCipher(keyByte = 7)) =
        ProtectedSecretStore(slots, cipher, label = "Test secret")

    private fun encrypted(value: String, cipher: SecretCipher = FakeSecretCipher(keyByte = 7)): String =
        SecretValueCodec(logTag = "Test", label = "Test secret").encode(value, cipher)

    @Test
    fun `nothing stored reads as not set and writes nothing`() {
        val slots = RecordingSecretSlots()

        assertNull(store(slots).load(key))

        assertTrue(slots.writes.isEmpty())
        assertTrue(slots.removals.isEmpty())
    }

    @Test
    fun `plain value from an older version is returned and replaced by its encrypted form in one write`() {
        val slots = RecordingSecretSlots(key to secret)
        val store = store(slots)

        assertEquals(secret, store.load(key))

        // One overwrite of the same slot: the plain value is never removed before the encrypted one exists.
        assertEquals(1, slots.writes.size)
        assertEquals(key, slots.writes.single().first)
        assertTrue(slots.removals.isEmpty())
        val stored = slots.values.getValue(key)
        assertTrue(stored.startsWith("enc:v1:fake:"))
        assertFalse(stored.contains(secret))
        assertEquals(setOf(key), slots.values.keys)

        // The next read uses the encrypted value and writes nothing more.
        assertEquals(secret, store.load(key))
        assertEquals(1, slots.writes.size)
    }

    @Test
    fun `encrypted value is returned without rewriting`() {
        val stored = encrypted(secret)
        val slots = RecordingSecretSlots(key to stored)

        assertEquals(secret, store(slots).load(key))

        assertTrue(slots.writes.isEmpty())
        assertTrue(slots.removals.isEmpty())
        assertEquals(stored, slots.values[key])
    }

    @Test
    fun `value encrypted with another key reads as not set and deletes nothing`() {
        val unreadable = encrypted(secret, FakeSecretCipher(keyByte = 9))
        val slots = RecordingSecretSlots(key to unreadable, "tmdb_language_1" to "tr")

        assertNull(store(slots).load(key))

        assertTrue(slots.writes.isEmpty())
        assertTrue(slots.removals.isEmpty())
        assertEquals(mapOf(key to unreadable, "tmdb_language_1" to "tr"), slots.values)
    }

    @Test
    fun `corrupt or foreign encrypted values read as not set and are left untouched`() {
        listOf(
            "enc:v1:fake:%%%not-base64%%%",
            "enc:v1:fake:",
            "enc:v1:fake",
            "enc:v1:other:AAAA",
            "enc:v1:",
        ).forEach { stored ->
            val slots = RecordingSecretSlots(key to stored)

            assertNull(store(slots).load(key))

            assertTrue(slots.writes.isEmpty())
            assertTrue(slots.removals.isEmpty())
            assertEquals(stored, slots.values[key])
        }
    }

    @Test
    fun `encrypted value without a platform cipher reads as not set`() {
        val stored = encrypted(secret)
        val slots = RecordingSecretSlots(key to stored)

        assertNull(store(slots, cipher = null).load(key))

        assertTrue(slots.writes.isEmpty())
        assertEquals(stored, slots.values[key])
    }

    @Test
    fun `plain value stays plain when it cannot be encrypted`() {
        listOf(
            null,
            FakeSecretCipher(keyByte = 7, failEncrypt = true),
            // Encrypts, but the result cannot be read back: never stored.
            FakeSecretCipher(keyByte = 7, failDecrypt = true),
        ).forEach { cipher ->
            val slots = RecordingSecretSlots(key to secret)

            assertEquals(secret, store(slots, cipher).load(key))

            assertTrue(slots.writes.isEmpty())
            assertTrue(slots.removals.isEmpty())
            assertEquals(secret, slots.values[key])
        }
    }

    @Test
    fun `plain value stays when the encrypted form cannot be written`() {
        val slots = RecordingSecretSlots(key to secret).apply { failWrites = true }

        assertEquals(secret, store(slots).load(key))

        assertTrue(slots.writes.isEmpty())
        assertTrue(slots.removals.isEmpty())
        assertEquals(secret, slots.values[key])
    }

    @Test
    fun `plain value is not written back when its slot was cleared during the upgrade`() {
        val slots = RecordingSecretSlots(key to secret)
        // Sign-out wipes the slot while the value is being encrypted.
        val cipher = FakeSecretCipher(keyByte = 7, onEncrypt = { slots.values.remove(key) })

        store(slots, cipher).load(key)

        assertTrue(slots.writes.isEmpty())
        assertFalse(slots.values.containsKey(key))
    }

    @Test
    fun `only the slot that was read is upgraded`() {
        val otherProfileKey = "tmdb_api_key_2"
        val slots = RecordingSecretSlots(key to secret, otherProfileKey to "other-profile-value")

        assertEquals(secret, store(slots).load(key))

        assertEquals(listOf(key), slots.writes.map { it.first })
        assertEquals("other-profile-value", slots.values[otherProfileKey])
    }

    @Test
    fun `saved value is stored encrypted and read back`() {
        val slots = RecordingSecretSlots()
        val store = store(slots)

        store.save(key, secret)

        val stored = slots.values.getValue(key)
        assertTrue(stored.startsWith("enc:v1:fake:"))
        assertFalse(stored.contains(secret))
        assertEquals(secret, store.load(key))
        assertEquals(1, slots.writes.size)
    }

    @Test
    fun `saving without a platform cipher keeps plain storage`() {
        val slots = RecordingSecretSlots()
        val store = store(slots, cipher = null)

        store.save(key, secret)

        assertEquals(secret, slots.values[key])
        assertEquals(secret, store.load(key))
    }

    @Test
    fun `saving when encryption fails keeps the value in plain storage`() {
        val slots = RecordingSecretSlots()
        val store = store(slots, FakeSecretCipher(keyByte = 7, failEncrypt = true))

        store.save(key, secret)

        assertEquals(secret, slots.values[key])
        assertEquals(secret, store.load(key))
    }

    @Test
    fun `cleared value is stored as it is and null removes the slot`() {
        val slots = RecordingSecretSlots(key to encrypted(secret))
        val store = store(slots)

        store.save(key, "")
        assertEquals("", slots.values[key])
        assertEquals("", store.load(key))
        assertEquals(1, slots.writes.size)

        store.save(key, null)
        assertFalse(slots.values.containsKey(key))
        assertEquals(listOf(key), slots.removals)
        assertNull(store.load(key))
    }
}

/** XOR "cipher" with a key marker byte, so a wrong key or a corrupted blob fails like a real cipher. */
private class FakeSecretCipher(
    private val keyByte: Byte,
    private val failEncrypt: Boolean = false,
    private val failDecrypt: Boolean = false,
    private val onEncrypt: () -> Unit = {},
) : SecretCipher {
    override val scheme: String = "fake"

    override fun encrypt(plain: ByteArray): ByteArray {
        check(!failEncrypt) { "encrypt unavailable" }
        onEncrypt()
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

/** In-memory slots that record every write and removal. */
private class RecordingSecretSlots(vararg initial: Pair<String, String>) : SecretSlots {
    val values = mutableMapOf(*initial)
    val writes = mutableListOf<Pair<String, String>>()
    val removals = mutableListOf<String>()
    var failWrites = false

    override fun read(key: String): String? = values[key]

    override fun write(key: String, value: String) {
        check(!failWrites) { "write failed" }
        writes += key to value
        values[key] = value
    }

    override fun remove(key: String) {
        removals += key
        values.remove(key)
    }
}
