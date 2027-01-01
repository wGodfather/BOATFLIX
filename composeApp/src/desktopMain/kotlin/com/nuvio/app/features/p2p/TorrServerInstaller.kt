package com.nuvio.app.features.p2p

import co.touchlab.kermit.Logger
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.StandardCopyOption
import java.security.DigestInputStream
import java.security.MessageDigest

/**
 * Puts the bundled TorrServer into [binDirectory] and keeps it equal to the bundle, so that an update also replaces
 * the engine and a damaged file is not started again. The bundle names its SHA-256 in a `.sha256` file next to it;
 * without one (macOS, where signing changes the file) whatever is there is used, as before.
 * Not thread safe: the caller starts one engine at a time.
 */
internal class TorrServerInstaller(
    private val binDirectory: File,
    private val openResource: (String) -> InputStream? = { P2pStreamingEngine::class.java.getResourceAsStream(it) },
) {
    private data class Checked(val path: String, val length: Long, val modifiedAt: Long, val hash: String)

    private val log = Logger.withTag("TorrServerInstaller")
    private var checked: Checked? = null

    fun targetFile(resourceDir: String, binaryName: String): File = File(binDirectory, "$resourceDir/$binaryName")

    /** The engine file to start, or null when the bundle has none for this system. Throws when it cannot be written. */
    fun install(resourceDir: String, binaryName: String): File? {
        val resource = "/torrserver/$resourceDir/$binaryName"
        val target = targetFile(resourceDir, binaryName)
        val expectedHash = openResource("$resource.sha256")?.bufferedReader()?.use { it.readText().trim().lowercase() }
            ?.takeIf { sha256Pattern.matches(it) }
        return try {
            if (target.isEngineFile() && (expectedHash == null || matches(target, expectedHash))) {
                target
            } else {
                extract(resource, target, expectedHash) ?: target.takeIf { it.isEngineFile() }
            }
        } catch (error: Exception) {
            // Better the old engine than none: a file in use cannot be replaced on Windows.
            if (!target.isEngineFile()) throw error
            log.w(error) { "Could not replace the installed TorrServer" }
            target
        }
    }

    /** The next [install] looks at the file again instead of trusting the check made earlier in this run. */
    fun recheck() {
        checked = null
    }

    private fun matches(file: File, expectedHash: String): Boolean {
        val stamp = Checked(file.absolutePath, file.length(), file.lastModified(), expectedHash)
        if (stamp == checked) return true
        if (sha256(file) != expectedHash) return false
        checked = stamp
        return true
    }

    private fun extract(resource: String, target: File, expectedHash: String?): File? {
        val source = openResource(resource) ?: return null
        target.parentFile.mkdirs()
        val pending = File(target.parentFile, "${target.name}.tmp")
        try {
            source.use { input -> pending.outputStream().use { output -> input.copyTo(output) } }
            // Security software may take the file away the moment it is complete.
            if (!pending.isFile) throw NoSuchFileException(pending.path)
            if (!pending.isEngineFile() || (expectedHash != null && sha256(pending) != expectedHash)) {
                log.w { "The bundled TorrServer does not match its checksum" }
                return null
            }
            runCatching {
                Files.move(
                    pending.toPath(),
                    target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            }.getOrElse {
                Files.move(pending.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            pending.delete()
        }
        return target
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        DigestInputStream(file.inputStream(), digest).use { it.copyTo(java.io.OutputStream.nullOutputStream()) }
        return digest.digest().joinToString("") { byte -> "%02x".format(byte) }
    }

    // A checkout without Git LFS content holds a pointer file of about 130 bytes instead of the engine.
    private fun File.isEngineFile(): Boolean = isFile && length() > 1024L

    private companion object {
        val sha256Pattern = Regex("[a-f0-9]{64}")
    }
}
