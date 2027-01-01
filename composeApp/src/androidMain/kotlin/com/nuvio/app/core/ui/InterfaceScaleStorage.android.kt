package com.nuvio.app.core.ui

internal actual object InterfaceScaleStorage {
    actual fun loadPercent(): Int? = null

    actual fun savePercent(percent: Int) = Unit
}
