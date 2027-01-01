package com.nuvio.app.features.p2p

/**
 * Which verified torrents stay added to TorrServer, so that playing one of them reuses it instead of
 * fetching its metadata again: the [maxKept] most recently verified, each for [keepMillis].
 * Bookkeeping only. The caller supplies the clock, drops what is returned, and guards access.
 */
internal class VerifiedTorrentKeeper(
    private val maxKept: Int = 3,
    private val keepMillis: Long = 3 * 60_000L,
) {
    // Hash to the time it is kept until; iteration order is oldest verification first.
    private val keptUntil = LinkedHashMap<String, Long>()

    val hashes: List<String> get() = keptUntil.keys.toList()
    val isEmpty: Boolean get() = keptUntil.isEmpty()

    operator fun contains(hash: String): Boolean = hash in keptUntil

    /**
     * Keeps [hash] from [nowMillis] on, for [forMillis] when given; returns the hashes that fell out because more
     * than [maxKept] are kept.
     */
    fun keep(hash: String, nowMillis: Long, forMillis: Long? = null): List<String> {
        keptUntil.remove(hash) // Verified again: it becomes the most recent one.
        keptUntil[hash] = nowMillis + (forMillis ?: keepMillis)
        val evicted = mutableListOf<String>()
        while (keptUntil.size > maxKept) {
            val oldest = keptUntil.keys.first()
            keptUntil.remove(oldest)
            evicted += oldest
        }
        return evicted
    }

    /** Removes and returns the hashes whose time is over at [nowMillis]. */
    fun expire(nowMillis: Long): List<String> {
        val expired = keptUntil.filterValues { it <= nowMillis }.keys.toList()
        expired.forEach { keptUntil.remove(it) }
        return expired
    }

    /** Removes and returns every hash: a torrent starts playing, or the server is being stopped. */
    fun releaseAll(): List<String> {
        val released = hashes
        keptUntil.clear()
        return released
    }
}
