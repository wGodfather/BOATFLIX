package com.nuvio.app.core.ui

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.PowerManager
import androidx.core.content.ContextCompat

/** A seamless refresh preference, without changing resolution or system settings. */
internal class UiRefreshRateController(private val activity: Activity) {
    private val power = activity.getSystemService(Context.POWER_SERVICE) as PowerManager
    private val originalRate = activity.window.attributes.preferredRefreshRate
    private var resumed = false
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) { if (resumed) apply() }
    }

    fun initialize() {
        ContextCompat.registerReceiver(activity, receiver,
            IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    fun resume() { resumed = true; apply() }
    fun pause() { resumed = false; setRate(originalRate) }
    fun dispose() { pause(); activity.unregisterReceiver(receiver) }

    private fun apply() {
        if (Build.VERSION.SDK_INT < 23) return
        @Suppress("DEPRECATION")
        val display = activity.window.decorView.display ?: activity.windowManager.defaultDisplay
        val current = display.mode
        val rates = display.supportedModes.filter {
            it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight
        }.map { it.refreshRate }
        val cap = if (power.isPowerSaveMode) 60f else 120f
        val preferred = rates.filter { it.isFinite() && it > 0f && it <= cap + 0.5f }.maxOrNull() ?: 0f
        setRate(preferred)
    }

    private fun setRate(rate: Float) {
        val attributes = activity.window.attributes
        if (attributes.preferredRefreshRate != rate) {
            attributes.preferredRefreshRate = rate
            activity.window.attributes = attributes
        }
    }
}
