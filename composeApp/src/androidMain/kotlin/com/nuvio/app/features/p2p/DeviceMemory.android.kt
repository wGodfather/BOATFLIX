package com.nuvio.app.features.p2p

import android.app.ActivityManager
import android.content.Context

/** Android TV boxes and entry-level tablets report low RAM; larger torrent/player buffers are only used elsewhere. */
internal fun isLowRamDevice(context: Context): Boolean =
    (context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.isLowRamDevice == true

/** Engine piece cache held in RAM: 256 MiB normally, 128 MiB on low-RAM devices (engine default is 64 MiB). */
internal fun engineMemoryCacheBytes(lowRam: Boolean): Long = if (lowRam) 128L * 1024 * 1024 else 256L * 1024 * 1024
