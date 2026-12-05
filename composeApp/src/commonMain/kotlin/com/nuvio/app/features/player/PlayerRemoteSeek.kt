package com.nuvio.app.features.player

/**
 * Seek step for one remote seek key event: 10 s per press, growing while the key is held down.
 * A held key repeats about 20 times a second, so the thresholds are roughly 1 s and 3 s of holding;
 * larger steps at that rate would cross a film in a few seconds and be impossible to stop on a scene.
 */
internal fun remoteSeekStepMs(repeatCount: Int): Long = when {
    repeatCount >= 60 -> 30_000L
    repeatCount >= 20 -> 20_000L
    else -> 10_000L
}

/**
 * Counts the auto-repeat KeyDown events of a held key. Compose common key events carry no repeat count,
 * so consecutive KeyDowns of the same key without a KeyUp in between are counted here.
 */
internal class HeldKeyRepeatCounter<K : Any> {
    private var heldKey: K? = null

    /** Repeat count of the latest KeyDown: 0 for a fresh press, 1+ while the key is held. */
    var repeatCount: Int = 0
        private set

    fun onKeyDown(key: K): Int {
        if (key == heldKey) {
            repeatCount += 1
        } else {
            heldKey = key
            repeatCount = 0
        }
        return repeatCount
    }

    fun onKeyUp(key: K) {
        if (key != heldKey) return
        heldKey = null
        repeatCount = 0
    }
}
