package com.nuvio.app.features.p2p

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.*
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.*
import com.nuvio.app.core.network.UserErrorCategory
import com.nuvio.app.core.network.classifyUserError
import org.junit.Assume.assumeTrue

class DesktopTorrServerIsolationTest {
    @Test fun `busy foreign server is neither reused nor shut down`() = runBlocking {
        val foreign = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val shutdownRequests = AtomicInteger()
        foreign.createContext("/echo") { exchange ->
            val bytes = "foreign-server".toByteArray()
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        foreign.createContext("/shutdown") { exchange ->
            shutdownRequests.incrementAndGet()
            exchange.sendResponseHeaders(200, -1)
            exchange.close()
        }
        foreign.start()
        val directory = Files.createTempDirectory("boatflix-foreign-server-").toFile()
        val own = P2pStreamingEngine.TorrServerBinary(foreign.address.port, directory)
        try {
            assertFalse(own.isRunning())
            own.start()
            assertNotEquals("http://127.0.0.1:${foreign.address.port}", own.baseUrl)
            assertNotNull(own.ownedProcessId)
            assertTrue(own.isRunning())
            own.stop()
            assertEquals(0, shutdownRequests.get())
        } finally {
            own.stop()
            foreign.stop(0)
            directory.deleteRecursively()
        }
    }

    @Test fun `concurrent cold starts use one owned process`() = runBlocking {
        val directory = Files.createTempDirectory("boatflix-parallel-start-").toFile()
        val own = P2pStreamingEngine.TorrServerBinary(0, directory)
        try {
            val pids = coroutineScope {
                List(8) { async(Dispatchers.IO) { own.start(); own.ownedProcessId } }.awaitAll()
            }
            assertTrue(pids.all { it != null })
            assertEquals(1, pids.toSet().size)
            assertTrue(own.isRunning())
        } finally {
            own.stop()
            directory.deleteRecursively()
        }
    }

    @Test fun `instances sharing a storage root have independent databases and lifetimes`() = runBlocking {
        val firstDir = Files.createTempDirectory("boatflix-first-server-").toFile()
        val first = P2pStreamingEngine.TorrServerBinary(0, firstDir)
        var second: P2pStreamingEngine.TorrServerBinary? = null
        try {
            first.start()
            val firstPort = first.baseUrl.substringAfterLast(':').toInt()
            val other = P2pStreamingEngine.TorrServerBinary(firstPort, firstDir)
            second = other
            other.start()
            assertNotEquals(first.baseUrl, other.baseUrl)
            assertNotEquals(first.ownedProcessId, other.ownedProcessId)
            first.stop()
            assertTrue(other.isRunning())
        } finally {
            first.stop()
            second?.stop()
            firstDir.deleteRecursively()
        }
    }

    @Test fun `a running server is reused and restarted only for changed settings when idle`() = runBlocking {
        val directory = Files.createTempDirectory("boatflix-settings-restart-").toFile()
        var cacheSize = P2pCacheSize.NONE
        var restartAllowed = true
        val own = P2pStreamingEngine.TorrServerBinary(
            preferredPort = 0,
            configDirectory = directory,
            settingsJson = { torrServerSettingsJson(cacheSize, it.resolve("cache")) },
            canRestart = { restartAllowed },
        )
        try {
            own.start()
            val first = assertNotNull(own.ownedProcessId)
            own.start()
            assertEquals(first, own.ownedProcessId, "unchanged settings keep the running server")

            cacheSize = P2pCacheSize.GB_2
            restartAllowed = false
            own.start()
            assertEquals(first, own.ownedProcessId, "a server in use is not restarted")

            restartAllowed = true
            own.start()
            val second = assertNotNull(own.ownedProcessId)
            assertNotEquals(first, second, "changed settings restart an idle server")
            assertTrue(own.isRunning())
        } finally {
            own.stop()
            directory.deleteRecursively()
        }
    }

    @Test fun `a server left by a dead application is terminated on the next launch`() = runBlocking {
        val directory = Files.createTempDirectory("boatflix-orphan-").toFile()
        val crashed = P2pStreamingEngine.TorrServerBinary(0, directory)
        var next: P2pStreamingEngine.TorrServerBinary? = null
        try {
            crashed.start()
            val orphanPid = assertNotNull(crashed.ownedProcessId)
            val record = directory.resolve("instances/${crashed.baseUrl.substringAfterLast(':')}/boatflix-torrserver.pid")
            assertTrue(record.isFile)
            // Pretend the application that launched it has died: owner = a process that already exited.
            val java = ProcessHandle.current().info().command().get()
            val deadOwner = ProcessBuilder(java, "-version").redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).start().apply { waitFor() }.pid()
            record.writeText("$orphanPid $deadOwner")

            val launch = P2pStreamingEngine.TorrServerBinary(0, directory)
            next = launch
            launch.start()
            assertFalse(ProcessHandle.of(orphanPid).map { it.isAlive }.orElse(false), "orphan must be terminated")
            assertFalse(record.isFile)
            assertTrue(launch.isRunning())
        } finally {
            crashed.stop()
            next?.stop()
            directory.deleteRecursively()
        }
    }

    @Test fun `a server of a live application is never terminated`() = runBlocking {
        val directory = Files.createTempDirectory("boatflix-live-owner-").toFile()
        val first = P2pStreamingEngine.TorrServerBinary(0, directory)
        val second = P2pStreamingEngine.TorrServerBinary(0, directory)
        try {
            first.start()
            val firstPid = assertNotNull(first.ownedProcessId)
            second.start()
            assertEquals(firstPid, first.ownedProcessId)
            assertTrue(first.isRunning())
        } finally {
            first.stop()
            second.stop()
            directory.deleteRecursively()
        }
    }

    @Test fun `only our binary with a dead owner counts as orphaned`() {
        val ours = Files.createTempFile("TorrServer", ".exe").toFile()
        val other = Files.createTempFile("Other", ".exe").toFile()
        try {
            assertTrue(isOrphanedTorrServer(true, ours.absolutePath, ours, ownerAlive = false))
            assertFalse(isOrphanedTorrServer(true, other.absolutePath, ours, ownerAlive = false), "different executable")
            assertFalse(isOrphanedTorrServer(true, ours.absolutePath, ours, ownerAlive = true), "owner still running")
            assertFalse(isOrphanedTorrServer(false, ours.absolutePath, ours, ownerAlive = false), "already gone")
            assertFalse(isOrphanedTorrServer(true, null, ours, ownerAlive = false), "unknown executable")
            assertFalse(isOrphanedTorrServer(true, "C:\\missing\\TorrServer.exe", ours, ownerAlive = false))
        } finally {
            ours.delete()
            other.delete()
        }
    }

    @Test fun `legacy database lock cannot block a new server`() = runBlocking {
        val directory = Files.createTempDirectory("boatflix-legacy-db-").toFile()
        val own = P2pStreamingEngine.TorrServerBinary(0, directory)
        try {
            java.io.RandomAccessFile(directory.resolve("config.db"), "rw").use { legacy ->
                legacy.channel.lock().use {
                    own.start()
                    assertTrue(own.isRunning())
                    own.stop()
                }
            }
        } finally {
            own.stop()
            directory.deleteRecursively()
        }
    }

    private fun freePort(): Int = ServerSocket(0).use { it.localPort }

    private fun status(server: P2pStreamingEngine.TorrServerBinary, path: String, body: String?, authorization: String?): Int {
        val request = HttpRequest.newBuilder(URI("${server.baseUrl}$path"))
        if (body == null) request.GET() else request.POST(HttpRequest.BodyPublishers.ofString(body)).header("Content-Type", "application/json")
        authorization?.let { request.header("Authorization", it) }
        return HttpClient.newHttpClient().send(request.build(), HttpResponse.BodyHandlers.discarding()).statusCode()
    }

    @Test fun `only the application may control its server`() = runBlocking {
        val directory = Files.createTempDirectory("boatflix-auth-").toFile()
        val own = P2pStreamingEngine.TorrServerBinary(freePort(), directory)
        val list = "{\"action\":\"list\"}"
        try {
            own.start()
            val first = assertNotNull(own.authorization)
            assertEquals(401, status(own, "/torrents", list, authorization = null))
            assertEquals(401, status(own, "/shutdown", body = null, authorization = null))
            assertTrue(own.isRunning(), "a web page must not be able to stop it")
            assertEquals(200, status(own, "/torrents", list, first))

            // The same instance folder again: the account file of the first run is there and is replaced.
            own.stop()
            own.start()
            val second = assertNotNull(own.authorization)
            assertNotEquals(first, second)
            assertEquals(401, status(own, "/torrents", list, first))
            assertEquals(200, status(own, "/torrents", list, second))
        } finally {
            own.stop()
            directory.deleteRecursively()
        }
    }

    @Test fun `an account file can be written over an older one`() {
        val directory = Files.createTempDirectory("boatflix-accounts-").toFile()
        try {
            createPrivateDirectory(directory)
            val accounts = directory.resolve("accs.db").apply { writeText("a much longer text than the new one") }
            writePrivateFile(accounts, "new")
            assertEquals("new", accounts.readText())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun `no other user of the computer can read the account file`() {
        assumeTrue("posix" in FileSystems.getDefault().supportedFileAttributeViews())
        val root = Files.createTempDirectory("boatflix-modes-").toFile()
        fun mode(file: java.io.File) = PosixFilePermissions.toString(Files.getPosixFilePermissions(file.toPath()))
        try {
            // Left by an older version, open to everybody.
            val instance = root.resolve("instances/8092").apply { mkdirs() }
            Files.setPosixFilePermissions(instance.toPath(), PosixFilePermissions.fromString("rwxrwxrwx"))
            val accounts = instance.resolve("accs.db").apply { writeText("old") }
            Files.setPosixFilePermissions(accounts.toPath(), PosixFilePermissions.fromString("rw-rw-rw-"))

            createPrivateDirectory(instance)
            writePrivateFile(accounts, "new")
            assertEquals("rwx------", mode(instance))
            assertEquals("rw-------", mode(accounts))
            assertEquals("new", accounts.readText())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun `a damaged database does not keep the engine from starting`() = runBlocking {
        val directory = Files.createTempDirectory("boatflix-damaged-db-").toFile()
        val port = freePort()
        val database = directory.resolve("instances/$port/config.db").apply {
            parentFile.mkdirs()
            writeBytes(ByteArray(32_768) { 1 })
        }
        val own = P2pStreamingEngine.TorrServerBinary(port, directory)
        try {
            own.start()
            assertTrue(own.isRunning())
            assertFalse(database.exists(), "the next start must not fail on it again")
        } finally {
            own.stop()
            directory.deleteRecursively()
        }
    }

    @Test fun `an engine file that is no program ends in one text for the viewer`() = runBlocking {
        val directory = Files.createTempDirectory("boatflix-no-program-").toFile()
        val own = P2pStreamingEngine.TorrServerBinary(
            preferredPort = 0,
            configDirectory = directory,
            installer = TorrServerInstaller(directory.resolve("bin")) { name ->
                if (name.endsWith(".sha256")) null else ByteArray(2_048).inputStream()
            },
        )
        try {
            val error = assertFails { own.start() }
            assertEquals(UserErrorCategory.AppMessage, classifyUserError(error), "$error")
            assertNull(own.ownedProcessId)
        } finally {
            own.stop()
            directory.deleteRecursively()
        }
    }

    @Test fun `leaving while the engine opens does not start it over`() = runBlocking {
        val directory = Files.createTempDirectory("boatflix-left-early-").toFile()
        val own = P2pStreamingEngine.TorrServerBinary(0, directory)
        try {
            val first = launch(Dispatchers.IO) { own.start() }
            val pid = withTimeout(20_000) {
                while (own.ownedProcessId == null) delay(5)
                own.ownedProcessId
            }
            first.cancelAndJoin()
            own.start()
            assertEquals(pid, own.ownedProcessId)
            assertTrue(own.isRunning())
        } finally {
            own.stop()
            directory.deleteRecursively()
        }
    }

    @Test fun `selects another loopback port when preferred port is occupied`() {
        ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1")).use { occupied ->
            assertNotEquals(occupied.localPort, availableLoopbackPort(occupied.localPort))
        }
    }
}
