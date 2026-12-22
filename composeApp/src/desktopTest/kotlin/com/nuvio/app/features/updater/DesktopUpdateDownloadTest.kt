package com.nuvio.app.features.updater

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.file.Files
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class DesktopUpdateDownloadTest {
    private val assetName = "BOATFLIX-Windows-x64-9.9.msi"
    private val installer = ByteArray(200_000) { it.toByte() }
    private val directory = Files.createTempDirectory("boatflix update ş").toFile()
    private val client = OkHttpClient.Builder().readTimeout(700, TimeUnit.MILLISECONDS).build()

    // A throwaway key made for this test only; the release key never leaves CI.
    private val signingKey = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
    private val checksums = MessageDigest.getInstance("SHA-256").digest(installer)
        .let { "${it.toLowerHex()}  $assetName\n".encodeToByteArray() }
    private val signature = Signature.getInstance("Ed25519").run {
        initSign(signingKey.private)
        update(checksums)
        sign()
    }

    @Volatile private var servedInstaller = installer
    @Volatile private var stallAfterBytes: Int? = null
    private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))

    init {
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                thread(isDaemon = true) {
                    runCatching {
                        socket.use {
                            val request = it.getInputStream().bufferedReader()
                            val path = request.readLine().split(' ')[1]
                            while (request.readLine().isNotEmpty()) { /* headers */ }
                            val body = when (path) {
                                "/sums" -> checksums
                                "/sig" -> signature
                                else -> servedInstaller
                            }
                            val output = it.getOutputStream()
                            output.write("HTTP/1.1 200 OK\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".encodeToByteArray())
                            val stallAt = stallAfterBytes.takeIf { path == "/installer" }
                            output.write(body, 0, stallAt ?: body.size)
                            output.flush()
                            if (stallAt != null) Thread.sleep(60_000)
                        }
                    }
                }
            }
        }
    }

    @AfterTest
    fun cleanUp() {
        server.close()
        directory.deleteRecursively()
    }

    @Test
    fun `a stalled download fails, leaves nothing behind and can be started again`() = runBlocking {
        File(directory, "BOATFLIX-Windows-x64-9.8.msi").writeText("an older update")
        stallAfterBytes = 100_000

        withTimeout(20_000) { assertFailsWith<java.io.IOException> { download() } }
        assertEquals(emptyList(), directory.list().orEmpty().toList())

        stallAfterBytes = null
        assertContentEquals(installer, File(download()).readBytes())
        assertEquals(listOf(assetName), directory.list().orEmpty().toList())
    }

    @Test
    fun `cancelling ends a blocked download at once and removes the partial file`() = runBlocking {
        stallAfterBytes = 100_000
        val patientClient = client.newBuilder().readTimeout(60, TimeUnit.SECONDS).build()
        val firstBytes = CompletableDeferred<Unit>()
        val job = launch(Dispatchers.IO) {
            runCatching { download(patientClient) { firstBytes.complete(Unit) } }
        }
        firstBytes.await()

        withTimeout(10_000) { job.cancelAndJoin() }
        assertEquals(emptyList(), directory.list().orEmpty().toList())
    }

    @Test
    fun `a file that does not match the signed checksum is deleted`() = runBlocking {
        servedInstaller = installer.copyOf().also { it[5] = 0 }

        assertFailsWith<IllegalStateException> { download() }
        assertEquals(emptyList(), directory.list().orEmpty().toList())
    }

    private suspend fun download(client: OkHttpClient = this.client, onProgress: () -> Unit = {}): String {
        val base = "http://127.0.0.1:${server.localPort}"
        return downloadVerifiedUpdate(
            client = client,
            directory = directory,
            assetUrl = "$base/installer",
            assetName = assetName,
            checksumsUrl = "$base/sums",
            checksumsSignatureUrl = "$base/sig",
            expectedSizeBytes = installer.size.toLong(),
            publicKey = signingKey.public,
            onProgress = { _, _ -> onProgress() },
        )
    }
}
