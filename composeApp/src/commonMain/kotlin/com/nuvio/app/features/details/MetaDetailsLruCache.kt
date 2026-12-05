package com.nuvio.app.features.details

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

/**
 * Keeps the [maxSize] most recently used entries; reads count as use. Each call is atomic because
 * reads reorder the map and the details cache is touched from Main and Default.
 */
internal class MetaDetailsLruCache<K, V>(private val maxSize: Int) {
    private val lock = SynchronizedObject()
    private val entries = LinkedHashMap<K, V>()

    operator fun get(key: K): V? = synchronized(lock) {
        val value = entries.remove(key) ?: return@synchronized null
        entries[key] = value
        value
    }

    operator fun set(key: K, value: V) {
        synchronized(lock) {
            entries.remove(key)
            entries[key] = value
            while (entries.size > maxSize) {
                entries.remove(entries.keys.first())
            }
        }
    }

    fun clear() {
        synchronized(lock) { entries.clear() }
    }
}
