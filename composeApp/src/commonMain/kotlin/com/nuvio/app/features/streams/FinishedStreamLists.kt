package com.nuvio.app.features.streams

/** The sources verify step of a request, as "Show anyway" uses it. */
internal typealias StreamVerify = suspend (StreamItem) -> StreamItem?

/**
 * The last few source lists that finished loading, so leaving the screen and pressing Play again shows them at once.
 * In memory only, for a few minutes: seed counts and direct links age.
 */
internal class FinishedStreamLists(private val capacity: Int = 3, private val maxAgeMs: Long = 10L * 60L * 1000L) {
    internal class Entry(val state: StreamsUiState, val verify: StreamVerify?)

    private val entries = LinkedHashMap<Any, Entry>()

    /** [key]: everything the list depends on. A list that is unfinished, empty or missing a provider is not kept. */
    fun remember(key: Any, state: StreamsUiState, verify: StreamVerify?) {
        val finished = state.completedAtMs != null && !state.isAnyLoading && state.interruptedAddonIds.isEmpty()
        if (!finished || !state.hasAnyStreams || state.groups.any { it.error != null }) return
        entries.remove(key)
        entries[key] = Entry(state, verify)
        while (entries.size > capacity) entries.remove(entries.keys.first())
    }

    fun find(key: Any, nowMs: Long): Entry? {
        val entry = entries[key] ?: return null
        val age = nowMs - (entry.state.completedAtMs ?: return null)
        if (age in 0..maxAgeMs) return entry
        entries.remove(key)
        return null
    }

    fun clear() = entries.clear()
}
