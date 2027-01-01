package com.nuvio.app.features.details

import com.nuvio.app.features.watchprogress.WatchProgressClock
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized

/** How long loaded details count as current: a series gets new episodes while the app stays open for days. */
internal const val DETAILS_MAX_AGE_MS = 6L * 60L * 60L * 1_000L

/** The same for details that lack a part that could not be fetched: asked for again soon, but not in a loop. */
internal const val DETAILS_RETRY_AGE_MS = 2L * 60L * 1_000L

internal fun isDetailsDataFresh(loadedAtMs: Long, nowMs: Long, isComplete: Boolean): Boolean =
    nowMs - loadedAtMs in 0L until (if (isComplete) DETAILS_MAX_AGE_MS else DETAILS_RETRY_AGE_MS)

/** A [MetaDetailsLruCache] whose entries also expire. */
internal class TimedLruCache<K, V>(
    maxSize: Int,
    private val nowMs: () -> Long = WatchProgressClock::nowEpochMs,
) {
    private class Entry<V>(val value: V, val loadedAtMs: Long, val isComplete: Boolean)

    private val entries = MetaDetailsLruCache<K, Entry<V>>(maxSize)

    operator fun get(key: K): V? = entries[key]
        ?.takeIf { entry -> isDetailsDataFresh(entry.loadedAtMs, nowMs(), entry.isComplete) }
        ?.value

    fun put(key: K, value: V, isComplete: Boolean = true) {
        entries[key] = Entry(value = value, loadedAtMs = nowMs(), isComplete = isComplete)
    }
}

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
