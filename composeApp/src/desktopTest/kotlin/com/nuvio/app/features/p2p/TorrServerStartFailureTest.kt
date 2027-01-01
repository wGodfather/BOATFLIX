package com.nuvio.app.features.p2p

import com.nuvio.app.core.network.UserErrorCategory
import com.nuvio.app.core.network.classifyUserError
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlinx.coroutines.runBlocking

class TorrServerStartFailureTest {
    private fun windows(code: Int) = processStartFailure(
        IOException("Cannot run program \"C:\\Users\\x\\TorrServer.exe\": CreateProcess error=$code, localized text"),
        windows = true,
    )

    @Test fun `Windows error codes tell a blocked engine from a damaged one`() {
        listOf(2, 5, 225, 226, 1260, 4551).forEach { assertEquals(TorrServerFailure.Blocked, windows(it), "$it") }
        listOf(193, 216, 1392).forEach { assertEquals(TorrServerFailure.Damaged, windows(it), "$it") }
        assertEquals(TorrServerFailure.DiskFull, windows(112))
        assertEquals(TorrServerFailure.Unknown, windows(87))
        assertEquals(TorrServerFailure.Unknown, processStartFailure(IOException("no code"), windows = true))
    }

    @Test fun `Linux errors are read in both spellings`() {
        assertEquals(TorrServerFailure.Damaged, processStartFailure(IOException("Cannot run program \"x\": error=8, Exec format error"), windows = false))
        assertEquals(TorrServerFailure.Damaged, processStartFailure(IOException("Cannot run program \"x\": Exec failed, error: 2 (No such file)"), windows = false))
    }

    @Test fun `a file that cannot be written is explained by the disk, the folder or the security software`() {
        assertEquals(TorrServerFailure.DiskFull, storageFailure(freeBytes = 1_000, directoryWritable = true, windows = true))
        assertEquals(TorrServerFailure.NotWritable, storageFailure(freeBytes = 1L shl 40, directoryWritable = false, windows = true))
        assertEquals(TorrServerFailure.Blocked, storageFailure(freeBytes = 1L shl 40, directoryWritable = true, windows = true))
        assertEquals(TorrServerFailure.NotWritable, storageFailure(freeBytes = -1, directoryWritable = false, windows = true))
    }

    @Test fun `every reason reaches the viewer as it is written`() = runBlocking {
        val texts = TorrServerFailure.entries.map { failure ->
            TorrServerStartException(failure, "log text", exitCode = -1073741819, waitedSeconds = 75).userText()
        } + engineStoppedText() + engineRefusedText() + torrentNetworkBlockedText()
        texts.forEach { text ->
            assertEquals(UserErrorCategory.AppMessage, classifyUserError(IllegalStateException(text)), text)
            assertNotEquals("log text", text)
        }
    }
}
