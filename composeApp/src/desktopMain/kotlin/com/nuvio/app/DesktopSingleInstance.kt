package com.nuvio.app

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import java.io.DataOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.PosixFilePermissions
import java.security.MessageDigest
import java.security.SecureRandom
import kotlin.concurrent.thread

/**
 * Lets one BOATFLIX at a time use a data directory: every process loads each store once and writes
 * its whole copy back, so two of them undo each other's changes.
 *
 * The operating system drops the file lock with the process, so a crash leaves nothing to clean up.
 * A later start passes its links to the running instance over loopback; the token next to the lock
 * proves that the sender can read this user's data directory, which a web page cannot.
 */
internal class DesktopSingleInstance private constructor(
    // Held here because the lock ends when its channel is garbage collected.
    private val lock: FileLock?,
) {
    private val received = Channel<List<String>>(Channel.UNLIMITED)
    private var server: ServerSocket? = null

    /** The links of each later start, empty when BOATFLIX was simply opened again. */
    val handOvers: ReceiveChannel<List<String>> get() = received

    /** Call when closing: a start from now on waits for the lock instead of passing its links to a closing app. */
    fun stopAccepting() {
        runCatching { server?.close() }
        received.close()
    }

    internal fun release() {
        stopAccepting()
        runCatching { lock?.acquiredBy()?.close() }
    }

    private fun listen(directory: Path) {
        val file = directory.resolve(HAND_OVER_FILE)
        try {
            Files.deleteIfExists(file)
            val socket = ServerSocket(0, 5, loopback)
            server = socket
            val token = newToken()
            writeHandOverFile(file, socket.localPort, token)
            thread(name = "boatflix-instance-hand-over", isDaemon = true) {
                while (true) {
                    val client = try {
                        socket.accept()
                    } catch (_: IOException) {
                        if (socket.isClosed) break
                        Thread.sleep(RETRY_MILLIS)
                        continue
                    }
                    runCatching { client.use { serve(it, token) } }
                }
            }
        } catch (_: Exception) {
            // The lock alone still protects the data; later starts just cannot pass their links.
            runCatching { server?.close() }
        }
    }

    private fun serve(client: Socket, token: String) {
        val lines = readMessage(client)?.split('\n') ?: return
        if (!MessageDigest.isEqual(lines.first().encodeToByteArray(), token.encodeToByteArray())) return
        if (received.trySend(lines.drop(1)).isSuccess) client.getOutputStream().write(ACCEPTED)
    }

    companion object {
        internal const val LOCK_FILE = "instance.lock"
        internal const val HAND_OVER_FILE = "instance.handover"
        internal const val MAX_MESSAGE_BYTES = 64 * 1024
        internal const val ACCEPTED = 1
        private const val CONNECT_TIMEOUT_MILLIS = 2_000
        private const val MESSAGE_TIMEOUT_MILLIS = 3_000L
        private const val REPLY_TIMEOUT_MILLIS = 5_000
        private const val RETRY_MILLIS = 200L
        private val loopback: InetAddress = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))

        /**
         * Null when another running instance owns [directory] and this process has to exit; [links]
         * were passed to it if it answered. A lock that cannot be used at all never blocks the start.
         *
         * An instance that is just closing holds the lock without answering, for example when the app
         * restarts itself, so this waits up to [waitMillis] for either of the two.
         */
        fun start(directory: Path, links: List<String>, waitMillis: Long = 10_000L): DesktopSingleInstance? {
            val deadline = System.nanoTime() + waitMillis * 1_000_000
            while (true) {
                val lock = try {
                    tryLock(directory.resolve(LOCK_FILE))
                } catch (_: Exception) {
                    return DesktopSingleInstance(lock = null)
                }
                if (lock != null) {
                    val instance = DesktopSingleInstance(lock)
                    instance.listen(directory)
                    return instance
                }
                if (handOver(directory, links) || System.nanoTime() >= deadline) return null
                Thread.sleep(RETRY_MILLIS)
            }
        }

        /** Null when another process holds the lock; throws when the file cannot be locked at all. */
        private fun tryLock(file: Path): FileLock? {
            val channel = FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.WRITE)
            val lock = try {
                channel.tryLock()
            } catch (_: OverlappingFileLockException) {
                null
            } catch (error: Throwable) {
                channel.close()
                throw error
            }
            if (lock == null) channel.close()
            return lock
        }

        private fun handOver(directory: Path, links: List<String>): Boolean = runCatching {
            val (port, token) = Files.readString(directory.resolve(HAND_OVER_FILE)).trim().split(' ')
            val message = (listOf(token) + links.filter { '\n' !in it }).joinToString("\n").encodeToByteArray()
            sendMessage(
                port = port.toInt(),
                // Too long to be accepted: still bring the running window to the front.
                message = if (message.size <= MAX_MESSAGE_BYTES) message else token.encodeToByteArray(),
            )
        }.getOrDefault(false)

        internal fun sendMessage(port: Int, message: ByteArray): Boolean = Socket().use { socket ->
            socket.connect(InetSocketAddress(loopback, port), CONNECT_TIMEOUT_MILLIS)
            socket.soTimeout = REPLY_TIMEOUT_MILLIS
            allowForegroundHandOver()
            DataOutputStream(socket.getOutputStream().buffered()).run {
                writeInt(message.size)
                write(message)
                flush()
            }
            socket.getInputStream().read() == ACCEPTED
        }

        // The length comes first and is checked before anything is read, so an HTTP request sent to
        // the port by a web page ends here: its first four bytes are far above the limit.
        private fun readMessage(client: Socket): String? {
            val deadline = System.nanoTime() + MESSAGE_TIMEOUT_MILLIS * 1_000_000
            val size = ByteBuffer.wrap(readBytes(client, 4, deadline) ?: return null).int
            if (size !in 1..MAX_MESSAGE_BYTES) return null
            return readBytes(client, size, deadline)?.decodeToString()
        }

        private fun readBytes(client: Socket, size: Int, deadline: Long): ByteArray? {
            val bytes = ByteArray(size)
            var offset = 0
            while (offset < size) {
                val remainingMillis = (deadline - System.nanoTime()) / 1_000_000
                if (remainingMillis <= 0) return null
                client.soTimeout = remainingMillis.toInt()
                val count = client.getInputStream().read(bytes, offset, size - offset)
                if (count < 0) return null
                offset += count
            }
            return bytes
        }

        private fun newToken(): String =
            ByteArray(32).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }

        private fun writeHandOverFile(file: Path, port: Int, token: String) {
            // On Windows the profile directory already belongs to this user only.
            if ("posix" in file.fileSystem.supportedFileAttributeViews()) {
                Files.createFile(
                    file,
                    PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")),
                )
            }
            Files.writeString(file, "$port $token")
        }
    }
}
