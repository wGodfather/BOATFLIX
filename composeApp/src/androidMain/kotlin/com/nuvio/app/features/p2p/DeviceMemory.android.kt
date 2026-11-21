package com.nuvio.app.features.p2p

import android.app.ActivityManager
import android.content.Context

private const val MIB = 1024L * 1024

/** The engine's own memory cache default. */
private const val ENGINE_DEFAULT_MEMORY_CACHE_BYTES = 64L * MIB

internal const val MAX_ENGINE_MEMORY_CACHE_BYTES = 256L * MIB

/** The Android Go flag (ro.config.low_ram); most 2-4 GB tablets and TV boxes do not set it. */
internal fun isLowRamDevice(context: Context): Boolean =
    (context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.isLowRamDevice == true

/** RAM the system reports (a little under the nominal size); 0 when it cannot be read. */
internal fun deviceTotalRamBytes(context: Context): Long {
    val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return 0L
    return ActivityManager.MemoryInfo().also { manager.getMemoryInfo(it) }.totalMem
}

/**
 * Engine piece cache held in native RAM, outside the Java heap that the device maker sizes to the RAM, and on top of
 * the player's own buffer, so it is scaled to the device RAM: 1/32 of it, between the engine default and 256 MiB.
 * 2 GiB -> 64 MiB, 3 GiB -> 96 MiB, 4 GiB -> 128 MiB, 6 GiB -> 192 MiB, 8 GiB and more -> 256 MiB;
 * unknown RAM -> the engine default. The disk cache still holds what falls out of RAM.
 */
internal fun engineMemoryCacheBytes(totalRamBytes: Long): Long =
    (totalRamBytes / 32).coerceIn(ENGINE_DEFAULT_MEMORY_CACHE_BYTES, MAX_ENGINE_MEMORY_CACHE_BYTES)
