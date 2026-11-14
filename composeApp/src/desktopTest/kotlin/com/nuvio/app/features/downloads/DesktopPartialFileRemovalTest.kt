package com.nuvio.app.features.downloads

import com.nuvio.app.core.storage.DesktopStorage
import java.io.File
import java.io.FileOutputStream
import java.util.Properties
import kotlinx.serialization.json.Json
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DesktopPartialFileRemovalTest {
    @get:Rule val temporary = TemporaryFolder()

    private val name = "Film 2160p_mh2x0k1a_1.mkv"
    private val now = 1_800_000_000_000L
    private val old = now - DownloadLeftoverMinAgeMs - 60_000

    private fun record(fileName: String, status: DownloadStatus) = DownloadItem(
        id = fileName, contentType = "movie", parentMetaId = "tt1", parentMetaType = "movie", videoId = "tt1",
        title = "Film", streamTitle = "Film.2160p", providerName = "BOAT", sourceUrl = "https://example.invalid/f.mkv",
        fileName = fileName, status = status, createdAtEpochMs = 1, updatedAtEpochMs = 1,
    )

    private fun File.child(fileName: String, text: String = "bytes", modified: Long = old) =
        File(this, fileName).apply { writeText(text); setLastModified(modified) }

    @Test fun removalDeletesThePartialAndEverySidecar() {
        val dir = temporary.newFolder()
        listOf(".part", ".hls_state", ".part.torrent_identity").forEach { dir.child(name + it) }
        val completed = dir.child(name)
        assertTrue(removeDownloadPartialFiles(dir, name))
        assertEquals(listOf(completed.name), dir.list()!!.toList(), "only the partial files go, and no marker stays")
    }

    @Test fun aPartialThatCannotBeDeletedYetLeavesAMarkerUntilARetrySucceeds() {
        val dir = temporary.newFolder()
        // A non-empty directory cannot be deleted on any OS, like a partial file Windows still has open.
        val stuck = File(dir, "$name.part").apply { mkdirs(); File(this, "x").writeText("x") }
        assertFalse(removeDownloadPartialFiles(dir, name))
        assertTrue(File(dir, name + DownloadRemovalMarkerSuffix).isFile)
        stuck.deleteRecursively()
        assertTrue(removeDownloadPartialFiles(dir, name))
        assertFalse(File(dir, name + DownloadRemovalMarkerSuffix).exists())
    }

    @Test fun aPartialStillOpenOnWindowsIsRemovedOnceTheTransferClosedIt() {
        assumeTrue(System.getProperty("os.name").orEmpty().lowercase().contains("win"))
        val dir = temporary.newFolder()
        val partial = File(dir, "$name.part")
        val transfer = FileOutputStream(partial)
        transfer.write(ByteArray(1024))
        assertFalse(removeDownloadPartialFiles(dir, name), "Windows refuses to delete a file that is still open")
        assertTrue(File(dir, name + DownloadRemovalMarkerSuffix).isFile)
        transfer.close()
        assertTrue(removeDownloadPartialFiles(dir, name))
        assertEquals(emptyList(), dir.list()!!.toList())
    }

    @Test fun startupSweepDeletesOrphansKeepsRecordsAndLogsEachFile() {
        val dir = temporary.newFolder()
        val paused = "Paused_mh2x0k1b_2.mkv"
        val orphan = dir.child("$name.part", text = "x".repeat(42))
        val keptPartial = dir.child("$paused.part")
        val completed = dir.child("Done_mh2x0k1c_3.mkv")
        val foreign = dir.child("notes.txt")
        val nested = File(dir, "nested").apply { mkdirs() }.child("Nested_mh2x0k1d_4.mkv.part")
        val log = mutableListOf<String>()
        val deleted = removeLeftoverDownloadPartials(
            directory = dir,
            storedRecords = { DownloadRecordsLoad.Loaded to listOf(record(paused, DownloadStatus.Paused)) },
            currentItems = { emptyList() },
            nowEpochMs = now,
            log = { log += it },
        )
        assertEquals(listOf(orphan.name), deleted)
        assertFalse(orphan.exists())
        assertTrue(keptPartial.exists() && completed.exists() && foreign.exists() && nested.exists())
        assertEquals(listOf("Removed leftover partial download ${orphan.name} (42 bytes)"), log)
    }

    @Test fun startupSweepDeletesNothingWhenTheListFailedToLoad() {
        val dir = temporary.newFolder()
        val orphan = dir.child("$name.part")
        val log = mutableListOf<String>()
        for (load in listOf(DownloadRecordsLoad.Failed, DownloadRecordsLoad.Missing)) {
            val deleted = removeLeftoverDownloadPartials(dir, { load to emptyList() }, { emptyList() }, now) { log += it }
            assertEquals(emptyList(), deleted)
            assertTrue(orphan.exists())
        }
        assertEquals(1, log.size, "a list that could not be read is logged")
    }

    @Test fun startupSweepKeepsWhatTheRunningAppHasInMemory() {
        val dir = temporary.newFolder()
        val partial = dir.child("$name.part")
        removeLeftoverDownloadPartials(dir, { DownloadRecordsLoad.Loaded to emptyList() },
            { listOf(record(name, DownloadStatus.Downloading)) }, now) {}
        assertTrue(partial.exists())
    }

    @Test fun recordsOfEveryProfileAreLoadedFromTheStore() {
        val file = File(temporary.newFolder(), "nuvio_downloads.properties")
        writeStore(file, "downloads_1" to payload(record("A_mh2x_1.mkv", DownloadStatus.Paused)),
            "downloads_2" to payload(record("B_mh2x_2.mkv", DownloadStatus.Failed)), "other_1" to "x")
        val (load, records) = loadAllProfileDownloadRecords(file)
        assertEquals(DownloadRecordsLoad.Loaded, load)
        assertEquals(setOf("A_mh2x_1.mkv", "B_mh2x_2.mkv"), records.map { it.fileName }.toSet())

        writeStore(file, "downloads_1" to """{"items":[]}""")
        assertEquals(DownloadRecordsLoad.Loaded to emptyList(), loadAllProfileDownloadRecords(file))
    }

    @Test fun anUnreadableOrMissingStoreIsNeverAnEmptyList() {
        val dir = temporary.newFolder()
        val file = File(dir, "nuvio_downloads.properties")
        assertEquals(DownloadRecordsLoad.Missing, loadAllProfileDownloadRecords(file).first)

        writeStore(file, "downloads_1" to payload(record("A_mh2x_1.mkv", DownloadStatus.Paused)), "downloads_2" to """{"items":[{"id":""")
        assertEquals(DownloadRecordsLoad.Failed, loadAllProfileDownloadRecords(file).first)

        writeStore(file, "downloads_1" to "  ")
        assertEquals(DownloadRecordsLoad.Missing, loadAllProfileDownloadRecords(file).first)

        writeStore(file, "theme" to "dark")
        assertEquals(DownloadRecordsLoad.Missing, loadAllProfileDownloadRecords(file).first)

        file.writeText("")
        assertEquals(DownloadRecordsLoad.Missing, loadAllProfileDownloadRecords(file).first)
    }

    @Test fun anUnparsableListIsKeptAndBlocksEverySweepUntilTheCopyIsGone() {
        val root = temporary.newFolder()
        val file = File(root, "nuvio_downloads.properties")
        val store = DesktopStorage.Store(file.toPath())
        val broken = """{"items":[{"id":"secret-token""""
        store.putString("downloads_1", broken)
        val log = mutableListOf<String>()

        assertTrue(backupUnreadableDownloadsPayload(store, "downloads_1", broken) { log += it })
        assertEquals(1, log.size)
        assertFalse(log.single().contains("secret-token"), "the payload is never logged")

        // The next save replaces the original with a valid empty list; the copy survives it.
        store.putString("downloads_1", """{"items":[]}""")
        assertFalse(backupUnreadableDownloadsPayload(store, "downloads_1", "later broken payload") { log += it })
        assertEquals(broken, store.getString("downloads_1$UnreadableDownloadsPayloadSuffix"))
        assertEquals(1, log.size)

        // Later starts: the lists parse, but the kept copy makes them untrustworthy.
        assertEquals(DownloadRecordsLoad.UnreadableBackup to emptyList(), loadAllProfileDownloadRecords(file))
        val downloads = File(root, "downloads").apply { mkdirs() }
        val orphan = downloads.child("$name.part")
        val deleted = removeLeftoverDownloadPartials(downloads, { loadAllProfileDownloadRecords(file) }, { emptyList() }, now) {}
        assertEquals(emptyList(), deleted)
        assertTrue(orphan.exists())

        // A copy kept for another profile blocks the sweep just the same.
        store.remove("downloads_1$UnreadableDownloadsPayloadSuffix")
        assertEquals(DownloadRecordsLoad.Loaded, loadAllProfileDownloadRecords(file).first)
        store.putString("downloads_3$UnreadableDownloadsPayloadSuffix", broken)
        assertEquals(DownloadRecordsLoad.UnreadableBackup, loadAllProfileDownloadRecords(file).first)
    }

    @Test fun freeSpaceCheckBlocksOnlyAKnownSizeThatDoesNotFit() {
        val gib = 1024L * 1024 * 1024
        assertTrue(hasRoomForDownload(usableBytes = 100 * gib, remainingBytes = 60 * gib))
        assertFalse(hasRoomForDownload(usableBytes = 50 * gib, remainingBytes = 60 * gib))
        assertFalse(hasRoomForDownload(usableBytes = 60 * gib, remainingBytes = 60 * gib), "a reserve stays free")
        assertTrue(hasRoomForDownload(usableBytes = 1, remainingBytes = null), "unknown size")
        assertTrue(hasRoomForDownload(usableBytes = 0, remainingBytes = 60 * gib), "free space unknown")
        assertTrue(hasRoomForDownload(usableBytes = 1, remainingBytes = 0), "already complete")
    }

    private fun payload(vararg items: DownloadItem): String =
        """{"items":[${items.joinToString(",") { Json.encodeToString(DownloadItem.serializer(), it) }}]}"""

    private fun writeStore(file: File, vararg entries: Pair<String, String>) {
        val properties = Properties()
        entries.forEach { (key, value) -> properties.setProperty(key, value) }
        file.outputStream().use { properties.store(it, "test") }
    }
}
