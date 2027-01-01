package com.nuvio.app.core.ui

import com.nuvio.app.isDesktop
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal const val DEFAULT_INTERFACE_SCALE_PERCENT = 100
internal const val MIN_INTERFACE_SCALE_PERCENT = 80
internal const val MAX_INTERFACE_SCALE_PERCENT = 150
private const val INTERFACE_SCALE_STEP = 10

/** The nearest step inside the allowed range; the usual size when nothing is stored. */
internal fun normalizedInterfaceScale(percent: Int?): Int {
    if (percent == null) return DEFAULT_INTERFACE_SCALE_PERCENT
    val inRange = percent.coerceIn(MIN_INTERFACE_SCALE_PERCENT, MAX_INTERFACE_SCALE_PERCENT)
    return (inRange + INTERFACE_SCALE_STEP / 2) / INTERFACE_SCALE_STEP * INTERFACE_SCALE_STEP
}

/**
 * Desktop only: how large the viewer wants the interface, on top of the scale that follows the window size. It belongs
 * to the computer and its screen, not to a profile. The player panel keeps its own size (LocalNuvioPlatformDensity).
 */
internal object InterfaceScale {
    private val _percent = MutableStateFlow(normalizedInterfaceScale(InterfaceScaleStorage.loadPercent()))
    val percent: StateFlow<Int> = _percent.asStateFlow()

    val isSupported: Boolean get() = isDesktop

    fun increase() = set(_percent.value + INTERFACE_SCALE_STEP)

    fun decrease() = set(_percent.value - INTERFACE_SCALE_STEP)

    fun reset() = set(DEFAULT_INTERFACE_SCALE_PERCENT)

    private fun set(percent: Int) {
        val next = normalizedInterfaceScale(percent)
        if (next == _percent.value) return
        _percent.value = next
        InterfaceScaleStorage.savePercent(next)
    }
}

internal expect object InterfaceScaleStorage {
    fun loadPercent(): Int?
    fun savePercent(percent: Int)
}
