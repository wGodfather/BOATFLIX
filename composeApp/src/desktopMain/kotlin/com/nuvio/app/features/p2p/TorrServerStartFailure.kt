package com.nuvio.app.features.p2p

import java.io.IOException
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.v151_dsk_engine_blocked
import nuvio.composeapp.generated.resources.v151_dsk_engine_damaged
import nuvio.composeapp.generated.resources.v151_dsk_engine_died
import nuvio.composeapp.generated.resources.v151_dsk_engine_disk_full
import nuvio.composeapp.generated.resources.v151_dsk_engine_not_writable
import nuvio.composeapp.generated.resources.v151_dsk_engine_refused
import nuvio.composeapp.generated.resources.v151_dsk_engine_slow
import nuvio.composeapp.generated.resources.v151_dsk_engine_stopped
import nuvio.composeapp.generated.resources.v151_dsk_engine_unknown
import nuvio.composeapp.generated.resources.v151_dsk_network_blocked
import org.jetbrains.compose.resources.getString

/** Why TorrServer did not start, as far as the viewer can do something about it. */
internal enum class TorrServerFailure(val mayPassOnSecondAttempt: Boolean) {
    /** Security software refused to run the file or took it away. */
    Blocked(true),
    Damaged(true),
    /** It started and ended again before it answered. */
    Died(true),
    /** It is still running but did not open its port in time. */
    Slow(false),
    DiskFull(false),
    NotWritable(false),
    Unknown(true),
}

/** [message] is for the log; the viewer gets [userText]. */
internal class TorrServerStartException(
    val failure: TorrServerFailure,
    message: String,
    private val exitCode: Int? = null,
    private val waitedSeconds: Long? = null,
    cause: Throwable? = null,
) : Exception(message, cause) {
    suspend fun userText(): String = engineText("The torrent engine could not open. Try again.") {
        when (failure) {
            TorrServerFailure.Blocked -> getString(Res.string.v151_dsk_engine_blocked, engineFileName)
            TorrServerFailure.Damaged -> getString(Res.string.v151_dsk_engine_damaged)
            TorrServerFailure.Died -> getString(Res.string.v151_dsk_engine_died, exitCode?.toString() ?: "?", engineFileName)
            TorrServerFailure.Slow -> getString(Res.string.v151_dsk_engine_slow, waitedSeconds?.toString() ?: "?")
            TorrServerFailure.DiskFull -> getString(Res.string.v151_dsk_engine_disk_full)
            TorrServerFailure.NotWritable -> getString(Res.string.v151_dsk_engine_not_writable)
            TorrServerFailure.Unknown -> getString(Res.string.v151_dsk_engine_unknown)
        }
    }
}

internal suspend fun engineStoppedText(): String = engineText("The torrent engine stopped. Try again.") {
    getString(Res.string.v151_dsk_engine_stopped, engineFileName)
}

internal suspend fun engineRefusedText(): String = engineText("This source could not be opened. Choose another source or try again.") {
    getString(Res.string.v151_dsk_engine_refused)
}

internal suspend fun torrentNetworkBlockedText(): String =
    engineText("No torrent found anyone sharing. Your network may be blocking torrents.") {
        getString(Res.string.v151_dsk_network_blocked)
    }

// A text that cannot be loaded must not replace the failure it describes.
private suspend fun engineText(fallback: String, load: suspend () -> String): String =
    try {
        load()
    } catch (error: kotlinx.coroutines.CancellationException) {
        throw error
    } catch (_: Throwable) {
        fallback
    }

private val isWindows: Boolean = System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true)

private val engineFileName: String get() = if (isWindows) "TorrServer.exe" else "TorrServer"

// "CreateProcess error=225, ..." on Windows, "error=13, ..." or "error: 13 (...)" elsewhere, depending on the Java version.
private val processErrorCode = Regex("""error[=:]\s*(\d+)""")

/** What the system's refusal to start the process means. The text around the code is localized, so only the code counts. */
internal fun processStartFailure(error: IOException, windows: Boolean = isWindows): TorrServerFailure {
    val code = processErrorCode.findAll(error.message.orEmpty()).lastOrNull()?.groupValues?.get(1)?.toIntOrNull()
    return if (windows) {
        when (code) {
            // Not found right after it was checked, no access, virus found or deleted, forbidden by policy or Smart App Control.
            2, 3, 5, 225, 226, 1260, 4551 -> TorrServerFailure.Blocked
            // Not a valid program, one for another processor, or unreadable content.
            11, 193, 216, 1392 -> TorrServerFailure.Damaged
            112 -> TorrServerFailure.DiskFull
            else -> TorrServerFailure.Unknown
        }
    } else {
        when (code) {
            2, 8 -> TorrServerFailure.Damaged
            28 -> TorrServerFailure.DiskFull
            else -> TorrServerFailure.Unknown
        }
    }
}

/** The engine unpacks to about 60 MB. */
private const val ENGINE_SPACE_BYTES = 80L * 1024 * 1024

/** Why the engine file or its settings could not be written. [freeBytes] is negative when unknown. */
internal fun storageFailure(freeBytes: Long, directoryWritable: Boolean, windows: Boolean = isWindows): TorrServerFailure = when {
    freeBytes in 0 until ENGINE_SPACE_BYTES -> TorrServerFailure.DiskFull
    !directoryWritable -> TorrServerFailure.NotWritable
    // There is room and the folder takes files, only this one does not stay.
    windows -> TorrServerFailure.Blocked
    else -> TorrServerFailure.Unknown
}
