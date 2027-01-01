package com.nuvio.app.features.p2p

import java.io.File
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.security.SecureRandom
import java.util.Base64

/**
 * The password for one run of TorrServer. Without it any web page open in the user's browser could list, add or
 * stop torrents on 127.0.0.1. Stream addresses of torrents the app has added work without it, so the player,
 * ffprobe, downloads and external players never see it.
 */
internal class TorrServerCredentials private constructor(private val password: String) {
    /** Value of the `Authorization` header. */
    val header: String = "Basic " + Base64.getEncoder().encodeToString("$USER:$password".toByteArray())

    /** Content of `accs.db` in the engine's folder. */
    val accountsJson: String = """{"$USER":"$password"}"""

    companion object {
        private const val USER = "boatflix"

        fun random(): TorrServerCredentials {
            val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
            return TorrServerCredentials(bytes.joinToString("") { byte -> "%02x".format(byte) })
        }
    }
}

// On Windows the user's own folder already keeps other users out.
private val hasPosixModes: Boolean get() = "posix" in FileSystems.getDefault().supportedFileAttributeViews()

/** Creates [directory] for this user only, and takes the access of others from one that exists. */
internal fun createPrivateDirectory(directory: File) {
    if (!hasPosixModes) {
        directory.mkdirs()
        return
    }
    val ownerOnly = PosixFilePermissions.fromString("rwx------")
    Files.createDirectories(directory.toPath(), PosixFilePermissions.asFileAttribute(ownerOnly))
    // A drive without file modes (exFAT) refuses this; the engine has to start there as well.
    runCatching { Files.setPosixFilePermissions(directory.toPath(), ownerOnly) }
}

/** Writes [text] where no other user of the computer can read it, not even for a moment while it is written. */
internal fun writePrivateFile(file: File, text: String) {
    // An existing file would keep its mode.
    Files.deleteIfExists(file.toPath())
    if (hasPosixModes) {
        Files.createFile(file.toPath(), PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
    }
    file.writeText(text)
}
