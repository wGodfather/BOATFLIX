package com.nuvio.app.core.ui

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.os.Build
import android.os.PowerManager
import androidx.core.content.ContextCompat
import kotlin.math.abs
import kotlin.math.roundToInt

/** Frame rate of the video on screen, published by the player; null when no video with a known rate is shown. */
internal object VideoContentFrameRate {
    internal var onChange: (() -> Unit)? = null
    var fps: Float? = null
        private set

    fun update(contentFps: Float?) {
        val value = contentFps?.takeIf { it.isFinite() && it > 0f }
        if (value == fps) return
        fps = value
        onChange?.invoke()
    }
}

internal data class DisplayModeOption(val id: Int, val refreshRate: Float)

/**
 * The display mode (same resolution) whose refresh rate is a whole multiple of [contentFps], so every frame is shown
 * for the same time. The current mode wins when it already fits (no switch); otherwise the highest fitting rate.
 * Null when no mode fits; 24 and 23.976 count as different rates.
 */
internal fun videoDisplayModeId(contentFps: Float, currentModeId: Int, modes: List<DisplayModeOption>): Int? {
    if (!contentFps.isFinite() || contentFps <= 0f) return null
    val fitting = modes.filter { it.refreshRate.isWholeMultipleOf(contentFps) }
    return fitting.firstOrNull { it.id == currentModeId }?.id ?: fitting.maxByOrNull { it.refreshRate }?.id
}

private fun Float.isWholeMultipleOf(fps: Float): Boolean {
    if (!isFinite() || this <= 0f) return false
    val multiple = (this / fps).roundToInt()
    if (multiple < 1) return false
    val expected = multiple * fps
    return abs(this - expected) <= expected * 0.0005f
}

/**
 * A seamless refresh preference, without changing resolution or system settings. On TVs only, while a video with a
 * known frame rate is shown, the window asks for a same-resolution display mode that matches the content.
 */
internal class UiRefreshRateController(private val activity: Activity) {
    private val power = activity.getSystemService(Context.POWER_SERVICE) as PowerManager
    private val originalRate = activity.window.attributes.preferredRefreshRate
    private val originalModeId = activity.window.attributes.preferredDisplayModeId
    private val isTelevision =
        (activity.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK) ==
            Configuration.UI_MODE_TYPE_TELEVISION
    private var resumed = false
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) { if (resumed) apply() }
    }

    fun initialize() {
        ContextCompat.registerReceiver(activity, receiver,
            IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
        if (isTelevision) VideoContentFrameRate.onChange = onVideoFrameRateChange
    }

    fun resume() { resumed = true; apply() }
    fun pause() { resumed = false; setPreference(originalModeId, originalRate) }
    fun dispose() {
        pause()
        activity.unregisterReceiver(receiver)
        if (VideoContentFrameRate.onChange === onVideoFrameRateChange) VideoContentFrameRate.onChange = null
    }

    private val onVideoFrameRateChange: () -> Unit = { if (resumed) apply() }

    private fun apply() {
        if (Build.VERSION.SDK_INT < 23) return
        @Suppress("DEPRECATION")
        val display = activity.window.decorView.display ?: activity.windowManager.defaultDisplay
        val current = display.mode
        val sameSize = display.supportedModes.filter {
            it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight
        }
        val contentFps = VideoContentFrameRate.fps
        if (isTelevision && contentFps != null) {
            val videoModeId = videoDisplayModeId(
                contentFps,
                current.modeId,
                sameSize.map { DisplayModeOption(it.modeId, it.refreshRate) },
            )
            if (videoModeId != null) {
                // A preferred mode id overrides preferredRefreshRate; the UI rate comes back once the video is gone.
                setPreference(videoModeId, 0f)
                return
            }
        }
        val rates = sameSize.map { it.refreshRate }
        val cap = if (power.isPowerSaveMode) 60f else 120f
        val preferred = rates.filter { it.isFinite() && it > 0f && it <= cap + 0.5f }.maxOrNull() ?: 0f
        setPreference(originalModeId, preferred)
    }

    private fun setPreference(modeId: Int, rate: Float) {
        val attributes = activity.window.attributes
        if (attributes.preferredDisplayModeId != modeId || attributes.preferredRefreshRate != rate) {
            attributes.preferredDisplayModeId = modeId
            attributes.preferredRefreshRate = rate
            activity.window.attributes = attributes
        }
    }
}
