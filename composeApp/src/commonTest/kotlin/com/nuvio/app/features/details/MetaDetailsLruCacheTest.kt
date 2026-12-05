package com.nuvio.app.features.details

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MetaDetailsLruCacheTest {
    @Test
    fun `evicts the least recently written entry beyond max size`() {
        val cache = MetaDetailsLruCache<String, Int>(maxSize = 2)
        cache["a"] = 1
        cache["b"] = 2
        cache["c"] = 3

        assertNull(cache["a"])
        assertEquals(2, cache["b"])
        assertEquals(3, cache["c"])
    }

    @Test
    fun `reads refresh recency`() {
        val cache = MetaDetailsLruCache<String, Int>(maxSize = 2)
        cache["a"] = 1
        cache["b"] = 2
        assertEquals(1, cache["a"])
        cache["c"] = 3

        assertNull(cache["b"])
        assertEquals(1, cache["a"])
        assertEquals(3, cache["c"])
    }

    @Test
    fun `overwriting an entry refreshes recency and keeps size`() {
        val cache = MetaDetailsLruCache<String, Int>(maxSize = 2)
        cache["a"] = 1
        cache["b"] = 2
        cache["a"] = 10
        cache["c"] = 3

        assertNull(cache["b"])
        assertEquals(10, cache["a"])
        assertEquals(3, cache["c"])
    }

    @Test
    fun `clear removes everything`() {
        val cache = MetaDetailsLruCache<String, Int>(maxSize = 2)
        cache["a"] = 1
        cache.clear()

        assertNull(cache["a"])
    }
}
