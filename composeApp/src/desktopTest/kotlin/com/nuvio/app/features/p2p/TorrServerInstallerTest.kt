package com.nuvio.app.features.p2p

import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class TorrServerInstallerTest {
    private val directory = Files.createTempDirectory("boatflix-engine-install-").toFile()
    private val engine = ByteArray(4_096) { (it % 251).toByte() }
    private val resources = mutableMapOf<String, ByteArray>()
    private val opened = mutableListOf<String>()
    private val installer = TorrServerInstaller(directory) { name ->
        opened += name
        resources[name]?.let(::ByteArrayInputStream)
    }
    private val target = File(directory, "test-amd64/TorrServer")

    @AfterTest fun cleanUp() {
        directory.deleteRecursively()
    }

    private fun bundle(bytes: ByteArray, hash: String? = sha256(bytes)) {
        resources["/torrserver/test-amd64/TorrServer"] = bytes
        hash?.let { resources["/torrserver/test-amd64/TorrServer.sha256"] = "$it\n".toByteArray() }
    }

    private fun install(): File? = installer.install("test-amd64", "TorrServer")

    private fun putInstalled(bytes: ByteArray) {
        target.parentFile.mkdirs()
        target.writeBytes(bytes)
    }

    private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it) }

    @Test fun `an update replaces the engine that was unpacked before`() {
        bundle(engine)
        putInstalled(ByteArray(8_192) { 7 })
        assertEquals(target, install())
        assertContentEquals(engine, target.readBytes())
    }

    @Test fun `a damaged engine of the right size is replaced`() {
        bundle(engine)
        putInstalled(engine.copyOf().also { it[2_000] = 0 })
        install()
        assertContentEquals(engine, target.readBytes())
    }

    @Test fun `the right engine is not unpacked again`() {
        bundle(engine)
        putInstalled(engine)
        install()
        install()
        assertEquals(0, opened.count { it.endsWith("/TorrServer") })
    }

    @Test fun `a file deleted or changed in this run is noticed`() {
        bundle(engine)
        install()
        target.delete()
        assertContentEquals(engine, assertNotNull(install()).readBytes())

        val time = target.lastModified()
        target.writeBytes(engine.copyOf().also { it[2_000] = 0 })
        target.setLastModified(time)
        installer.recheck()
        install()
        assertContentEquals(engine, target.readBytes())
    }

    @Test fun `a bundle that is not the engine never replaces a working one`() {
        // What a checkout without Git LFS content has.
        bundle("version https://git-lfs.github.com/spec/v1".toByteArray(), hash = sha256(engine))
        assertNull(install())
        val old = ByteArray(8_192) { 7 }
        putInstalled(old)
        assertEquals(target, install())
        assertContentEquals(old, target.readBytes())
        assertEquals(listOf("TorrServer"), target.parentFile.list()?.toList())
    }

    @Test fun `without a checksum the installed file is used as it is`() {
        bundle(engine, hash = null)
        val old = ByteArray(8_192) { 7 }
        putInstalled(old)
        install()
        assertContentEquals(old, target.readBytes())
    }
}
