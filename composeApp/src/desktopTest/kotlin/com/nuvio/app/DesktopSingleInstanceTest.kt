package com.nuvio.app

import java.io.DataOutputStream
import java.net.InetAddress
import java.net.Socket
import java.nio.file.Files
import java.nio.file.Path
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesktopSingleInstanceTest {
    private val directories = mutableListOf<Path>()
    private val instances = mutableListOf<DesktopSingleInstance>()

    @AfterTest
    fun cleanUp() {
        instances.forEach { it.release() }
        directories.forEach { it.toFile().deleteRecursively() }
    }

    @Test
    fun `a second start hands its links over and does not run`() {
        val directory = newDirectory()
        val running = assertNotNull(start(directory))
        val links = listOf("boatflix://meta?type=movie&id=tt1", "stremio://örnek.test/ı/manifest.json")

        assertNull(start(directory, links))
        assertEquals(links, running.handOvers.tryReceive().getOrNull())

        assertNull(start(directory))
        assertEquals(emptyList(), running.handOvers.tryReceive().getOrNull())
    }

    @Test
    fun `different data directories run side by side`() {
        val first = assertNotNull(start(newDirectory()))
        assertNotNull(start(newDirectory(), listOf("boatflix://downloads")))

        assertNull(first.handOvers.tryReceive().getOrNull())
    }

    @Test
    fun `files left by an ended instance do not block the next start`() {
        val directory = newDirectory()
        assertNotNull(start(directory)).release()
        assertTrue(Files.exists(directory.resolve(DesktopSingleInstance.LOCK_FILE)))
        assertTrue(Files.exists(directory.resolve(DesktopSingleInstance.HAND_OVER_FILE)))

        val next = assertNotNull(start(directory))
        assertNull(start(directory, listOf("boatflix://downloads")))
        assertEquals(listOf("boatflix://downloads"), next.handOvers.tryReceive().getOrNull())
    }

    @Test
    fun `a start during shutdown waits for the lock instead of handing over`() {
        val directory = newDirectory()
        val closing = assertNotNull(start(directory))
        closing.stopAccepting()
        thread { Thread.sleep(500); closing.release() }

        assertNotNull(start(directory, listOf("boatflix://downloads"), waitMillis = 10_000L))
    }

    @Test
    fun `an instance that holds the lock without answering still blocks a second one`() {
        val directory = newDirectory()
        assertNotNull(start(directory)).stopAccepting()

        assertNull(start(directory, waitMillis = 300L))
    }

    @Test
    fun `a lock that cannot be used does not prevent the start`() {
        assertNotNull(start(newDirectory().resolve("missing")))
    }

    @Test
    fun `links without the token are refused`() {
        val directory = newDirectory()
        val running = assertNotNull(start(directory))
        val (port, token) = handOverFile(directory)

        assertFalse(DesktopSingleInstance.sendMessage(port, "\nboatflix://downloads".encodeToByteArray()))
        assertFalse(DesktopSingleInstance.sendMessage(port, "${"0".repeat(token.length)}\nboatflix://downloads".encodeToByteArray()))
        assertNull(running.handOvers.tryReceive().getOrNull())

        assertTrue(DesktopSingleInstance.sendMessage(port, "$token\nboatflix://downloads".encodeToByteArray()))
        assertEquals(listOf("boatflix://downloads"), running.handOvers.tryReceive().getOrNull())
    }

    @Test
    fun `oversized messages and web requests are refused`() {
        val directory = newDirectory()
        val running = assertNotNull(start(directory))
        val (port, token) = handOverFile(directory)

        listOf<DataOutputStream.() -> Unit>(
            { writeInt(DesktopSingleInstance.MAX_MESSAGE_BYTES + 1); write(token.encodeToByteArray()) },
            { writeInt(-1); write(token.encodeToByteArray()) },
            { write("POST / HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n$token\nboatflix://downloads".encodeToByteArray()) },
        ).forEach { send ->
            val accepted = runCatching {
                Socket(InetAddress.getByName("127.0.0.1"), port).use { socket ->
                    socket.soTimeout = 5_000
                    DataOutputStream(socket.getOutputStream()).run { send(); flush() }
                    socket.getInputStream().read() == DesktopSingleInstance.ACCEPTED
                }
            }.getOrDefault(false)
            assertFalse(accepted)
        }
        assertNull(running.handOvers.tryReceive().getOrNull())

        // Links too long to be passed on still bring the running window to the front.
        assertNull(start(directory, listOf("stremio://" + "a".repeat(DesktopSingleInstance.MAX_MESSAGE_BYTES))))
        assertEquals(emptyList(), running.handOvers.tryReceive().getOrNull())
    }

    private fun start(
        directory: Path,
        links: List<String> = emptyList(),
        waitMillis: Long = 5_000L,
    ): DesktopSingleInstance? =
        DesktopSingleInstance.start(directory, links, waitMillis)?.also(instances::add)

    private fun newDirectory(): Path =
        Files.createTempDirectory("boatflix instance ş").also(directories::add)

    private fun handOverFile(directory: Path): Pair<Int, String> {
        val (port, token) = Files.readString(directory.resolve(DesktopSingleInstance.HAND_OVER_FILE)).split(' ')
        return port.toInt() to token
    }
}
