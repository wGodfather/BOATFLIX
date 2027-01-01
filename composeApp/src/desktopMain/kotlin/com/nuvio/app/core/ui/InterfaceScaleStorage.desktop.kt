package com.nuvio.app.core.ui

import com.nuvio.app.core.storage.DesktopStorage

internal actual object InterfaceScaleStorage {
    private const val percentKey = "percent"
    private val store by lazy { DesktopStorage.store("nuvio_interface_scale") }

    actual fun loadPercent(): Int? = store.getInt(percentKey)

    actual fun savePercent(percent: Int) = store.putInt(percentKey, percent)
}
