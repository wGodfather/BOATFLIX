package com.nuvio.app.features.updater

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WindowsUpdateInstallTest {
    private val directory = Files.createTempDirectory("boatflix install ş").toFile()
    private val resultFile = File(directory, windowsInstallResultFileName)

    @AfterTest
    fun cleanUp() {
        directory.deleteRecursively()
    }

    @Test
    fun `paths reach the helper as environment variables and never inside the command`() {
        val updateFile = File(directory, "BOATFLIX-Windows-x64-9.9.msi")
        val launcher = "C:\\Program Files\\BOATFLIX ş's\\BOATFLIX.exe"

        val helper = windowsUpdateHelper(updateFile, launcher, listOf(12L, 34L))

        assertEquals(updateFile.absolutePath, helper.environment()["BOATFLIX_UPDATE_PACKAGE"])
        assertEquals(resultFile.absolutePath, helper.environment()["BOATFLIX_UPDATE_RESULT"])
        assertEquals(launcher, helper.environment()["BOATFLIX_UPDATE_LAUNCHER"])
        assertEquals("12,34", helper.environment()["BOATFLIX_UPDATE_WAIT_PIDS"])
        assertEquals(directory.absoluteFile, helper.directory())
        assertTrue(helper.command().none { directory.name in it || "ş" in it })
        // A double quote would end the script early: it is passed as one quoted argument.
        assertFalse('"' in windowsUpdateHelperScript)
    }

    @Test
    fun `setup starts only after the app has exited`() {
        val script = windowsUpdateHelperScript
        assertTrue(script.indexOf("Wait-Process") in 0 until script.indexOf("msiexec.exe"))
    }

    @Test
    fun `a declined or failed setup is reported once`() {
        listOf("1602\r\n", "1603").forEach { content ->
            resultFile.writeText(content)
            assertEquals(content.trim().toInt(), takeWindowsInstallFailure(resultFile))
            assertNull(takeWindowsInstallFailure(resultFile))
        }
    }

    @Test
    fun `a finished setup is not reported`() {
        assertNull(takeWindowsInstallFailure(resultFile))
        listOf("0\r\n", "3010", "1641", "").forEach { content ->
            resultFile.writeText(content)
            assertNull(takeWindowsInstallFailure(resultFile))
            assertFalse(resultFile.exists())
        }
    }

    @Test
    fun `a helper that ends without its ready line is not trusted`() {
        if (!System.getProperty("os.name").startsWith("Windows")) return
        assertFalse(awaitWindowsUpdateHelper(ProcessBuilder("cmd.exe", "/c", "exit 1").start()))
        assertTrue(awaitWindowsUpdateHelper(ProcessBuilder("cmd.exe", "/c", "echo ready").start()))
    }
}
