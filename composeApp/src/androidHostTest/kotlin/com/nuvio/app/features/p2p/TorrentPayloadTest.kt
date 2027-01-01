package com.nuvio.app.features.p2p

import android.app.Application
import java.io.File
import org.junit.After
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class TorrentPayloadTest {
    private val directory = kotlin.io.path.createTempDirectory("payload").toFile()

    @After
    fun cleanup() {
        directory.deleteRecursively()
    }

    private fun torrent(id: String, bytes: Int, usedAt: Long): File {
        val folder = File(directory, "payload/$id")
        val file = File(folder, "Film/film.mkv").apply { parentFile!!.mkdirs(); writeBytes(ByteArray(bytes)) }
        file.setLastModified(usedAt)
        folder.setLastModified(usedAt)
        return folder
    }

    private fun trim(limit: Long) = trimTorrentPayload(directory, limit, sizeOf = File::length)

    @Test
    fun theTorrentUsedLongestAgoGoesFirst() {
        val old = torrent("old", bytes = 400, usedAt = 1_000_000L)
        val recent = torrent("recent", bytes = 400, usedAt = 3_000_000L)
        val middle = torrent("middle", bytes = 400, usedAt = 2_000_000L)

        assertEquals(800L, trim(limit = 900L))

        assertFalse(old.exists())
        assertTrue(middle.exists() && recent.exists())
    }

    @Test
    fun aFilmLargerThanTheLimitDoesNotStayBehind() {
        val film = torrent("film", bytes = 1_000, usedAt = 1_000_000L)
        assertEquals(0L, trim(limit = 999L))
        assertFalse(film.exists())
    }

    @Test
    fun whatFitsStaysAndIsMeasured() {
        torrent("film", bytes = 1_000, usedAt = 1_000_000L)
        assertEquals(1_000L, trim(limit = 1_000L))
        assertEquals(0L, trimTorrentPayload(File(directory, "never-used"), 0L, File::length))
    }

    @Test
    fun theFileOfATorrentStaysInsideItsFolder() {
        assertEquals(
            File(directory, "payload/hash/Film/film.mkv"),
            torrentPayloadFile(directory, "hash", "Film/film.mkv"),
        )
        assertNull(torrentPayloadFile(directory, "hash", "../other/film.mkv"))
    }

    @Test
    fun theFormerPlaceIsEmptiedAndTheNewOneIsNoCache() {
        val context = RuntimeEnvironment.getApplication()
        val former = File(context.cacheDir, "nuvio-engine/payload/payload/hash/film.mkv")
        former.parentFile!!.mkdirs()
        former.writeText("film")

        deleteFormerTorrentPayload(context)

        assertFalse(File(context.cacheDir, "nuvio-engine").exists())
        assertFalse(torrentPayloadDirectory(context).startsWith(context.cacheDir))
    }
}
